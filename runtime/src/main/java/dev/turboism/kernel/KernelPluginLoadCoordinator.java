package dev.turboism.kernel;

import dev.turboism.adapter.cubism.lifecycle.EditorObjectHookRegistry;
import dev.turboism.adapter.cubism.lifecycle.ParameterHookRegistry;
import dev.turboism.adapter.cubism.lifecycle.PartHookRegistry;
import dev.turboism.adapter.cubism.lifecycle.ProjectLifecycleHookRegistry;
import dev.turboism.core.dependency.DependencyResolver;
import dev.turboism.kernel.lifecycle.PluginLifecycleLane;
import dev.turboism.kernel.lifecycle.RetainedPluginGenerations;
import dev.turboism.kernel.logging.RuntimeCrashFaultRegistry;
import dev.turboism.kernel.wiring.KernelPluginContextFactory;
import dev.turboism.sdk.plugin.PluginDescriptor;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Coordinates discovery, dependency resolution, and isolated plugin loading. */
final class KernelPluginLoadCoordinator {

    private final Path pluginDirectory;
    private final Path home;
    private final KernelPluginDiscovery discovery;
    private final PluginClassLoader loader;
    private final KernelPluginShutdown shutdown;
    private final List<LocalPluginRuntime.LoadedPlugin> loaded;
    private final KernelLog log;
    private final KernelPluginContextFactory contextFactory;
    private final PluginHotReloadCoordinator hotReloadCoordinator;
    private final boolean sessionSafeMode;
    private volatile java.util.Optional<LocalPluginRuntime.StartupWindowSummary> lastStartupSummary =
            java.util.Optional.empty();

    KernelPluginLoadCoordinator(
            final Path home,
            final Path pluginDirectory,
            final KernelPluginContextFactory contextFactory,
            final KernelLog log,
            final List<LocalPluginRuntime.LoadedPlugin> loaded,
            final ParameterHookRegistry parameterHookRegistry,
            final PartHookRegistry partHookRegistry,
            final EditorObjectHookRegistry editorObjectHookRegistry,
            final ProjectLifecycleHookRegistry projectLifecycleHookRegistry,
            final PluginLifecycleLane lifecycleLane,
            final PluginLifecyclePolicy lifecyclePolicy,
            final RetainedPluginGenerations retention,
            final KernelPluginShutdown shutdown,
            final RuntimeCrashFaultRegistry crashFaults) {
        this(
                home,
                pluginDirectory,
                contextFactory,
                log,
                loaded,
                parameterHookRegistry,
                partHookRegistry,
                editorObjectHookRegistry,
                projectLifecycleHookRegistry,
                lifecycleLane,
                lifecyclePolicy,
                retention,
                shutdown,
                crashFaults,
                false);
    }

    KernelPluginLoadCoordinator(
            final Path home,
            final Path pluginDirectory,
            final KernelPluginContextFactory contextFactory,
            final KernelLog log,
            final List<LocalPluginRuntime.LoadedPlugin> loaded,
            final ParameterHookRegistry parameterHookRegistry,
            final PartHookRegistry partHookRegistry,
            final EditorObjectHookRegistry editorObjectHookRegistry,
            final ProjectLifecycleHookRegistry projectLifecycleHookRegistry,
            final PluginLifecycleLane lifecycleLane,
            final PluginLifecyclePolicy lifecyclePolicy,
            final RetainedPluginGenerations retention,
            final KernelPluginShutdown shutdown,
            final RuntimeCrashFaultRegistry crashFaults,
            final boolean sessionSafeMode) {
        this.pluginDirectory = pluginDirectory;
        this.home = home.toAbsolutePath().normalize();
        this.discovery = new KernelPluginDiscovery(pluginDirectory, log);
        this.loader = new PluginClassLoader(
                contextFactory,
                log,
                loaded,
                parameterHookRegistry,
                partHookRegistry,
                editorObjectHookRegistry,
                projectLifecycleHookRegistry,
                lifecycleLane,
                lifecyclePolicy,
                retention,
                crashFaults);
        this.contextFactory = java.util.Objects.requireNonNull(contextFactory, "contextFactory");
        this.shutdown = java.util.Objects.requireNonNull(shutdown, "shutdown");
        this.loaded = loaded;
        this.log = log;
        this.sessionSafeMode = sessionSafeMode;
        this.hotReloadCoordinator =
                new PluginHotReloadCoordinator(this.home, discovery, loader, shutdown, loaded, log, crashFaults);
    }

