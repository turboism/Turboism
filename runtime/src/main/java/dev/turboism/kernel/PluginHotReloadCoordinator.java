package dev.turboism.kernel;

import dev.turboism.config.RuntimeConfigRepository;
import dev.turboism.core.dependency.DependencyResolver;
import dev.turboism.sdk.plugin.PluginDescriptor;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.jar.JarFile;

/**
 * Coordinates verified runtime hot-load, hot-unload, and hot-reload generation cycles.
 *
 * <p>Enforces fail-closed safety gating before lifecycle manipulation: only plugins declaring
 * {@code lifecycle.hotReload == true} without contributing {@code META-INF/turboism/hooks} or agent
 * transforms are admitted. On load failure during a reload attempt, rolls back to the previous
 * generation intact.</p>
 */
public final class PluginHotReloadCoordinator {

    private static final String CORE_ID = dev.turboism.internal.core.CorePluginManagement.CORE_PLUGIN_ID;
    private static final Set<String> UNSAFE_CAPABILITIES =
            Set.of("bytecode-transform", "agent-hook", "host-transform", "native-hook", "redefine-classes");

    private final KernelPluginDiscovery discovery;
    private final PluginClassLoader loader;
    private final KernelPluginShutdown shutdown;
    private final List<LocalPluginRuntime.LoadedPlugin> loaded;
    private final KernelLog log;
    private final RuntimeConfigRepository config;
    private final RuntimeCrashFaultRegistry crashFaults;

    public PluginHotReloadCoordinator(
            final Path home,
            final KernelPluginDiscovery discovery,
            final PluginClassLoader loader,
            final KernelPluginShutdown shutdown,
            final List<LocalPluginRuntime.LoadedPlugin> loaded,
            final KernelLog log) {
        this(home, discovery, loader, shutdown, loaded, log, new RuntimeCrashFaultRegistry());
    }

    PluginHotReloadCoordinator(
            final Path home,
            final KernelPluginDiscovery discovery,
            final PluginClassLoader loader,
            final KernelPluginShutdown shutdown,
            final List<LocalPluginRuntime.LoadedPlugin> loaded,
            final KernelLog log,
            final RuntimeCrashFaultRegistry crashFaults) {
        this.discovery = Objects.requireNonNull(discovery, "discovery");
        this.loader = Objects.requireNonNull(loader, "loader");
        this.shutdown = Objects.requireNonNull(shutdown, "shutdown");
        this.loaded = Objects.requireNonNull(loaded, "loaded");
        this.log = Objects.requireNonNull(log, "log");
        this.config = new RuntimeConfigRepository(home, code -> log.warn("plugin-loader", code));
        this.crashFaults = Objects.requireNonNull(crashFaults, "crashFaults");
    }

    /**
     * Clears any recorded runtime crash fault for {@code pluginId} (for example after explicit
     * uninstall or manual cleanup).
     *
     * @param pluginId unique plugin identifier
     */
    public void clearCrashFault(final String pluginId) {
        crashFaults.clear(pluginId);
    }

    /**
     * Probes whether the candidate JAR is proven safe for hot lifecycle operations.
     *
     * @param jarPath path to the plugin JAR
     * @return {@code true} only when all safety assertions hold
     */
    public boolean isHotReloadSafe(final Path jarPath) {
        if (jarPath == null || !isSupportedPluginArtifact(jarPath)) {
            return false;
        }
        final List<LocalPluginRuntime.PluginFailure> failures = new ArrayList<>();
        final PreviewPluginCandidate candidate = discovery.readCandidate(jarPath, failures);
        if (candidate == null) {
            return false;
        }
        return isHotReloadSafe(candidate.descriptor(), jarPath);
    }

