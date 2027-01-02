package dev.turboism.kernel;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.host.HostSession;
import dev.turboism.core.runtime.DefaultWorkBudgetPolicy;
import dev.turboism.core.runtime.RuntimeScheduler;
import dev.turboism.core.runtime.work.PluginWorkExecutorRegistry;
import dev.turboism.internal.core.CorePluginManagement;
import dev.turboism.kernel.logging.RuntimeCrashFaultRegistry;
import dev.turboism.pluginmanagement.RuntimePluginManagementService;
import dev.turboism.script.host.PythonHostConfiguration;
import dev.turboism.sdk.runtime.PluginLifecycleEvent;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Verifies the runtime crash fault registry, {@link RuntimePluginManagementService} failure
 * projection, topological reverse-order cascade unloading of active {@code required} dependents,
 * {@link PluginLifecycleEvent.Outcome#CRASHED} event publication, and post-crash hot-load recovery.
 */
final class RuntimeCrashFaultRegistryIntegrationTest {

    @TempDir
    Path temporary;

    @Test
    void registryRecordsProjectsAndClearsFaults() {
        final RuntimeCrashFaultRegistry registry = new RuntimeCrashFaultRegistry();
        final Instant ts = Instant.parse("2026-12-24T00:00:00Z");

        registry.record("dev.example.a", RuntimeCrashFaultRegistry.WORKER_CRASHED, "stderr: OOM killed", ts);
        final var fault = registry.find("dev.example.a").orElseThrow();
        assertEquals("dev.example.a", fault.pluginId());
        assertEquals(RuntimeCrashFaultRegistry.WORKER_CRASHED, fault.code());
        assertEquals("stderr: OOM killed", fault.detail());
        assertEquals(ts, fault.occurredAt());
        assertEquals("WORKER_CRASHED", registry.failureCodesById().get("dev.example.a"));
        assertEquals("stderr: OOM killed", registry.failureDetailsById().get("dev.example.a"));

        registry.clear("dev.example.a");
        assertTrue(registry.find("dev.example.a").isEmpty());
        assertTrue(registry.failureCodesById().isEmpty());
        assertTrue(registry.failureDetailsById().isEmpty());
    }

    @Test
    void pythonWorkerCrashProjectsFailureStateWithStderrSummaryAndClearsOnHotLoadRecovery() throws Exception {
        final Path home = temporary.resolve("py-crash-projection-home");
        assertTrue(PythonHostConfiguration.resolve(home).enabled(), "Python 3.10+ interpreter is required");

        final String pluginId = "dev.example.pycrash.projection";
        final String stderrMarker = "FATAL_STDERR_MARKER_OOM_991";
        final Path pidFile = temporary.resolve("projection-pid.txt");
        final Path pluginDir = home.resolve("plugins").resolve("py-crash-projection");
        writePythonPlugin(pluginDir, pluginId, "0.1.0", true, List.of(), pidFile, stderrMarker);

        try (LocalPluginRuntime runtime = createRuntime(home)) {
            runtime.loadAll();
            final PluginHotReloadCoordinator coordinator = runtime.hotReloadCoordinator();
            final RuntimePluginManagementService management = runtime.pluginManagement();
            assertTrue(coordinator.isLoaded(pluginId), "Plugin must load cleanly initially");

            final CountDownLatch crashEventLatch = new CountDownLatch(1);
            final List<PluginLifecycleEvent> lifecycleEvents = new CopyOnWriteArrayList<>();
            final var broker = runtime.eventBroker();
            final var observer = broker.pluginOwner("test.crash-projection-observer");
            broker.subscribe(observer, PluginLifecycleEvent.class, event -> {
                lifecycleEvents.add(event);
                if (pluginId.equals(event.pluginId()) && event.phase() == PluginLifecycleEvent.Phase.UNLOAD) {
                    crashEventLatch.countDown();
                }
            });

            final long pid = Long.parseLong(
                    Files.readString(pidFile, StandardCharsets.UTF_8).trim());
            ProcessHandle.of(pid).ifPresent(ProcessHandle::destroyForcibly);

            assertTrue(
                    crashEventLatch.await(10, TimeUnit.SECONDS),
                    "Kernel must publish UNLOAD lifecycle event when worker crashes");
            assertFalse(coordinator.isLoaded(pluginId), "Crashed plugin must be unloaded");

            final CorePluginManagement.PluginInfo crashedInfo = findPluginInfo(management, pluginId);
            assertEquals(
                    RuntimeCrashFaultRegistry.WORKER_CRASHED,
                    crashedInfo.effectiveState(),
                    "Crashed plugin must report WORKER_CRASHED rather than falling back to DISCOVERED");
            assertNotEquals("DISCOVERED", crashedInfo.effectiveState());

            final String detail = management.failureDetail(pluginId).orElse("");
            assertTrue(
                    detail.contains(stderrMarker),
                    "Failure detail must include worker stderrSummary; actual=" + detail);

            final List<PluginLifecycleEvent> unloadEvents = lifecycleEvents.stream()
                    .filter(e -> pluginId.equals(e.pluginId()) && e.phase() == PluginLifecycleEvent.Phase.UNLOAD)
                    .toList();
            assertEquals(1, unloadEvents.size(), "Exactly one UNLOAD event expected for crashed plugin");
            assertEquals(
                    PluginLifecycleEvent.Outcome.CRASHED, unloadEvents.get(0).outcome());

            // Recover the crashed plugin via hotLoad and verify the old crash fault is cleared.
            final var recovered = coordinator.hotLoad(pluginDir);
            assertTrue(recovered.succeeded(), "Manual hotLoad recovery must succeed: " + recovered.message());
            assertTrue(coordinator.isLoaded(pluginId));

            final CorePluginManagement.PluginInfo recoveredInfo = findPluginInfo(management, pluginId);
            assertEquals("ENABLED", recoveredInfo.effectiveState());
            assertEquals("ENABLED", recoveredInfo.desiredState());
            assertTrue(
                    management.failureDetail(pluginId).isEmpty(),
                    "Old crash fault record must be cleared after successful hotLoad recovery");
        }
    }

    @Test
    void pythonWorkerCrashCascadesRequiredDependentsInReverseOrderAndEmitsDistinguishableEvents() throws Exception {
        final Path home = temporary.resolve("py-crash-cascade-home");
        assertTrue(PythonHostConfiguration.resolve(home).enabled(), "Python 3.10+ interpreter is required");

        final String pluginA = "dev.example.cascade.a";
        final String pluginB = "dev.example.cascade.b";
        final String pluginC = "dev.example.cascade.c";
        final String siblingS = "dev.example.cascade.sibling";
        final String stderrMarker = "CASCADE_STDERR_MARKER_773";

        final Path pidA = temporary.resolve("a-pid.txt");
        final Path pidB = temporary.resolve("b-pid.txt");
        final Path pidC = temporary.resolve("c-pid.txt");
        final Path pidS = temporary.resolve("s-pid.txt");

        final Path dirA = home.resolve("plugins").resolve("cascade-a");
        final Path dirB = home.resolve("plugins").resolve("cascade-b");
        final Path dirC = home.resolve("plugins").resolve("cascade-c");
        final Path dirS = home.resolve("plugins").resolve("cascade-s");

        writePythonPlugin(dirA, pluginA, "0.1.0", true, List.of(), pidA, stderrMarker);
        writePythonPlugin(dirB, pluginB, "0.1.0", true, List.of(pluginA), pidB, "");
        writePythonPlugin(dirC, pluginC, "0.1.0", true, List.of(pluginB), pidC, "");
        writePythonPlugin(dirS, siblingS, "0.1.0", true, List.of(), pidS, "");

        try (LocalPluginRuntime runtime = createRuntime(home)) {
            runtime.loadAll();
            final PluginHotReloadCoordinator coordinator = runtime.hotReloadCoordinator();
            final RuntimePluginManagementService management = runtime.pluginManagement();
            assertTrue(coordinator.isLoaded(pluginA), "Plugin A must load");
            assertTrue(coordinator.isLoaded(pluginB), "Plugin B must load");
            assertTrue(coordinator.isLoaded(pluginC), "Plugin C must load");
            assertTrue(coordinator.isLoaded(siblingS), "Sibling S must load");

            final CountDownLatch allCrashedUnloaded = new CountDownLatch(3);
            final CountDownLatch siblingUnloadedLatch = new CountDownLatch(1);
            final List<PluginLifecycleEvent> unloadVerdicts = new CopyOnWriteArrayList<>();
            final List<PluginLifecycleEvent.After> afterVerdicts = new CopyOnWriteArrayList<>();
            final var broker = runtime.eventBroker();
            final var observer = broker.pluginOwner("test.crash-cascade-observer");
            broker.subscribe(observer, PluginLifecycleEvent.class, event -> {
                if (event.phase() == PluginLifecycleEvent.Phase.UNLOAD) {
                    unloadVerdicts.add(event);
                    if (pluginA.equals(event.pluginId())
                            || pluginB.equals(event.pluginId())
                            || pluginC.equals(event.pluginId())) {
                        allCrashedUnloaded.countDown();
                    } else if (siblingS.equals(event.pluginId())) {
                        siblingUnloadedLatch.countDown();
                    }
                }
            });
            final CountDownLatch allAfterUnloaded = new CountDownLatch(3);
            broker.subscribe(observer, PluginLifecycleEvent.After.class, after -> {
                if (after.verdict().phase() == PluginLifecycleEvent.Phase.UNLOAD) {
                    afterVerdicts.add(after);
                    final String id = after.verdict().pluginId();
                    if (pluginA.equals(id) || pluginB.equals(id) || pluginC.equals(id)) {
                        allAfterUnloaded.countDown();
                    }
                }
            });

            final long workerPidA = Long.parseLong(
                    Files.readString(pidA, StandardCharsets.UTF_8).trim());
            final long workerPidS = Long.parseLong(
                    Files.readString(pidS, StandardCharsets.UTF_8).trim());

            // Kill plugin A's worker process to trigger the crash cascade.
            ProcessHandle.of(workerPidA).ifPresent(ProcessHandle::destroyForcibly);

            assertTrue(
                    allCrashedUnloaded.await(15, TimeUnit.SECONDS),
                    "Plugin A and its transitive required dependents B and C must all be unloaded");
            assertTrue(
                    allAfterUnloaded.await(15, TimeUnit.SECONDS),
                    "PluginLifecycleEvent.After must settle for all three crashed plugins");
            assertFalse(coordinator.isLoaded(pluginA), "Crashed plugin A must be unloaded");
            assertFalse(coordinator.isLoaded(pluginB), "Required dependent B must be cascade-unloaded");
            assertFalse(coordinator.isLoaded(pluginC), "Transitive required dependent C must be cascade-unloaded");
            assertTrue(coordinator.isLoaded(siblingS), "Independent sibling S must remain loaded");
            assertTrue(
                    ProcessHandle.of(workerPidS).map(ProcessHandle::isAlive).orElse(false),
                    "Independent sibling S worker must remain alive");

            // Verify topological reverse order: C before B, B before A, all with Outcome.CRASHED.
            final List<String> crashOrder = unloadVerdicts.stream()
                    .filter(e -> e.outcome() == PluginLifecycleEvent.Outcome.CRASHED)
                    .map(PluginLifecycleEvent::pluginId)
                    .toList();
            assertEquals(
                    List.of(pluginC, pluginB, pluginA),
                    crashOrder,
                    "Dependents must cascade-unload in topological reverse order (C -> B -> A) with Outcome.CRASHED");
            assertEquals(
                    List.of(pluginC, pluginB, pluginA),
                    afterVerdicts.stream()
                            .filter(a -> a.verdict().outcome() == PluginLifecycleEvent.Outcome.CRASHED)
                            .map(a -> a.verdict().pluginId())
                            .toList(),
                    "PluginLifecycleEvent.After must mirror the CRASHED verdicts");

            // Verify management view projects explicit crash states and diagnostic details.
            assertEquals(
                    RuntimeCrashFaultRegistry.WORKER_CRASHED,
                    findPluginInfo(management, pluginA).effectiveState());
            assertEquals(
                    RuntimeCrashFaultRegistry.DEPENDENCY_CRASHED,
                    findPluginInfo(management, pluginB).effectiveState());
            assertEquals(
                    RuntimeCrashFaultRegistry.DEPENDENCY_CRASHED,
                    findPluginInfo(management, pluginC).effectiveState());
            assertEquals("ENABLED", findPluginInfo(management, siblingS).effectiveState());

            assertTrue(management.failureDetail(pluginA).orElse("").contains(stderrMarker));
            assertTrue(management.failureDetail(pluginB).orElse("").contains(pluginA));
            assertTrue(management.failureDetail(pluginC).orElse("").contains(pluginA));

            // Idempotent duplicate crash signal must not emit extra events or fail.
            final var duplicate = coordinator.unloadCrashedPlugin(pluginA, "duplicate crash signal");
            assertTrue(duplicate.succeeded());
            assertEquals(
                    3,
                    unloadVerdicts.stream()
                            .filter(e -> e.outcome() == PluginLifecycleEvent.Outcome.CRASHED)
                            .count());

            // Normal hotUnload of sibling S must emit UNLOAD/SUCCEEDED, distinguishable from CRASHED.
            final var normalUnload = coordinator.hotUnload(siblingS);
            assertTrue(normalUnload.succeeded(), "Normal hotUnload must succeed: " + normalUnload.message());
            assertTrue(
                    siblingUnloadedLatch.await(10, TimeUnit.SECONDS),
                    "Normal hotUnload must publish UNLOAD lifecycle event for sibling S");
            final List<PluginLifecycleEvent> siblingUnloads = unloadVerdicts.stream()
                    .filter(e -> siblingS.equals(e.pluginId()))
                    .toList();
            assertEquals(1, siblingUnloads.size());
            assertEquals(
                    PluginLifecycleEvent.Outcome.SUCCEEDED,
                    siblingUnloads.get(0).outcome());

            // Recover A -> B -> C via hotLoad and verify all crash faults clear cleanly.
            assertTrue(coordinator.hotLoad(dirA).succeeded(), "Recovering A must succeed");
            assertTrue(coordinator.hotLoad(dirB).succeeded(), "Recovering B must succeed");
            assertTrue(coordinator.hotLoad(dirC).succeeded(), "Recovering C must succeed");
            assertEquals("ENABLED", findPluginInfo(management, pluginA).effectiveState());
            assertEquals("ENABLED", findPluginInfo(management, pluginB).effectiveState());
            assertEquals("ENABLED", findPluginInfo(management, pluginC).effectiveState());
            assertTrue(management.failureDetail(pluginA).isEmpty());
            assertTrue(management.failureDetail(pluginB).isEmpty());
            assertTrue(management.failureDetail(pluginC).isEmpty());
        }
    }

    private static CorePluginManagement.PluginInfo findPluginInfo(
            final RuntimePluginManagementService management, final String pluginId) {
        return management.plugins().stream()
                .filter(info -> pluginId.equals(info.id()))
                .findFirst()
                .orElseThrow(() -> new AssertionError("Plugin not found in management catalog: " + pluginId));
    }

    private LocalPluginRuntime createRuntime(final Path home) throws IOException {
        final RuntimeScheduler scheduler = new RuntimeScheduler(
                new DefaultWorkBudgetPolicy(),
                new PluginWorkExecutorRegistry(1, 16, ignored -> {}, Clock.systemUTC()),
                ignored -> {});
        final HostSession host = new HostSession(Optional::empty);
        final KernelLog log = new KernelLog(home.resolve("logs/turboism.log"));
        return new LocalPluginRuntime(home, scheduler, host.adapterAccess(), log, (id, phase) -> {});
    }

    private static void writePythonPlugin(
            final Path pluginDir,
            final String pluginId,
            final String version,
            final boolean hotReload,
            final List<String> requiredDeps,
            final Path pidFile,
            final String stderrMarker)
            throws IOException {
        Files.createDirectories(pluginDir);
        final StringBuilder depsJson = new StringBuilder("[");
        for (int i = 0; i < requiredDeps.size(); i++) {
            if (i > 0) depsJson.append(", ");
            depsJson.append("""
                    {"id": "%s", "type": "required", "version": "[0.1.0,1.0.0)", "ordering": "after", "reason": "Test required dependency"}""".formatted(requiredDeps.get(i)));
        }
        depsJson.append("]");

        final String manifest = """
                {
                  "schemaVersion": 2,
                  "id": "%s",
                  "name": "Python Crash Test Plugin",
                  "version": "%s",
                  "language": "python",
                  "entry": "main.py",
                  "hotReload": %s,
                  "dependencies": %s,
                  "permissions": [{"id": "turboism.file.write", "scope": "application", "reason": "Write test marker files"}],
                  "environment": {"requiresCubism": false, "ui": "none"}
                }
                """.formatted(pluginId, version, hotReload, depsJson);
        Files.writeString(pluginDir.resolve("plugin.json"), manifest, StandardCharsets.UTF_8);

        final String stderrStatement = stderrMarker == null || stderrMarker.isBlank()
                ? ""
                : "    sys.stderr.write(" + quotePythonString(stderrMarker + "\n") + ")\n    sys.stderr.flush()\n";
        final String mainPy =
                """
                import os
                import sys
                from pathlib import Path

                def init(ctx):
                    Path(%s).write_text(str(os.getpid()), encoding="utf-8")

                def enable():
                %s    pass

                def disable():
                    pass

                def shutdown():
                    pass
                """.formatted(quotePythonString(pidFile.toAbsolutePath().toString()), stderrStatement);
        Files.writeString(pluginDir.resolve("main.py"), mainPy, StandardCharsets.UTF_8);
    }

    private static String quotePythonString(final String value) {
        return "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n") + "\"";
    }
}