    PluginHotReloadCoordinator hotReloadCoordinator() {
        return hotReloadCoordinator;
    }

    java.util.Optional<LocalPluginRuntime.StartupWindowSummary> lastStartupSummary() {
        return lastStartupSummary;
    }

    /** Pre-discovered plugin candidates and diagnostics ready for wave loading. */
    record DiscoveryPlan(
            Map<String, PreviewPluginCandidate> candidates,
            List<LocalPluginRuntime.PluginFailure> failures,
            boolean configInvalid) {}

    /**
     * Scans plugin JARs and resolves configured exclusions without touching the host EDT so
     * discovery can overlap with host startup.
     */
    DiscoveryPlan discoverAll() {
        final List<LocalPluginRuntime.PluginFailure> failures = new ArrayList<>();
        if (sessionSafeMode) {
            log.info(
                    "plugin-loader",
                    "Safe Mode is active (session override); skipping third-party plugin discovery and loading.");
            return new DiscoveryPlan(new LinkedHashMap<>(), failures, false);
        }
        final Set<String> configuredDisabled;
        final boolean persistedSafeMode;
        try {
            final var configRepository =
                    new dev.turboism.config.RuntimeConfigRepository(home, code -> log.warn("plugin-loader", code));
            configuredDisabled = configRepository.disabledPlugins();
            persistedSafeMode = configRepository.safeMode();
        } catch (RuntimeException invalidConfig) {
            failures.add(new LocalPluginRuntime.PluginFailure(
                    "<config>",
                    home.resolve("config.json"),
                    "RUNTIME_CONFIG_INVALID",
                    "Plugin discovery failed closed because canonical runtime config is invalid."));
            return new DiscoveryPlan(new LinkedHashMap<>(), failures, true);
        }
        if (persistedSafeMode) {
            log.info(
                    "plugin-loader",
                    "Safe Mode is active (config.json); skipping third-party plugin discovery and loading.");
            return new DiscoveryPlan(new LinkedHashMap<>(), failures, false);
        }
        final Map<String, PreviewPluginCandidate> candidates = discovery.discover(failures);
        for (String disabledId : configuredDisabled) {
            if (candidates.remove(disabledId) != null) {
                log.info(disabledId, "Plugin lifecycle: load skipped because plugin is configured disabled");
            }
        }
        return new DiscoveryPlan(candidates, failures, false);
    }

    LocalPluginRuntime.LoadReport loadAll() {
        return loadDiscovered(discoverAll(), null);
    }

    /**
     * Loads previously discovered plugins and flushes {@code inheritedDeferral} together with the
     * load wave's own Editor UI reconciles when supplied.
     */
    LocalPluginRuntime.LoadReport loadDiscovered(final DiscoveryPlan plan, final AutoCloseable inheritedDeferral) {
        if (plan.configInvalid()) {
            closeDeferredSafely(inheritedDeferral);
            return new LocalPluginRuntime.LoadReport(List.of(), List.copyOf(plan.failures()), List.of());
        }
        if (plan.candidates().isEmpty()) {
            closeDeferredSafely(inheritedDeferral);
            log.warn("plugin-loader", "No valid plugin JARs found in " + pluginDirectory);
            return new LocalPluginRuntime.LoadReport(List.of(), List.copyOf(plan.failures()), List.of());
        }
        return loadResolved(plan.candidates(), plan.failures(), inheritedDeferral);
    }

    private void closeDeferredSafely(final AutoCloseable deferred) {
        if (deferred == null) {
            return;
        }
        try {
            deferred.close();
        } catch (Exception flushFailure) {
            log.warn("plugin-loader", "Deferred Editor UI flush reported: " + flushFailure.getMessage());
        }
    }