    /**
     * Checks descriptor and JAR/Python-directory structural safety rules.
     *
     * @param descriptor parsed plugin descriptor
     * @param jarPath path to the plugin JAR or Python plugin directory
     * @return {@code true} if descriptor and package satisfy fail-closed hot-reload criteria
     */
    public boolean isHotReloadSafe(final PluginDescriptor descriptor, final Path jarPath) {
        if (descriptor == null || CORE_ID.equals(descriptor.id()) || jarPath == null) {
            return false;
        }
        final boolean isPyDir = isPythonPluginDir(jarPath);
        if (!isPyDir && !Files.isRegularFile(jarPath, LinkOption.NOFOLLOW_LINKS)) {
            return false;
        }
        if (!descriptor.hotReload()) {
            return false;
        }
        for (String capability : descriptor.capabilities()) {
            if (UNSAFE_CAPABILITIES.contains(capability)) {
                return false;
            }
        }
        if (isPyDir) {
            return true;
        }
        try (JarFile jar = new JarFile(jarPath.toFile(), false)) {
            if (jar.getJarEntry("META-INF/turboism/hooks") != null) {
                return false;
            }
            final var manifest = jar.getManifest();
            if (manifest != null) {
                final var attrs = manifest.getMainAttributes();
                if (attrs.getValue("Premain-Class") != null || attrs.getValue("Agent-Class") != null) {
                    return false;
                }
            }
        } catch (IOException unreadable) {
            return false;
        }
        return true;
    }

    /**
     * Hot-loads a newly installed or enabled plugin at runtime.
     *
     * @param jarPath path to the plugin JAR
     * @return the hot-load outcome
     */
    public synchronized HotReloadResult hotLoad(final Path jarPath) {
        if (jarPath == null || !isSupportedPluginArtifact(jarPath)) {
            return HotReloadResult.rejected("HOT_RELOAD_UNSAFE", "Plugin is not admitted for hot loading.");
        }
        final List<LocalPluginRuntime.PluginFailure> failures = new ArrayList<>();
        final PreviewPluginCandidate candidate = discovery.readCandidate(jarPath, failures);
        if (candidate == null || !isHotReloadSafe(candidate.descriptor(), jarPath)) {
            return HotReloadResult.rejected("HOT_RELOAD_UNSAFE", "Plugin is not admitted for hot loading.");
        }
        final String pluginId = candidate.descriptor().id();
        if (isConfiguredDisabled(pluginId)) {
            return HotReloadResult.rejected("PLUGIN_DISABLED", "Plugin is configured disabled.");
        }
        if (isLoaded(pluginId)) {
            return HotReloadResult.rejected("PLUGIN_ALREADY_LOADED", "Plugin is already loaded in this session.");
        }
        if (!dependenciesSatisfied(candidate.descriptor())) {
            return HotReloadResult.rejected("DEPENDENCIES_UNSATISFIED", "Required dependencies are not active.");
        }
        final LocalPluginRuntime.LoadedPluginSummary summary = loader.load(candidate, failures);
        if (summary == null) {
            return HotReloadResult.failed("LOAD_FAILED", "Plugin load execution failed.");
        }
        log.info(
                pluginId,
                "Plugin lifecycle: hot load succeeded version="
                        + candidate.descriptor().version());
        return HotReloadResult.success();
    }

    /**
     * Hot-unloads an active plugin from the runtime, closing its classloader and registrations.
     *
     * @param pluginId unique plugin identifier
     * @return the hot-unload outcome
     */
    public synchronized HotReloadResult hotUnload(final String pluginId) {
        if (CORE_ID.equals(pluginId)) {
            return HotReloadResult.rejected("CORE_PROTECTED", "Turboism core cannot be unloaded.");
        }
        final LocalPluginRuntime.LoadedPlugin live = findLoaded(pluginId).orElse(null);
        if (live == null) {
            crashFaults.clear(pluginId);
            return HotReloadResult.success();
        }
        if (!isHotReloadSafe(live.runtime().descriptor(), live.jar())) {
            return HotReloadResult.rejected("ACTIVE_GENERATION_UNSAFE", "Active generation is not hot-unload safe.");
        }
        if (hasActiveDependents(pluginId)) {
            return HotReloadResult.rejected("DEPENDENTS_ACTIVE", "Active plugins depend on this plugin.");
        }
        shutdown.fence(List.of(live));
        loaded.remove(live);
        final LocalPluginRuntime.LoadedPluginSummary summary = shutdown.unloadOne(live);
        if (!"SUCCEEDED".equals(summary.unloadState())) {
            return HotReloadResult.failed("UNLOAD_FAILED", "Plugin unload failed: " + summary.unloadState());
        }
        crashFaults.clear(pluginId);
        log.info(pluginId, "Plugin lifecycle: hot unload succeeded");
        return HotReloadResult.success();
    }