    private LocalPluginRuntime.LoadReport loadResolved(
            final Map<String, PreviewPluginCandidate> candidates,
            final List<LocalPluginRuntime.PluginFailure> failures,
            final AutoCloseable inheritedDeferral) {
        final DependencyResolver.ResolutionResult resolution = new DependencyResolver()
                .resolve(candidates.values().stream()
                        .map(PreviewPluginCandidate::descriptor)
                        .toList());
        final Set<String> disabled = new LinkedHashSet<>(resolution.disabledIds());
        recordDisabled(disabled, resolution.disabledReasons(), candidates, failures);
        final Map<String, List<String>> requiredDependents = requiredDependents(resolution);
        final List<LocalPluginRuntime.LoadedPluginSummary> summaries = new ArrayList<>();
        final Set<String> runtimeFailed = new LinkedHashSet<>();
        int waveIndex = 0;
        final long loadStarted = System.nanoTime();
        final long workerBusyBefore = loader.consumedLoadMillis();
        final dev.turboism.ui.host.EdtDispatch.Contention edtBefore = dev.turboism.ui.host.EdtDispatch.contention();
        final java.util.Map<String, long[]> edtLabelsBefore = dev.turboism.ui.host.EdtDispatch.labelSnapshot();
        // Editor UI families are flushed once for the whole load instead of once per plugin per
        // family: the host thread is busy booting, and every family reconcile costs a bounded EDT
        // round trip. Contributions stay logically visible immediately; the flush at the end of
        // this block realizes them and records any provider failure through the authority.
        java.util.List<java.util.List<DependencyResolver.ResolvedPlugin>> waves =
                loadWaves(resolution, candidates, disabled);
        try (AutoCloseable outerDeferred = inheritedDeferral;
                AutoCloseable deferred = contextFactory.deferEditorUiReconciles()) {
            for (List<DependencyResolver.ResolvedPlugin> wave : waves) {
                final long waveStarted = System.nanoTime();
                log.info(
                        "plugin-loader",
                        "Plugin load wave started: wave=" + (++waveIndex) + " plugins="
                                + wave.stream()
                                        .map(DependencyResolver.ResolvedPlugin::id)
                                        .toList());
                final List<PreviewPluginCandidate> ready = new ArrayList<>();
                for (DependencyResolver.ResolvedPlugin resolved : wave) {
                    final PreviewPluginCandidate candidate = candidates.get(resolved.id());
                    if (candidate == null || disabled.contains(resolved.id())) {
                        continue;
                    }
                    final List<String> failedDependencies = failedDependencies(candidate.descriptor(), runtimeFailed);
                    if (!failedDependencies.isEmpty()) {
                        failures.add(new LocalPluginRuntime.PluginFailure(
                                resolved.id(),
                                candidate.jar(),
                                "DEPENDENCY_LOAD_FAILED",
                                "Required dependency failed to load: " + String.join(", ", failedDependencies)));
                        log.warn(
                                resolved.id(),
                                "Plugin lifecycle: load skipped because required dependencies failed: "
                                        + String.join(", ", failedDependencies));
                        markRuntimeFailed(
                                resolved.id(), candidates, requiredDependents, runtimeFailed, failures, summaries);
                        continue;
                    }
                    ready.add(candidate);
                }
                // Admit the complete wave before awaiting any sibling.
                final List<PluginClassLoader.PendingLoad> pending =
                        ready.stream().map(loader::submitLoad).toList();
                for (PluginClassLoader.PendingLoad attempt : pending) {
                    final LocalPluginRuntime.LoadedPluginSummary summary = loader.finishLoad(attempt, failures);
                    if (summary == null) {
                        markRuntimeFailed(
                                attempt.candidate().descriptor().id(),
                                candidates,
                                requiredDependents,
                                runtimeFailed,
                                failures,
                                summaries);
                    } else {
                        summaries.add(summary);
                    }
                }
                log.info(
                        "plugin-loader",
                        "Plugin load wave complete: wave=" + waveIndex + " elapsedMs="
                                + java.time.Duration.ofNanos(System.nanoTime() - waveStarted)
                                        .toMillis());
            }
        } catch (Exception flushFailure) {
            // A deferred family flush reports through the authority's failure surface; the load
            // itself already completed, so this must not convert into a plugin failure.
            log.warn("plugin-loader", "Deferred Editor UI flush reported: " + flushFailure.getMessage());
        }
        log.info("plugin-loader", "Plugin load complete: loaded=" + summaries.size() + ", failed=" + failures.size());
        // Total worker time is what parallel loading actually pays for; the wall-clock window
        // divided by it is the parallelism efficiency. EDT contention is reported separately:
        // plugin enable bodies that touch host UI serialize on that single thread.
        final long loadWindowMillis = Math.max(
                0L, java.time.Duration.ofNanos(System.nanoTime() - loadStarted).toMillis());
        final long workerBusyMillis = Math.max(0L, loader.consumedLoadMillis() - workerBusyBefore);
        final dev.turboism.ui.host.EdtDispatch.Contention edtAfter = dev.turboism.ui.host.EdtDispatch.contention();
        final long edtWaitMillis = Math.max(0L, edtAfter.waitMillis() - edtBefore.waitMillis());
        final LocalPluginRuntime.StartupWindowSummary startupSummary =
                new LocalPluginRuntime.StartupWindowSummary(loadWindowMillis, workerBusyMillis, edtWaitMillis);
        lastStartupSummary = java.util.Optional.of(startupSummary);
        log.info(
                "plugin-loader",
                "Plugin load summary: windowMs=" + loadWindowMillis
                        + " workerBusyMs=" + workerBusyMillis
                        + " parallelismEfficiency=" + parallelismEfficiency(workerBusyMillis, loadWindowMillis)
                        + " edtCalls=" + (edtAfter.calls() - edtBefore.calls())
                        + " edtWaitMs=" + edtWaitMillis);
        log.info(
                "plugin-loader",
                "Plugin load EDT hot spots: "
                        + dev.turboism.ui.host.EdtDispatch.costliestLabelsSince(edtLabelsBefore, 8));
        // A bare count is not diagnosable. An exact-host run reported failed=1 with nothing
        // naming the plugin or the reason, which cost several host sessions to narrow down by
        // hand; every failure now says which plugin, which code, and why.
        for (LocalPluginRuntime.PluginFailure failure : failures) {
            log.warn(
                    "plugin-loader",
                    "Plugin failed: id=" + failure.pluginId()
                            + " code=" + failure.code()
                            + " jar=" + failure.jar()
                            + " reason=" + failure.message());
        }
        return new LocalPluginRuntime.LoadReport(
                List.copyOf(summaries),
                List.copyOf(failures),
                List.copyOf(resolution.cycles()),
                java.util.Optional.of(startupSummary));
    }