    /**
     * Unloads a plugin whose out-of-process worker terminated unexpectedly, bypassing hot-reload
     * admission gating so crashed non-hot-reloadable Python plugins are still cleaned up.
     *
     * @param pluginId unique plugin identifier
     * @return the unload outcome
     */
    synchronized HotReloadResult unloadCrashedPlugin(final String pluginId) {
        return unloadCrashedPlugin(pluginId, null);
    }

    /**
     * Records a runtime crash fault and unloads the crashed plugin together with every active
     * transitive {@code required} dependent in topological reverse order (dependents-first).
     *
     * <p>All affected generations are fenced and removed from live visibility up front, crash fault
     * records are populated before teardown publishes {@code UNLOAD/CRASHED} lifecycle events, and
     * duplicate calls for an already-unloaded plugin are idempotent no-ops.</p>
     *
     * @param pluginId unique plugin identifier whose worker crashed
     * @param reason diagnostic summary including worker stderr output when available
     * @return the unload outcome for the crashed plugin
     */
    synchronized HotReloadResult unloadCrashedPlugin(final String pluginId, final String reason) {
        if (pluginId == null || CORE_ID.equals(pluginId)) {
            return HotReloadResult.rejected("CORE_PROTECTED", "Turboism core cannot be unloaded.");
        }
        final LocalPluginRuntime.LoadedPlugin live = findLoaded(pluginId).orElse(null);
        if (live == null) {
            return HotReloadResult.success();
        }
        final String normalizedReason = (reason == null || reason.isBlank())
                ? "Dedicated plugin worker process exited unexpectedly."
                : reason.strip();
        final List<LocalPluginRuntime.LoadedPlugin> orderedDependents = activeRequiredDependentsInUnloadOrder(pluginId);
        final List<LocalPluginRuntime.LoadedPlugin> toUnload = new ArrayList<>(orderedDependents.size() + 1);
        toUnload.addAll(orderedDependents);
        toUnload.add(live);

        shutdown.fence(toUnload);
        for (LocalPluginRuntime.LoadedPlugin target : toUnload) {
            loaded.remove(target);
        }

        crashFaults.record(pluginId, RuntimeCrashFaultRegistry.WORKER_CRASHED, normalizedReason);
        for (LocalPluginRuntime.LoadedPlugin dependent : orderedDependents) {
            final String dependentId = dependent.runtime().id();
            final String dependentDetail = "Required dependency '" + pluginId + "' crashed: " + normalizedReason;
            crashFaults.record(dependentId, RuntimeCrashFaultRegistry.DEPENDENCY_CRASHED, dependentDetail);
        }

        for (LocalPluginRuntime.LoadedPlugin dependent : orderedDependents) {
            final String dependentId = dependent.runtime().id();
            log.warn(
                    dependentId,
                    "Plugin lifecycle: cascading unload because required dependency '" + pluginId + "' crashed");
            final LocalPluginRuntime.LoadedPluginSummary depSummary = shutdown.unloadCrashed(dependent);
            if (!"SUCCEEDED".equals(depSummary.unloadState())) {
                log.warn(
                        dependentId,
                        "Plugin lifecycle: cascaded dependent unload finished with state=" + depSummary.unloadState());
            }
        }

        final LocalPluginRuntime.LoadedPluginSummary summary = shutdown.unloadCrashed(live);
        if (!"SUCCEEDED".equals(summary.unloadState())) {
            log.warn(pluginId, "Plugin lifecycle: crashed plugin unload finished with state=" + summary.unloadState());
            return HotReloadResult.failed("UNLOAD_FAILED", "Plugin unload failed: " + summary.unloadState());
        }
        log.warn(pluginId, "Plugin lifecycle: crashed plugin unloaded cleanly");
        return HotReloadResult.success();
    }

    /**
     * Unloads the existing generation, loads the new generation, and rolls back on failure.
     *
     * @param pluginId unique plugin identifier
     * @param newJarPath path to the replacement JAR or Python plugin directory
     * @param rollbackJarPath path to the existing JAR or Python plugin directory used for rollback if the replacement fails
     * @return the reload outcome
     */
    public synchronized HotReloadResult hotReload(
            final String pluginId, final Path newJarPath, final Path rollbackJarPath) {
        if (newJarPath == null || !isSupportedPluginArtifact(newJarPath)) {
            return HotReloadResult.rejected("HOT_RELOAD_UNSAFE", "Replacement plugin is not admitted for hot reload.");
        }
        final List<LocalPluginRuntime.PluginFailure> candidateFailures = new ArrayList<>();
        final PreviewPluginCandidate candidate = discovery.readCandidate(newJarPath, candidateFailures);
        if (candidate == null || !isHotReloadSafe(candidate.descriptor(), newJarPath)) {
            return HotReloadResult.rejected("HOT_RELOAD_UNSAFE", "Replacement plugin is not admitted for hot reload.");
        }
        if (!pluginId.equals(candidate.descriptor().id())) {
            return HotReloadResult.rejected("HOT_RELOAD_UNSAFE", "Replacement plugin ID does not match.");
        }
        if (isConfiguredDisabled(pluginId)) {
            return HotReloadResult.rejected("PLUGIN_DISABLED", "Plugin is configured disabled.");
        }
        final LocalPluginRuntime.LoadedPlugin live = findLoaded(pluginId).orElse(null);
        if (live != null && !isHotReloadSafe(live.runtime().descriptor(), live.jar())) {
            return HotReloadResult.rejected("ACTIVE_GENERATION_UNSAFE", "Active generation is not hot-reload safe.");
        }
        if (hasActiveDependents(pluginId)) {
            return HotReloadResult.rejected("DEPENDENTS_ACTIVE", "Active plugins depend on this plugin.");
        }
        if (!dependenciesSatisfied(candidate.descriptor())) {
            return HotReloadResult.rejected("DEPENDENCIES_UNSATISFIED", "Required dependencies are not active.");
        }
        if (live != null) {
            shutdown.fence(List.of(live));
            loaded.remove(live);
            final LocalPluginRuntime.LoadedPluginSummary unloadSummary = shutdown.unloadOne(live);
            if (!"SUCCEEDED".equals(unloadSummary.unloadState())) {
                // The failed close already handed the fenced generation to the shutdown's retention
                // watcher (or finished disposing it). It must not return to the live list: a later
                // runtime close would close the same generation a second time.
                return HotReloadResult.failed("UNLOAD_FAILED", "Failed to cleanly unload previous generation.");
            }
        }
        final List<LocalPluginRuntime.PluginFailure> failures = new ArrayList<>();
        final LocalPluginRuntime.LoadedPluginSummary summary = loader.load(candidate, failures);
        if (summary != null) {
            log.info(
                    pluginId,
                    "Plugin lifecycle: hot reload succeeded version="
                            + candidate.descriptor().version());
            return HotReloadResult.success();
        }
        // Failure: roll back to the previous generation when one is available. A rollback only
        // counts once the previous generation actually loaded again: a discarded or null load
        // result means the plugin is now stopped, so reporting it as rolled back would hide the
        // fact that nothing is running.
        if (rollbackJarPath != null && isSupportedPluginArtifact(rollbackJarPath)) {
            final List<LocalPluginRuntime.PluginFailure> rollbackFailures = new ArrayList<>();
            final PreviewPluginCandidate rollbackCandidate = discovery.readCandidate(rollbackJarPath, rollbackFailures);
            if (rollbackCandidate != null
                    && pluginId.equals(rollbackCandidate.descriptor().id())
                    && isHotReloadSafe(rollbackCandidate.descriptor(), rollbackJarPath)
                    && dependenciesSatisfied(rollbackCandidate.descriptor())
                    && loader.load(rollbackCandidate, rollbackFailures) != null) {
                log.warn(pluginId, "Plugin lifecycle: hot reload failed; rolled back to previous generation");
                return HotReloadResult.rolledBack(
                        "HOT_RELOAD_FAILED", "New generation failed to start; rolled back to previous generation.");
            }
            log.error(
                    pluginId,
                    "Plugin lifecycle: hot reload failed and the previous generation could not be restored",
                    null);
            return HotReloadResult.failed(
                    "ROLLBACK_FAILED",
                    "New generation failed to start and the previous generation could not be restored.");
        }
        return HotReloadResult.failed(
                "HOT_RELOAD_FAILED", "New generation failed to start and rollback was unavailable.");
    }