    private static String parallelismEfficiency(final long workerBusyMillis, final long windowMillis) {
        if (windowMillis <= 0L) {
            return "n/a";
        }
        return String.format(java.util.Locale.ROOT, "%.2fx", workerBusyMillis / (double) windowMillis);
    }

    /** Build only forward edges in the settled order, preserving all dependency contracts. */
    private static List<List<DependencyResolver.ResolvedPlugin>> loadWaves(
            final DependencyResolver.ResolutionResult resolution,
            final Map<String, PreviewPluginCandidate> candidates,
            final Set<String> disabled) {
        final List<DependencyResolver.ResolvedPlugin> order = resolution.loadOrder().stream()
                .filter(plugin -> !disabled.contains(plugin.id()) && candidates.containsKey(plugin.id()))
                .toList();
        final Map<String, Set<String>> dependencies = new LinkedHashMap<>();
        final Map<String, Set<String>> predecessors = new LinkedHashMap<>();
        for (DependencyResolver.ResolvedPlugin plugin : order) {
            final Set<String> direct = new LinkedHashSet<>();
            plugin.descriptor().dependencies().forEach(dependency -> direct.add(dependency.id()));
            dependencies.put(plugin.id(), direct);
            predecessors.put(plugin.id(), new LinkedHashSet<>());
        }
        final Map<String, Set<String>> transitive = new LinkedHashMap<>();
        for (DependencyResolver.ResolvedPlugin plugin : order) {
            final Set<String> reachable = new LinkedHashSet<>();
            final Deque<String> queue = new ArrayDeque<>(dependencies.get(plugin.id()));
            while (!queue.isEmpty()) {
                final String target = queue.removeFirst();
                if (reachable.add(target)) {
                    queue.addAll(dependencies.getOrDefault(target, Set.of()));
                }
            }
            transitive.put(plugin.id(), reachable);
        }
        for (int later = 0; later < order.size(); later++) {
            final DependencyResolver.ResolvedPlugin target = order.get(later);
            for (int earlier = 0; earlier < later; earlier++) {
                final DependencyResolver.ResolvedPlugin source = order.get(earlier);
                if (dependencies.get(source.id()).contains(target.id())
                        || dependencies.get(target.id()).contains(source.id())
                        || (hasEventContracts(source.descriptor()) && hasEventContracts(target.descriptor()))) {
                    predecessors.get(target.id()).add(source.id());
                }
                // A before-declarer's downstream consumers must finish before its provider:
                // a provider failure must roll back the already-loaded transitive closure.
                final boolean before = source.descriptor().dependencies().stream()
                        .anyMatch(dependency ->
                                dependency.id().equals(target.id()) && "before".equals(dependency.ordering()));
                if (before) {
                    for (int middle = earlier + 1; middle < later; middle++) {
                        final String consumer = order.get(middle).id();
                        if (transitive.get(consumer).contains(source.id())) {
                            predecessors.get(target.id()).add(consumer);
                        }
                    }
                }
            }
        }
        final List<List<DependencyResolver.ResolvedPlugin>> waves = new ArrayList<>();
        while (!predecessors.isEmpty()) {
            final List<DependencyResolver.ResolvedPlugin> wave = order.stream()
                    .filter(plugin -> predecessors.containsKey(plugin.id())
                            && predecessors.get(plugin.id()).isEmpty())
                    .toList();
            if (wave.isEmpty()) {
                throw new IllegalStateException("Resolved plugin load graph contains a cycle");
            }
            waves.add(wave);
            final Set<String> completed = new LinkedHashSet<>();
            wave.forEach(plugin -> completed.add(plugin.id()));
            completed.forEach(predecessors::remove);
            predecessors.values().forEach(required -> required.removeAll(completed));
        }
        return List.copyOf(waves);
    }

    private static boolean hasEventContracts(final PluginDescriptor descriptor) {
        return !descriptor.eventExports().isEmpty()
                || !descriptor.eventImports().isEmpty();
    }

    private void recordDisabled(
            final Set<String> disabled,
            final Map<String, String> disabledReasons,
            final Map<String, PreviewPluginCandidate> candidates,
            final List<LocalPluginRuntime.PluginFailure> failures) {
        for (String disabledId : disabled) {
            final PreviewPluginCandidate candidate = candidates.get(disabledId);
            final String reason =
                    disabledReasons.getOrDefault(disabledId, "required dependency missing, incompatible, or cyclic");
            failures.add(new LocalPluginRuntime.PluginFailure(
                    disabledId,
                    candidate == null ? pluginDirectory : candidate.jar(),
                    "DEPENDENCY_FAILED",
                    "Plugin disabled at dependency resolution: " + reason));
            log.warn(disabledId, "Plugin lifecycle: load skipped at dependency resolution: " + reason);
        }
    }

    /**
     * Maps each resolved plugin ID to the IDs of plugins that declared it as a required
     * dependency. Required references gate on the target actually loading, whatever the declared
     * ordering: a {@code before} or {@code none} declarer can already be live when its target
     * fails, so runtime failures propagate along this map in both load directions.
     */
    private static Map<String, List<String>> requiredDependents(final DependencyResolver.ResolutionResult resolution) {
        final Map<String, List<String>> dependents = new LinkedHashMap<>();
        for (DependencyResolver.ResolvedPlugin resolved : resolution.loadOrder()) {
            for (PluginDescriptor.DependencyRef dependency :
                    resolved.descriptor().dependencies()) {
                if ("required".equals(dependency.type())) {
                    dependents
                            .computeIfAbsent(dependency.id(), key -> new ArrayList<>())
                            .add(resolved.id());
                }
            }
        }
        return dependents;
    }