    /**
     * Replaces an installed artifact only after its active generation has released the JAR.
     * On failure, restores the installed bytes before loading the old generation, so rollback
     * never holds the backup JAR open (in particular on Windows).
     *
     * @param pluginId plugin being updated
     * @param stagedJar verified replacement artifact, distinct from the installed path
     * @param installedJar installed artifact to replace
     * @return immediate application or recovery outcome
     */
    public synchronized HotReloadResult hotReplace(
            final String pluginId, final Path stagedJar, final Path installedJar) {
        if (stagedJar == null || installedJar == null || !isSupportedPluginArtifact(stagedJar)) {
            return HotReloadResult.rejected("HOT_RELOAD_UNSAFE", "Replacement plugin is not admitted.");
        }
        final Path normalizedStaged = stagedJar.toAbsolutePath().normalize();
        final Path normalizedInstalled = installedJar.toAbsolutePath().normalize();
        if (normalizedStaged.equals(normalizedInstalled)) {
            return HotReloadResult.rejected(
                    "HOT_RELOAD_UNSAFE", "Replacement plugin path must be distinct from the installed path.");
        }
        final boolean stagedIsPythonDir = isPythonPluginDir(stagedJar);
        final boolean installedIsPythonDir = isPythonPluginDir(installedJar);
        if (stagedIsPythonDir != installedIsPythonDir) {
            return HotReloadResult.rejected(
                    "HOT_RELOAD_UNSAFE", "Replacement plugin artifact type does not match installed plugin.");
        }
        if (stagedIsPythonDir) {
            try {
                dev.turboism.update.UpdateFileSupport.validateDirectoryTreeNoSymlinks(stagedJar);
            } catch (IOException rejectedLink) {
                return HotReloadResult.rejected("HOT_RELOAD_UNSAFE", rejectedLink.getMessage());
            }
        }
        final List<LocalPluginRuntime.PluginFailure> failures = new ArrayList<>();
        final PreviewPluginCandidate candidate = discovery.readCandidate(stagedJar, failures);
        if (candidate == null
                || !pluginId.equals(candidate.descriptor().id())
                || !isHotReloadSafe(candidate.descriptor(), stagedJar)) {
            return HotReloadResult.rejected("HOT_RELOAD_UNSAFE", "Replacement plugin is not admitted.");
        }
        if (isConfiguredDisabled(pluginId)) {
            return HotReloadResult.rejected("PLUGIN_DISABLED", "Plugin is configured disabled.");
        }
        final LocalPluginRuntime.LoadedPlugin live = findLoaded(pluginId).orElse(null);
        if (live == null) {
            return HotReloadResult.rejected("PLUGIN_NOT_LOADED", "Update requires an active plugin generation.");
        }
        if (!isHotReloadSafe(live.runtime().descriptor(), live.jar())
                || !live.jar().toAbsolutePath().normalize().equals(normalizedInstalled)) {
            return HotReloadResult.rejected("ACTIVE_GENERATION_UNSAFE", "Active generation cannot be replaced.");
        }
        if (hasActiveDependents(pluginId) || !dependenciesSatisfied(candidate.descriptor())) {
            return HotReloadResult.rejected("DEPENDENCIES_UNSATISFIED", "Active dependencies prevent replacement.");
        }
        Path backup = null;
        try {
            if (stagedIsPythonDir) {
                backup = Files.createTempDirectory(normalizedStaged.getParent(), ".backup-");
                dev.turboism.update.UpdateFileSupport.copyDirectoryTreeRejectingSymlinks(installedJar, backup);
            } else {
                backup = Files.createTempFile(normalizedStaged.getParent(), ".backup-", ".jar");
                Files.copy(installedJar, backup, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException failure) {
            deleteBackup(backup);
            return HotReloadResult.failed("BACKUP_FAILED", "Could not preserve the installed plugin.");
        }
        final HotReloadResult unloaded = hotUnload(pluginId);
        if (!unloaded.succeeded()) {
            // Disposal is unproven: keep both files, and never start an overlapping generation.
            deleteBackup(backup);
            return unloaded;
        }
        boolean replaced = false;
        try {
            if (stagedIsPythonDir) {
                dev.turboism.update.UpdateFileSupport.replaceDirectoryAtomic(stagedJar, installedJar);
            } else {
                dev.turboism.update.UpdateFileSupport.copyAtomic(stagedJar, installedJar);
            }
            replaced = true;
            final HotReloadResult applied = hotLoad(installedJar);
            if (applied.succeeded()) {
                deleteBackup(backup);
                return applied;
            }
        } catch (IOException | RuntimeException failure) {
            log.warn(pluginId, "Plugin replacement failed; restoring installed generation: " + failure.getMessage());
        }
        try {
            if (replaced) {
                if (stagedIsPythonDir) {
                    dev.turboism.update.UpdateFileSupport.replaceDirectoryAtomic(backup, installedJar);
                } else {
                    dev.turboism.update.UpdateFileSupport.copyAtomic(backup, installedJar);
                }
            }
            final HotReloadResult restored = hotLoad(installedJar);
            if (restored.succeeded()) {
                deleteBackup(backup);
                return HotReloadResult.rolledBack(
                        replaced ? "HOT_RELOAD_FAILED" : "REPLACEMENT_FAILED",
                        "Previous installed generation restored.");
            }
        } catch (IOException | RuntimeException failure) {
            log.warn(pluginId, "Plugin rollback failed; backup retained at " + backup);
        }
        return HotReloadResult.failed("ROLLBACK_FAILED", "Recovery backup retained at " + backup);
    }

    private void deleteBackup(final Path backup) {
        if (backup == null) return;
        try {
            if (Files.isDirectory(backup, LinkOption.NOFOLLOW_LINKS)) {
                dev.turboism.update.UpdateFileSupport.deleteDirectoryTree(backup);
            } else {
                Files.deleteIfExists(backup);
            }
        } catch (IOException failure) {
            log.warn("plugin-updates", "Plugin backup cleanup failed: " + backup);
        }
    }

    /**
     * Checks whether a plugin with the given ID is currently loaded in the runtime.
     *
     * @param pluginId unique plugin identifier
     * @return {@code true} if loaded
     */
    public boolean isLoaded(final String pluginId) {
        return findLoaded(pluginId).isPresent();
    }

    /**
     * Finds the loaded plugin generation for the given plugin identifier.
     *
     * @param pluginId unique plugin identifier
     * @return optional loaded plugin generation
     */
    public Optional<LocalPluginRuntime.LoadedPlugin> findLoaded(final String pluginId) {
        return loaded.stream()
                .filter(entry -> entry.runtime().id().equals(pluginId))
                .findFirst();
    }

    private boolean isConfiguredDisabled(final String pluginId) {
        try {
            return config.disabledPlugins().contains(pluginId);
        } catch (RuntimeException invalid) {
            return true;
        }
    }

    /** Applies cold-start resolution rules to the candidate and every remaining active plugin. */
    private boolean dependenciesSatisfied(final PluginDescriptor candidate) {
        final List<PluginDescriptor> descriptors = new ArrayList<>();
        for (LocalPluginRuntime.LoadedPlugin live : loaded) {
            if (!live.runtime().id().equals(candidate.id())) {
                descriptors.add(live.runtime().descriptor());
            }
        }
        descriptors.add(candidate);
        return new DependencyResolver().resolve(descriptors).disabledIds().isEmpty();
    }

    private boolean hasActiveDependents(final String targetPluginId) {
        return !directActiveRequiredDependents(targetPluginId).isEmpty();
    }

    private List<LocalPluginRuntime.LoadedPlugin> directActiveRequiredDependents(final String targetPluginId) {
        final List<LocalPluginRuntime.LoadedPlugin> dependents = new ArrayList<>();
        for (LocalPluginRuntime.LoadedPlugin live : loaded) {
            if (live.runtime().id().equals(targetPluginId)) continue;
            for (PluginDescriptor.DependencyRef ref :
                    live.runtime().descriptor().dependencies()) {
                if ("required".equals(ref.type()) && ref.id().equals(targetPluginId)) {
                    dependents.add(live);
                    break;
                }
            }
        }
        return dependents;
    }

    /**
     * Finds all active plugins transitively declaring a {@code required} dependency on
     * {@code rootPluginId} and orders them dependents-first for safe cascade teardown.
     */
    private List<LocalPluginRuntime.LoadedPlugin> activeRequiredDependentsInUnloadOrder(final String rootPluginId) {
        final Map<String, LocalPluginRuntime.LoadedPlugin> closure = new LinkedHashMap<>();
        final Deque<String> queue = new ArrayDeque<>();
        queue.addLast(rootPluginId);
        while (!queue.isEmpty()) {
            final String current = queue.removeFirst();
            for (LocalPluginRuntime.LoadedPlugin dependent : directActiveRequiredDependents(current)) {
                final String dependentId = dependent.runtime().id();
                if (CORE_ID.equals(dependentId) || rootPluginId.equals(dependentId)) {
                    continue;
                }
                if (closure.putIfAbsent(dependentId, dependent) == null) {
                    queue.addLast(dependentId);
                }
            }
        }
        if (closure.isEmpty()) {
            return List.of();
        }
        final Map<String, Integer> loadIndex = new HashMap<>();
        for (int index = 0; index < loaded.size(); index++) {
            loadIndex.put(loaded.get(index).runtime().id(), index);
        }
        final Map<String, Set<String>> requiresWithin = new LinkedHashMap<>();
        final Map<String, Set<String>> requiredBy = new LinkedHashMap<>();
        for (String member : closure.keySet()) {
            requiresWithin.put(member, new LinkedHashSet<>());
            requiredBy.put(member, new LinkedHashSet<>());
        }
        for (Map.Entry<String, LocalPluginRuntime.LoadedPlugin> entry : closure.entrySet()) {
            final String member = entry.getKey();
            for (PluginDescriptor.DependencyRef ref :
                    entry.getValue().runtime().descriptor().dependencies()) {
                if ("required".equals(ref.type()) && closure.containsKey(ref.id())) {
                    requiresWithin.get(member).add(ref.id());
                    requiredBy.get(ref.id()).add(member);
                }
            }
        }
        final List<LocalPluginRuntime.LoadedPlugin> ordered = new ArrayList<>(closure.size());
        final Set<String> pending = new LinkedHashSet<>(closure.keySet());
        while (!pending.isEmpty()) {
            final String next = pending.stream()
                    .filter(member -> requiredBy.get(member).isEmpty())
                    .min(Comparator.comparingInt(member -> loadIndex.getOrDefault(member, -1)))
                    .orElse(null);
            if (next == null) {
                pending.stream()
                        .sorted(Comparator.comparingInt(member -> loadIndex.getOrDefault(member, -1)))
                        .map(closure::get)
                        .forEach(ordered::add);
                break;
            }
            ordered.add(closure.get(next));
            pending.remove(next);
            for (String target : requiresWithin.get(next)) {
                requiredBy.get(target).remove(next);
            }
        }
        return ordered;
    }

    /**
     * Result of a hot lifecycle operation.
     *
     * @param succeeded whether the operation succeeded
     * @param rolledBack whether a failed reload rolled back to the previous generation
     * @param code machine-readable outcome code
     * @param message human-readable detail message
     */
    /** Outcome of a hot-load, hot-unload, hot-reload, or hot-replace operation. */
    public record HotReloadResult(boolean succeeded, boolean rolledBack, String code, String message) {
        /**
         * @return successful hot reload result
         */
        public static HotReloadResult success() {
            return new HotReloadResult(true, false, "APPLIED", "Applied immediately.");
        }

        /**
         * @param code failure code
         * @param message failure message
         * @return failed hot reload result without rollback
         */
        public static HotReloadResult failed(final String code, final String message) {
            return new HotReloadResult(false, false, code, message);
        }

        /**
         * @param code failure code
         * @param message rollback message
         * @return hot reload result indicating successful rollback
         */
        public static HotReloadResult rolledBack(final String code, final String message) {
            return new HotReloadResult(false, true, code, message);
        }

        /**
         * @param code rejection code
         * @param message rejection message
         * @return rejected hot reload result
         */
        public static HotReloadResult rejected(final String code, final String message) {
            return new HotReloadResult(false, false, code, message);
        }
    }

    private static boolean isSupportedPluginArtifact(final Path path) {
        return Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS) || isPythonPluginDir(path);
    }

    private static boolean isPythonPluginDir(final Path path) {
        return Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS)
                && !Files.isSymbolicLink(path)
                && Files.isRegularFile(
                        path.resolve(PythonPluginManifestReader.MANIFEST_FILE), LinkOption.NOFOLLOW_LINKS);
    }
}