    /**
     * Marks a plugin as failed at runtime and propagates to every required dependent, whichever
     * load direction the declared ordering used. Dependents still ahead in the load order are
     * skipped later by {@link #failedDependencies}; dependents already live — possible under
     * {@code before} or {@code none} — are unloaded through the normal loaded-generation shutdown
     * path so none stay falsely healthy.
     *
     * <p>The whole transitive dependent closure is fenced before teardown: every live member's
     * event owner stops admitting callbacks and every member leaves the live lists up front, so a
     * close that blocks cannot leave later members accepting work or reporting healthy. Members
     * are then unloaded dependents-first — a plugin is torn down before any member it requires —
     * from the references captured at fence time.</p>
     */
    private void markRuntimeFailed(
            final String failedId,
            final Map<String, PreviewPluginCandidate> candidates,
            final Map<String, List<String>> requiredDependents,
            final Set<String> runtimeFailed,
            final List<LocalPluginRuntime.PluginFailure> failures,
            final List<LocalPluginRuntime.LoadedPluginSummary> summaries) {
        if (!runtimeFailed.add(failedId)) {
            return;
        }
        final Set<String> closure = new LinkedHashSet<>();
        final Deque<String> queue = new ArrayDeque<>();
        queue.addLast(failedId);
        while (!queue.isEmpty()) {
            for (String dependentId : requiredDependents.getOrDefault(queue.removeFirst(), List.of())) {
                if (!runtimeFailed.contains(dependentId) && closure.add(dependentId)) {
                    queue.addLast(dependentId);
                }
            }
        }
        runtimeFailed.addAll(closure);
        final List<LocalPluginRuntime.LoadedPlugin> fenced = new ArrayList<>();
        for (String dependentId : unloadOrder(closure, candidates)) {
            loaded.stream()
                    .filter(plugin -> plugin.runtime().id().equals(dependentId))
                    .findFirst()
                    .ifPresent(fenced::add);
        }
        shutdown.fence(fenced);
        for (LocalPluginRuntime.LoadedPlugin live : fenced) {
            loaded.remove(live);
            summaries.removeIf(summary -> summary.id().equals(live.runtime().id()));
        }
        for (LocalPluginRuntime.LoadedPlugin live : fenced) {
            final String dependentId = live.runtime().id();
            final List<String> failedDependencies =
                    failedDependencies(live.runtime().descriptor(), runtimeFailed);
            final LocalPluginRuntime.LoadedPluginSummary unloadSummary = shutdown.unloadOne(live);
            failures.add(new LocalPluginRuntime.PluginFailure(
                    dependentId,
                    live.jar(),
                    "DEPENDENCY_LOAD_FAILED",
                    "Required dependencies failed after this plugin loaded: "
                            + String.join(", ", failedDependencies)
                            + "; plugin unloaded (unload=" + unloadSummary.unloadState() + ")"));
            log.warn(
                    dependentId,
                    "Plugin lifecycle: unloaded because required dependencies failed after load: "
                            + String.join(", ", failedDependencies));
        }
    }

    /**
     * Orders a fenced dependent closure for teardown: dependents unload before the members they
     * require, so a still-live plugin never observes a dependency already disposed. Ties and any
     * residual required-cycles fall back to the order the plugins originally loaded in.
     */
    private List<String> unloadOrder(final Set<String> closure, final Map<String, PreviewPluginCandidate> candidates) {
        final Map<String, Integer> loadIndex = new HashMap<>();
        for (int index = 0; index < loaded.size(); index++) {
            loadIndex.put(loaded.get(index).runtime().id(), index);
        }
        final Map<String, Set<String>> requiresWithin = new LinkedHashMap<>();
        final Map<String, Set<String>> requiredBy = new LinkedHashMap<>();
        for (String member : closure) {
            requiresWithin.put(member, new LinkedHashSet<>());
            requiredBy.put(member, new LinkedHashSet<>());
        }
        for (String member : closure) {
            final PreviewPluginCandidate candidate = candidates.get(member);
            if (candidate == null) {
                continue;
            }
            final PluginDescriptor descriptor = candidate.descriptor();
            for (PluginDescriptor.DependencyRef dependency : descriptor.dependencies()) {
                if ("required".equals(dependency.type()) && closure.contains(dependency.id())) {
                    requiresWithin.get(member).add(dependency.id());
                    requiredBy.get(dependency.id()).add(member);
                }
            }
        }
        final List<String> order = new ArrayList<>();
        final Set<String> pending = new LinkedHashSet<>(closure);
        while (true) {
            final String next = pending.stream()
                    .filter(member -> requiredBy.get(member).isEmpty())
                    .min(java.util.Comparator.comparingInt(member -> loadIndex.getOrDefault(member, -1)))
                    .orElse(null);
            if (next == null) {
                // Mutual required references leave no dependency-free member; the residual order
                // is arbitrary but must stay deterministic.
                pending.stream()
                        .sorted(java.util.Comparator.comparingInt(member -> loadIndex.getOrDefault(member, -1)))
                        .forEach(order::add);
                break;
            }
            order.add(next);
            pending.remove(next);
            for (String target : requiresWithin.get(next)) {
                requiredBy.get(target).remove(next);
            }
        }
        return order;
    }

    private static List<String> failedDependencies(final PluginDescriptor descriptor, final Set<String> runtimeFailed) {
        return descriptor.dependencies().stream()
                .filter(dependency -> "required".equals(dependency.type()))
                .map(PluginDescriptor.DependencyRef::id)
                .filter(runtimeFailed::contains)
                .toList();
    }
}
