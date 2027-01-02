package dev.turboism.kernel;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.node.ObjectNode;
import dev.turboism.adapter.cubism.performance.PerformanceFpsHook;
import dev.turboism.adapter.cubism.performance.PerformanceFpsHookRegistry;
import dev.turboism.adapter.host.HostSession;
import dev.turboism.cleanup.CleanupEvidenceCollector;
import dev.turboism.config.RuntimeTypedPluginConfigRegistry;
import dev.turboism.core.descriptor.CorePluginDescriptor;
import dev.turboism.core.lifecycle.PluginLifecycleState;
import dev.turboism.core.plugin.PluginRuntime;
import dev.turboism.core.runtime.DefaultWorkBudgetPolicy;
import dev.turboism.core.runtime.RuntimeScheduler;
import dev.turboism.core.runtime.work.PluginWorkExecutorRegistry;
import dev.turboism.hostread.SharedAsyncHostReadLane;
import dev.turboism.i18n.RuntimePluginLocalization;
import dev.turboism.internal.core.CoreFrameworkUpdates;
import dev.turboism.kernel.lifecycle.PluginGenerationGuard;
import dev.turboism.kernel.report.KernelReportType;
import dev.turboism.kernel.wiring.KernelPluginContextFactory;
import dev.turboism.kernel.wiring.KernelPluginServicesFactory;
import dev.turboism.pluginmanagement.PluginMarketService;
import dev.turboism.pluginmanagement.RuntimePluginAutoUpdater;
import dev.turboism.pluginmanagement.RuntimePluginManagementService;
import dev.turboism.pluginmanagement.install.PluginInstallOrchestrator;
import dev.turboism.sdk.config.ConfigCodecs;
import dev.turboism.sdk.config.ConfigKey;
import dev.turboism.sdk.config.ConfigSchema;
import dev.turboism.sdk.config.PluginConfigException;
import dev.turboism.sdk.config.PluginConfigRegistry;
import dev.turboism.sdk.performance.PerformanceSampleEvent;
import dev.turboism.sdk.permission.PermissionIds;
import dev.turboism.sdk.plugin.DisposableScope;
import dev.turboism.sdk.plugin.GuardedServiceFixture;
import dev.turboism.sdk.plugin.PluginDescriptor;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.plugin.TurboismPlugin;
import dev.turboism.sdk.storage.StoragePath;
import dev.turboism.sdk.storage.StorageRoot;
import dev.turboism.sdk.task.FixedDelayTaskRequest;
import dev.turboism.sdk.task.PluginTaskKind;
import dev.turboism.sdk.task.PluginTaskPriority;
import dev.turboism.sdk.task.TaskId;
import dev.turboism.sdk.ui.UserFileLifetime;
import dev.turboism.sdk.ui.UserFileMode;
import dev.turboism.sdk.ui.UserFileRequest;
import dev.turboism.storage.RuntimePluginStorage;
import dev.turboism.task.RuntimePluginTaskScheduler;
import dev.turboism.test.concurrent.Await;
import dev.turboism.testkit.RuntimeTestKit;
import dev.turboism.update.RuntimeUpdateService;
import dev.turboism.userfile.RuntimeUserFileAccessService;
import dev.turboism.userfile.UserFileGrantSource;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class LocalPluginRuntimeCloseTest {

    @TempDir
    Path temporary;

    @Test
    void sharedPerformanceCloseFailureDoesNotSkipHostLaneAndCanBeRetried() throws Exception {
        final AtomicBoolean allowRestore = new AtomicBoolean();
        final AtomicBoolean installed = new AtomicBoolean();
        final AtomicInteger restoreAttempts = new AtomicInteger();
        final PerformanceFpsHook hook = new PerformanceFpsHook() {
            @Override
            public void install() {
                installed.set(true);
            }

            @Override
            public boolean isInstalled() {
                return installed.get();
            }

            @Override
            public long renderSceneCalls() {
                return 0;
            }

            @Override
            public void close() {
                restoreAttempts.incrementAndGet();
                if (!allowRestore.get()) throw new IllegalStateException("injected restoration failure");
                installed.set(false);
            }
        };
        PerformanceFpsHookRegistry.publish(hook);
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler(Clock.systemUTC(), 1, 4);
        final HostSession hostSession = new HostSession(Optional::empty);
        try (KernelLog log = new KernelLog(temporary.resolve("failure-cleanup.log"))) {
            final LocalPluginRuntime runtime = new LocalPluginRuntime(temporary, scheduler, hostSession, log);
            try {
                assertFalse(
                        hook.isInstalled(),
                        "zero-subscriber session must not mount PerformanceFpsHook during initialization");
                final KernelPluginServicesFactory servicesFactory = servicesFactory(runtime);
                final dev.turboism.core.event.RuntimeEventBroker.Owner observer =
                        servicesFactory.admitEventOwner("dev.example.perf-close-test");
                observer.activate();
                servicesFactory.eventBroker().subscribe(observer.key(), PerformanceSampleEvent.class, ignored -> {});
                assertTrue(
                        hook.isInstalled(),
                        "PerformanceSampleEvent subscription must mount PerformanceFpsHook on demand");

                final SharedAsyncHostReadLane lane = hostReadLane(runtime);
                assertThrows(IllegalStateException.class, runtime::close);
                assertTrue(lane.isClosed(), "earlier shared-service failure must not skip the final host read lane");
                final int failedAttempts = restoreAttempts.get();
                allowRestore.set(true);
                runtime.close();
                assertTrue(restoreAttempts.get() > failedAttempts, "incomplete cleanup must retain a retry route");
                final int completedAttempts = restoreAttempts.get();
                runtime.close();
                assertEquals(completedAttempts, restoreAttempts.get(), "successful stages are not repeated");
            } finally {
                allowRestore.set(true);
                runtime.close();
            }
        } finally {
            PerformanceFpsHookRegistry.clear(hook);
            hostSession.close();
            scheduler.shutdown();
        }
    }

    @Test
    void closeUnbindsArchiveAndExportBridgesIdempotentlyWithCasSafety() throws Exception {
        final RuntimeScheduler scheduler1 = RuntimeTestKit.scheduler(Clock.systemUTC(), 1, 4);
        final HostSession hostSession1 = new HostSession(Optional::empty);
        final RuntimeScheduler scheduler2 = RuntimeTestKit.scheduler(Clock.systemUTC(), 1, 4);
        final HostSession hostSession2 = new HostSession(Optional::empty);
        final var archiveService = dev.turboism.adapter.cubism.archive.NativeDocumentArchiveBridge.service();
        try (KernelLog log1 = new KernelLog(temporary.resolve("archive-close-1.log"));
                KernelLog log2 = new KernelLog(temporary.resolve("archive-close-2.log"))) {
            // 1. Single runtime start -> close clears all static bridges and coordinator hooks.
            final LocalPluginRuntime runtime = new LocalPluginRuntime(
                    temporary.resolve("home-1"),
                    scheduler1,
                    hostSession1,
                    log1,
                    (dev.turboism.internal.core.ShellAdmission) null);
            assertTrue(archiveService.attachedEventBroker() != null, "eventBroker should be attached");
            assertTrue(
                    dev.turboism.adapter.cubism.lifecycle.NativeProjectLifecycleBridge.archiveLifecycleSink() != null,
                    "ARCHIVE_SINK should be installed");
            assertTrue(
                    dev.turboism.adapter.cubism.command.export.RuntimeModelExportHooks.active() != null,
                    "RuntimeModelExportHooks should be installed");
            assertTrue(hostSession1.projectFileLifecycle().hasInternalArchiveListeners());
            assertTrue(hostSession1.editorObjectLifecycle().exportLifecycle().hasInternalArchiveHook());

            runtime.close();

            assertEquals(null, archiveService.attachedEventBroker(), "eventBroker must be detached on close");
            assertEquals(
                    null,
                    dev.turboism.adapter.cubism.lifecycle.NativeProjectLifecycleBridge.archiveLifecycleSink(),
                    "ARCHIVE_SINK must be cleared on close");
            assertEquals(
                    null,
                    dev.turboism.adapter.cubism.command.export.RuntimeModelExportHooks.active(),
                    "RuntimeModelExportHooks must be cleared on close");
            assertFalse(hostSession1.projectFileLifecycle().hasInternalArchiveListeners());
            assertFalse(hostSession1.editorObjectLifecycle().exportLifecycle().hasInternalArchiveHook());

            // Repeated close is idempotent.
            runtime.close();
            assertEquals(null, archiveService.attachedEventBroker());
            assertEquals(
                    null, dev.turboism.adapter.cubism.lifecycle.NativeProjectLifecycleBridge.archiveLifecycleSink());
            assertEquals(null, dev.turboism.adapter.cubism.command.export.RuntimeModelExportHooks.active());

            // 2. CAS safety: closing an older runtime after a newer runtime started must NOT clear the newer bindings.
            final HostSession hostSessionOld = new HostSession(Optional::empty);
            final LocalPluginRuntime older = new LocalPluginRuntime(
                    temporary.resolve("home-old"),
                    scheduler1,
                    hostSessionOld,
                    log1,
                    (dev.turboism.internal.core.ShellAdmission) null);
            final LocalPluginRuntime newer = new LocalPluginRuntime(
                    temporary.resolve("home-new"),
                    scheduler2,
                    hostSession2,
                    log2,
                    (dev.turboism.internal.core.ShellAdmission) null);
            try {
                final var newerBroker = archiveService.attachedEventBroker();
                final var newerSink =
                        dev.turboism.adapter.cubism.lifecycle.NativeProjectLifecycleBridge.archiveLifecycleSink();
                final var newerExportHook = dev.turboism.adapter.cubism.command.export.RuntimeModelExportHooks.active();
                assertTrue(newerBroker != null);
                assertTrue(newerSink != null);
                assertTrue(newerExportHook != null);

                older.close();
                older.close();

                assertEquals(
                        newerBroker, archiveService.attachedEventBroker(), "stale close must not clear newer broker");
                assertEquals(
                        newerSink,
                        dev.turboism.adapter.cubism.lifecycle.NativeProjectLifecycleBridge.archiveLifecycleSink(),
                        "stale close must not clear newer ARCHIVE_SINK");
                assertEquals(
                        newerExportHook,
                        dev.turboism.adapter.cubism.command.export.RuntimeModelExportHooks.active(),
                        "stale close must not clear newer RuntimeModelExportHooks");

                newer.close();
                assertEquals(null, archiveService.attachedEventBroker());
                assertEquals(
                        null,
                        dev.turboism.adapter.cubism.lifecycle.NativeProjectLifecycleBridge.archiveLifecycleSink());
                assertEquals(null, dev.turboism.adapter.cubism.command.export.RuntimeModelExportHooks.active());
            } finally {
                older.close();
                newer.close();
                hostSessionOld.close();
            }
        } finally {
            hostSession1.close();
            hostSession2.close();
            scheduler1.shutdown();
            scheduler2.shutdown();
        }
    }

    @Test
    void closeAttemptsEveryStageRetainsUnsafeLoaderAndClosesSharedLaneLast() throws Exception {
        final List<String> order = Collections.synchronizedList(new ArrayList<>());
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler(Clock.systemUTC(), 1, 4);
        final HostSession hostSession = new HostSession(Optional::empty);
        final Path logFile = temporary.resolve("logs/turboism.log");
        try (KernelLog log = new KernelLog(logFile)) {
            final LocalPluginRuntime runtime = new LocalPluginRuntime(temporary, scheduler, hostSession, log);
            final SharedAsyncHostReadLane lane = hostReadLane(runtime);
            final TrackingClassLoader healthyLoader = new TrackingClassLoader("healthy", lane, order);
            final TrackingClassLoader failingLoader = new TrackingClassLoader("failing", lane, order);

            addLoaded(
                    runtime,
                    loaded(
                            "dev.example.healthy",
                            new RecordingPlugin("healthy", order, false),
                            scope("healthy", order, false),
                            healthyLoader));
            addLoaded(
                    runtime,
                    loaded(
                            "dev.example.failing",
                            new RecordingPlugin("failing", order, true),
                            scope("failing", order, true),
                            failingLoader));

            runtime.close();

            assertTrue(order.contains("failing-disable"));
            assertTrue(order.contains("failing-shutdown"));
            assertTrue(order.contains("failing-scope"));
            assertTrue(order.contains("healthy-disable"));
            assertTrue(order.contains("healthy-shutdown"));
            assertTrue(order.contains("healthy-scope"));
            assertTrue(order.contains("healthy-loader:false"));
            assertTrue(
                    order.indexOf("healthy-disable") > order.indexOf("failing-scope"),
                    "one plugin failure must not prevent the next plugin close");
            assertFalse(order.stream().anyMatch(value -> value.startsWith("failing-loader")));
            assertTrue(lane.isClosed());

            final List<LocalPluginRuntime.LoadedPluginSummary> summaries = runtime.reportSummaries();
            final LocalPluginRuntime.LoadedPluginSummary failing = summaries.stream()
                    .filter(summary -> summary.id().equals("dev.example.failing"))
                    .findFirst()
                    .orElseThrow();
            assertEquals("FAILED", failing.scopeCleanupState());
            assertEquals(
                    "NOT_STARTED",
                    failing.classloaderCleanupState(),
                    "a failed scope must retain the ClassLoader without reporting a close attempt");
            assertEquals(
                    List.of(
                            "PLUGIN_DISABLE_FAILED",
                            "PLUGIN_SHUTDOWN_FAILED",
                            "PLUGIN_SCOPE_CLEANUP_FAILED",
                            "PLUGIN_CLASSLOADER_RETAINED"),
                    failing.failures().stream()
                            .map(LocalPluginRuntime.PluginSummaryFailure::code)
                            .toList());
            assertTrue(failing.failures().stream()
                    .allMatch(failure -> !failure.message().contains("private")
                            && !failure.message().contains("C:/Users")));
            assertEquals(
                    new KernelRuntime.ShutdownReportCounts(2, 1, 1, 1, 1, 1),
                    KernelRuntime.shutdownReportCounts(summaries),
                    "report counts must reflect attempted shutdown and cleanup stages");
            final ObjectNode report = previewRuntimeReport(summaries);
            assertEquals(
                    2,
                    report.path("payload")
                            .path("shutdownCounts")
                            .path("attempted")
                            .asInt());
            assertEquals(
                    1,
                    report.path("payload")
                            .path("shutdownCounts")
                            .path("succeeded")
                            .asInt());
            assertEquals(
                    1,
                    report.path("payload").path("shutdownCounts").path("failed").asInt());
            assertEquals(
                    1,
                    report.path("payload")
                            .path("cleanupCounts")
                            .path("scopesClosed")
                            .asInt());
            assertEquals(
                    1,
                    report.path("payload")
                            .path("cleanupCounts")
                            .path("classloadersClosed")
                            .asInt());
            assertEquals(
                    1,
                    report.path("payload")
                            .path("cleanupCounts")
                            .path("failures")
                            .asInt());
        } finally {
            hostSession.close();
            scheduler.shutdown();
        }

        final String log = Files.readString(logFile);
        assertTrue(log.contains("[dev.example.healthy] Plugin lifecycle: disable started"));
        assertTrue(log.contains("[dev.example.healthy] Plugin lifecycle: disable succeeded"));
        assertTrue(log.contains("[dev.example.healthy] Plugin lifecycle: shutdown started"));
        assertTrue(log.contains("[dev.example.healthy] Plugin lifecycle: shutdown succeeded"));
        assertTrue(log.contains("[dev.example.healthy] Plugin lifecycle: unload succeeded"));
        assertFalse(log.contains("private-disable-detail"));
        assertFalse(log.contains("private-shutdown-detail"));
        assertFalse(log.contains("C:/Users/private/scope"));
    }

    @Test
    void realPluginServicesReportExactCleanupEvidenceOnlyDuringScopeClose() throws Exception {
        final String pluginId = "dev.example.cleanup";
        final CleanupEvidenceCollector evidence = new CleanupEvidenceCollector();
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler(Clock.systemUTC(), 1, 4);
        final HostSession hostSession = new HostSession(Optional::empty);
        final DisposableScope scope = new DisposableScope();
        final Path home = temporary.resolve("cleanup");
        final Path selected = home.resolve("selected.txt");
        Files.createDirectories(home);
        Files.writeString(selected, "selected");
        try (KernelLog log = new KernelLog(home.resolve("logs/turboism.log"))) {
            final LocalPluginRuntime runtime = new LocalPluginRuntime(home, scheduler, hostSession, log);
            final RuntimePluginTaskScheduler tasks =
                    new RuntimePluginTaskScheduler(pluginId, scheduler, scope, evidence);
            final Map<StorageRoot, Path> roots = Map.of(
                    StorageRoot.DATA, home.resolve("data"),
                    StorageRoot.STATE, home.resolve("state"),
                    StorageRoot.CACHE, home.resolve("cache"));
            final Set<String> permissions = Set.of(
                    PermissionIds.TURBOISM_FILE_READ,
                    PermissionIds.TURBOISM_FILE_WRITE,
                    PermissionIds.TURBOISM_CONFIG_PLUGIN_READ,
                    PermissionIds.TURBOISM_CONFIG_PLUGIN_WRITE,
                    PermissionIds.TURBOISM_UI_FILE_CHOOSER_REQUEST);
            final RuntimePluginStorage storage =
                    new RuntimePluginStorage(pluginId, roots, permissions, tasks, scope, evidence);
            final RuntimeTypedPluginConfigRegistry config = new RuntimeTypedPluginConfigRegistry(
                    new NoopLegacyRegistry(),
                    pluginId,
                    home.resolve("typed-config"),
                    permissions,
                    tasks,
                    scope,
                    evidence);
            final RuntimeUserFileAccessService userFiles = new RuntimeUserFileAccessService(
                    pluginId, permissions, UserFileGrantSource.fixedSelection(selected), tasks, scope, evidence);

            final var ordinary = tasks.scheduleWithFixedDelay(new FixedDelayTaskRequest(
                    new TaskId("ordinary-cancel"),
                    PluginTaskKind.LOW_FREQUENCY_REFRESH,
                    PluginTaskPriority.LOW,
                    Duration.ofHours(1),
                    Duration.ofHours(1),
                    token -> {}));
            assertTrue(ordinary.accepted());
            assertTrue(ordinary.handle().cancel());
            ordinary.handle().completion().toCompletableFuture().get(2, TimeUnit.SECONDS);
            tasks.awaitContinuationQuiescence();
            assertEquals(0, evidence.snapshot().taskHandlesCanceled());
            assertEquals(0, evidence.snapshot().taskCompletionsSettled());
            assertEquals(0, evidence.snapshot().pluginContinuationsDrained());

            final var lifecycleTask = tasks.scheduleWithFixedDelay(new FixedDelayTaskRequest(
                    new TaskId("lifecycle-cancel"),
                    PluginTaskKind.LOW_FREQUENCY_REFRESH,
                    PluginTaskPriority.LOW,
                    Duration.ofHours(1),
                    Duration.ofHours(1),
                    token -> {}));
            assertTrue(lifecycleTask.accepted());
            lifecycleTask.handle().completion().thenRun(() -> {});

            Files.createDirectories(roots.get(StorageRoot.DATA));
            Files.writeString(roots.get(StorageRoot.DATA).resolve("source.txt"), "source");
            Files.writeString(roots.get(StorageRoot.DATA).resolve("target.txt"), "target");
            assertFalse(storage.copy(
                            new StoragePath(StorageRoot.DATA, "source.txt"),
                            new StoragePath(StorageRoot.DATA, "target.txt"),
                            false)
                    .toCompletableFuture()
                    .get(2, TimeUnit.SECONDS)
                    .changed());

            config.registerSchema(
                            new ConfigSchema(
                                    "cleanup",
                                    "cleanup.cfg",
                                    1,
                                    List.of(new ConfigKey<>("cleanup", "enabled", true, ConfigCodecs.booleanValue()))),
                            List.of())
                    .toCompletableFuture()
                    .get(2, TimeUnit.SECONDS);

            assertTrue(userFiles
                    .request(new UserFileRequest(
                            "cleanup-file",
                            "Select cleanup file",
                            List.of("txt"),
                            UserFileMode.READ,
                            UserFileLifetime.UNTIL_DISABLE))
                    .toCompletableFuture()
                    .get(2, TimeUnit.SECONDS)
                    .handle()
                    .isPresent());

            final URLClassLoader loader =
                    new URLClassLoader(new URL[0], LocalPluginRuntimeCloseTest.class.getClassLoader());
            addLoaded(
                    runtime,
                    loaded(pluginId, new RecordingPlugin("cleanup", new ArrayList<>(), false), scope, loader),
                    evidence);

            runtime.close();
            final ObjectNode report = previewRuntimeReport(runtime.reportSummaries());
            for (String field : List.of(
                    "taskHandlesCanceled",
                    "taskCompletionsSettled",
                    "pluginContinuationsDrained",
                    "userFileHandlesRevoked",
                    "configSchemasUnregistered",
                    "temporaryFilesDeleted")) {
                assertTrue(
                        report.path("payload").path("cleanupCounts").path(field).asInt() > 0,
                        field + " must come from a completed production cleanup action");
            }
            final CleanupEvidenceCollector.Snapshot afterClose = evidence.snapshot();
            runtime.close();
            assertEquals(afterClose, evidence.snapshot());
        } finally {
            try {
                scope.close();
            } finally {
                hostSession.close();
                scheduler.shutdown();
            }
        }
    }

    @Test
    void escapedPluginCloseAndFailingFallbacksDoNotBlockNextPluginOrSharedLane() throws Exception {
        final List<String> order = Collections.synchronizedList(new ArrayList<>());
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler(Clock.systemUTC(), 1, 4);
        final HostSession hostSession = new HostSession(Optional::empty);
        final Path logFile = temporary.resolve("fallback/logs/turboism.log");
        try (KernelLog log = new KernelLog(logFile)) {
            final LocalPluginRuntime runtime = new LocalPluginRuntime(
                    temporary.resolve("fallback"), scheduler, hostSession, log, (pluginId, phase) -> {
                        order.add(pluginId + "-" + phase);
                        if (pluginId.equals("dev.example.failing")
                                && (phase.equals("close")
                                        || phase.equals("fallback-summary")
                                        || phase.equals("fallback-log"))) {
                            throw new AssertionError("C:/Users/private/outer-close-" + phase);
                        }
                    });
            final SharedAsyncHostReadLane lane = hostReadLane(runtime);
            final TrackingClassLoader healthyLoader = new TrackingClassLoader("healthy", lane, order);
            final TrackingClassLoader failingLoader = new TrackingClassLoader("failing", lane, order);

            addLoaded(
                    runtime,
                    loaded(
                            "dev.example.healthy",
                            new RecordingPlugin("healthy", order, false),
                            scope("healthy", order, false),
                            healthyLoader));
            addLoaded(
                    runtime,
                    loaded(
                            "dev.example.failing",
                            new RecordingPlugin("failing", order, false),
                            scope("failing", order, false),
                            failingLoader));

            runtime.close();

            assertTrue(order.contains("dev.example.failing-close"));
            assertTrue(order.contains("dev.example.failing-fallback-summary"));
            assertTrue(order.contains("dev.example.failing-fallback-log"));
            assertTrue(order.contains("dev.example.healthy-close"));
            assertTrue(order.contains("healthy-disable"));
            assertTrue(order.contains("healthy-shutdown"));
            assertTrue(order.contains("healthy-scope"));
            assertTrue(order.contains("healthy-loader:false"));
            assertTrue(
                    order.indexOf("dev.example.healthy-close") > order.indexOf("dev.example.failing-fallback-log"),
                    "fallback failures must not prevent the next plugin close");
            assertTrue(lane.isClosed(), "shared host-read lane must always close");

            final List<LocalPluginRuntime.LoadedPluginSummary> summaries = runtime.reportSummaries();
            final LocalPluginRuntime.LoadedPluginSummary failing = summaries.stream()
                    .filter(summary -> summary.id().equals("dev.example.failing"))
                    .findFirst()
                    .orElseThrow();
            assertEquals("NOT_STARTED", failing.disableState());
            assertEquals("NOT_STARTED", failing.shutdownState());
            assertEquals("NOT_STARTED", failing.unloadState());
            assertEquals("NOT_STARTED", failing.scopeCleanupState());
            assertEquals("NOT_STARTED", failing.classloaderCleanupState());
            assertEquals(
                    List.of("PLUGIN_CLOSE_STAGE_FAILED"),
                    failing.failures().stream()
                            .map(LocalPluginRuntime.PluginSummaryFailure::code)
                            .toList());
            assertFalse(failing.failures().get(0).message().contains("private"));
            assertEquals(
                    new KernelRuntime.ShutdownReportCounts(2, 1, 1, 1, 1, 0),
                    KernelRuntime.shutdownReportCounts(summaries),
                    "a failed plugin close attempt must not invent cleanup attempts");
        } finally {
            hostSession.close();
            scheduler.shutdown();
        }

        final String log = Files.readString(logFile);
        assertFalse(log.contains("outer-close"));
        assertFalse(log.contains("C:/Users/private"));
    }

    @Test
    void closeDefersTeardownUntilPreFenceSdkCallDrainsThenRunsExactlyOnce() throws Exception {
        final List<String> order = Collections.synchronizedList(new ArrayList<>());
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler(Clock.systemUTC(), 1, 4);
        final HostSession hostSession = new HostSession(Optional::empty);
        final Path logFile = temporary.resolve("logs/turboism.log");
        final PluginLifecyclePolicy policy = new PluginLifecyclePolicy(
                2,
                16,
                Duration.ofSeconds(5),
                Duration.ofSeconds(5),
                Duration.ofSeconds(2),
                Duration.ofSeconds(3),
                Duration.ofMillis(200),
                Duration.ofMillis(40));
        final CountDownLatch sdkEntered = new CountDownLatch(1);
        final CountDownLatch sdkRelease = new CountDownLatch(1);
        try (KernelLog log = new KernelLog(logFile)) {
            final LocalPluginRuntime runtime = new LocalPluginRuntime(
                    temporary, scheduler, hostSession.adapterAccess(), log, (pluginId, phase) -> {}, policy);
            final PluginGenerationGuard guard = new PluginGenerationGuard("dev.example.held");
            final GuardedServiceFixture service = new GuardedServiceFixture() {
                @Override
                public String mutate(final String value) {
                    sdkEntered.countDown();
                    try {
                        sdkRelease.await(30, TimeUnit.SECONDS);
                    } catch (InterruptedException interrupted) {
                        Thread.currentThread().interrupt();
                    }
                    return value;
                }

                @Override
                public GuardedServiceFixture child() {
                    return this;
                }

                @Override
                public void close() {
                    order.add("held-registration-close");
                }
            };
            final GuardedServiceFixture guarded = guard.wrapForTesting(service, GuardedServiceFixture.class);
            // An SDK call admitted before fencing stays in flight across the whole close.
            final Thread sdkCall = new Thread(() -> guarded.mutate("x"));
            sdkCall.start();
            assertTrue(sdkEntered.await(5, TimeUnit.SECONDS));

            addLoaded(
                    runtime,
                    loaded(
                            "dev.example.held",
                            new RecordingPlugin("held", order, false),
                            scope("held", order, false),
                            new URLClassLoader(new URL[0], getClass().getClassLoader())),
                    new CleanupEvidenceCollector(),
                    guard);

            // Close fences the generation, but disable()/shutdown() must not start while the
            // pre-fence SDK call is still executing — teardown bodies can destroy the state it
            // touches.
            runtime.close();
            assertFalse(order.contains("held-disable"), "disable must not run while a pre-fence SDK call is held");
            assertFalse(order.contains("held-shutdown"));
            assertFalse(order.contains("held-scope"), "scope disposal must not run while a pre-fence SDK call is held");

            sdkRelease.countDown();
            sdkCall.join(5_000);
            awaitTrue(() -> order.contains("held-disable") && order.contains("held-shutdown"));
            // Intentionally assert nothing happens: disable and shutdown must not be called again after draining.
            Thread.sleep(200);
            assertEquals(
                    1,
                    order.stream().filter("held-disable"::equals).count(),
                    "disable must run exactly once after the admitted call drains");
            assertEquals(
                    1,
                    order.stream().filter("held-shutdown"::equals).count(),
                    "shutdown must run exactly once after the admitted call drains");
            assertTrue(order.contains("held-scope"));
        } finally {
            sdkRelease.countDown();
            hostSession.close();
            scheduler.shutdown();
        }
    }

    @Test
    void unloadReclaimsPluginExecutorAndNextExecutorIsFresh() throws Exception {
        final PluginWorkExecutorRegistry registry =
                new PluginWorkExecutorRegistry(1, 4, ignored -> {}, Clock.systemUTC());
        final RuntimeScheduler scheduler = new RuntimeScheduler(new DefaultWorkBudgetPolicy(), registry, ignored -> {});
        final HostSession hostSession = new HostSession(Optional::empty);
        try (KernelLog log = new KernelLog(temporary.resolve("exec-reclaim.log"))) {
            final LocalPluginRuntime runtime = new LocalPluginRuntime(temporary, scheduler, hostSession, log);
            addLoaded(
                    runtime,
                    loaded(
                            "dev.example.exec",
                            new RecordingPlugin("exec", new ArrayList<>(), false),
                            scope("exec", new ArrayList<>(), false),
                            new URLClassLoader(new URL[0], getClass().getClassLoader())));
            // An executor exists once the generation has submitted work; closing the
            // generation must reclaim it rather than leaving it for runtime shutdown.
            final dev.turboism.core.runtime.work.PluginWorkExecutor before = registry.get("dev.example.exec");

            runtime.close();

            assertFalse(
                    before.submit(
                                    new dev.turboism.core.runtime.contract.PluginTask(
                                            "plugin.compute.normal", "dev.example.exec", "probe", "none"),
                                    () -> {})
                            .accepted(),
                    "the unloaded generation's executor must be shut down");
            final dev.turboism.core.runtime.work.PluginWorkExecutor after = registry.get("dev.example.exec");
            org.junit.jupiter.api.Assertions.assertNotSame(
                    before, after, "a later executor request must not reuse the reclaimed executor");
        } finally {
            hostSession.close();
            scheduler.shutdown();
        }
    }

    @Test
    void closeCascadesToPluginManagementShutsDownAllSixPoolsAndIsIdempotent() throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler(Clock.systemUTC(), 1, 4);
        final HostSession hostSession = new HostSession(Optional::empty);
        try (KernelLog log = new KernelLog(temporary.resolve("plugin-mgmt-close.log"))) {
            final LocalPluginRuntime runtime = new LocalPluginRuntime(
                    temporary.resolve("plugin-mgmt-home"),
                    scheduler,
                    hostSession,
                    log,
                    (dev.turboism.internal.core.ShellAdmission) null);
            try {
                final RuntimePluginManagementService pluginManagement = runtime.pluginManagement();
                final RuntimePluginAutoUpdater autoUpdater =
                        (RuntimePluginAutoUpdater) fieldValue(pluginManagement, "autoUpdater");
                final PluginMarketService marketService =
                        (PluginMarketService) fieldValue(pluginManagement, "marketService");
                final PluginInstallOrchestrator installOrchestrator =
                        (PluginInstallOrchestrator) fieldValue(pluginManagement, "installOrchestrator");
                final AtomicBoolean active = (AtomicBoolean) fieldValue(pluginManagement, "active");

                final ExecutorService updaterExecutor = (ExecutorService) fieldValue(autoUpdater, "executor");
                final ExecutorService updaterDownloadExecutor =
                        (ExecutorService) fieldValue(autoUpdater, "downloadExecutor");
                final ExecutorService marketExecutor = (ExecutorService) fieldValue(marketService, "marketExecutor");
                final ExecutorService marketReadExecutor = (ExecutorService) fieldValue(marketService, "readExecutor");
                final ExecutorService marketMetricsExecutor =
                        (ExecutorService) fieldValue(marketService, "metricsExecutor");
                final ExecutorService installExecutor =
                        (ExecutorService) fieldValue(installOrchestrator, "installExecutor");

                final Object scheduleSupport = fieldValue(autoUpdater, "scheduleSupport");
                final Object broadcaster = fieldValue(scheduleSupport, "broadcaster");
                final Object periodicScheduler = fieldValue(scheduleSupport, "periodicScheduler");

                autoUpdater.subscribePluginUpdates(ignored -> {});
                autoUpdater.startPluginAutoUpdater();

                assertTrue(active.get(), "pluginManagement should be active before runtime close");
                assertNotNull(fieldValue(periodicScheduler, "activeTimer"), "automaticTimer should be scheduled");
                assertNotNull(fieldValue(broadcaster, "eventBroker"), "eventBroker should be attached");
                assertNotNull(fieldValue(broadcaster, "internalOwner"), "internalOwner should be attached");
                assertFalse(((List<?>) fieldValue(broadcaster, "listenerBindings")).isEmpty());
                assertFalse(updaterExecutor.isShutdown());
                assertFalse(updaterDownloadExecutor.isShutdown());
                assertFalse(marketExecutor.isShutdown());
                assertFalse(marketReadExecutor.isShutdown());
                assertFalse(marketMetricsExecutor.isShutdown());
                assertFalse(installExecutor.isShutdown());

                runtime.close();

                assertFalse(active.get(), "pluginManagement must be inactive after runtime close");
                assertEquals(
                        RuntimePluginAutoUpdater.Status.CLOSED,
                        autoUpdater.pluginUpdateSnapshot().status());
                assertNull(fieldValue(periodicScheduler, "activeTimer"), "automaticTimer must be cancelled on close");
                assertNull(fieldValue(broadcaster, "eventBroker"), "eventBroker reference must be cleared on close");
                assertNull(
                        fieldValue(broadcaster, "internalOwner"), "internalOwner reference must be cleared on close");
                assertTrue(((List<?>) fieldValue(broadcaster, "listenerBindings")).isEmpty());
                assertTrue(updaterExecutor.isShutdown(), "autoUpdater executor must shut down");
                assertTrue(updaterDownloadExecutor.isShutdown(), "autoUpdater downloadExecutor must shut down");
                assertTrue(marketExecutor.isShutdown(), "marketService marketExecutor must shut down");
                assertTrue(marketReadExecutor.isShutdown(), "marketService readExecutor must shut down");
                assertTrue(marketMetricsExecutor.isShutdown(), "marketService metricsExecutor must shut down");
                assertTrue(installExecutor.isShutdown(), "installOrchestrator installExecutor must shut down");

                // Repeated close must remain idempotent.
                runtime.close();
                assertFalse(active.get());
                assertNull(fieldValue(broadcaster, "eventBroker"));
                assertNull(fieldValue(broadcaster, "internalOwner"));
                assertTrue(installExecutor.isShutdown());
            } finally {
                runtime.close();
            }
        } finally {
            hostSession.close();
            scheduler.shutdown();
        }
    }

    @Test
    void priorStepFailureStillClosesPluginManagementAndAllowsRetry() throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler(Clock.systemUTC(), 1, 4);
        final HostSession hostSession = new HostSession(Optional::empty);
        final AtomicInteger frameworkCloseAttempts = new AtomicInteger();
        try (KernelLog log = new KernelLog(temporary.resolve("plugin-mgmt-retry.log"))) {
            final LocalPluginRuntime runtime = new LocalPluginRuntime(
                    temporary.resolve("plugin-mgmt-retry-home"),
                    scheduler,
                    hostSession,
                    log,
                    (dev.turboism.internal.core.ShellAdmission) null);
            try {
                final RuntimeUpdateService updateService =
                        (RuntimeUpdateService) resourcesOf(runtime).updateService();
                final Field frameworkUpdatesField = RuntimeUpdateService.class.getDeclaredField("frameworkUpdates");
                frameworkUpdatesField.setAccessible(true);
                final CoreFrameworkUpdates originalFrameworkUpdates =
                        (CoreFrameworkUpdates) frameworkUpdatesField.get(updateService);
                originalFrameworkUpdates.close();
                frameworkUpdatesField.set(updateService, new CoreFrameworkUpdates() {
                    private final Snapshot state = new Snapshot(Phase.UNAVAILABLE, "", 0, 0, "");

                    @Override
                    public Snapshot snapshot() {
                        return state;
                    }

                    @Override
                    public CompletionStage<Snapshot> download() {
                        return CompletableFuture.completedFuture(state);
                    }

                    @Override
                    public void cancel() {}

                    @Override
                    public CompletionStage<Snapshot> installOnExit() {
                        return CompletableFuture.completedFuture(state);
                    }

                    @Override
                    public Registration subscribe(final Consumer<Snapshot> listener) {
                        return () -> {};
                    }

                    @Override
                    public void close() {
                        if (frameworkCloseAttempts.incrementAndGet() == 1) {
                            throw new IllegalStateException("injected updateService close failure");
                        }
                    }
                });

                final RuntimePluginManagementService pluginManagement = runtime.pluginManagement();
                final RuntimePluginAutoUpdater autoUpdater =
                        (RuntimePluginAutoUpdater) fieldValue(pluginManagement, "autoUpdater");
                final PluginMarketService marketService =
                        (PluginMarketService) fieldValue(pluginManagement, "marketService");
                final PluginInstallOrchestrator installOrchestrator =
                        (PluginInstallOrchestrator) fieldValue(pluginManagement, "installOrchestrator");
                final AtomicBoolean active = (AtomicBoolean) fieldValue(pluginManagement, "active");

                final Object scheduleSupport = fieldValue(autoUpdater, "scheduleSupport");
                final Object broadcaster = fieldValue(scheduleSupport, "broadcaster");

                assertThrows(IllegalStateException.class, runtime::close);

                assertEquals(1, frameworkCloseAttempts.get());
                assertFalse(active.get(), "preceding updateService failure must not skip pluginManagement cleanup");
                assertNull(fieldValue(broadcaster, "eventBroker"));
                assertNull(fieldValue(broadcaster, "internalOwner"));
                assertTrue(((ExecutorService) fieldValue(autoUpdater, "executor")).isShutdown());
                assertTrue(((ExecutorService) fieldValue(autoUpdater, "downloadExecutor")).isShutdown());
                assertTrue(((ExecutorService) fieldValue(marketService, "marketExecutor")).isShutdown());
                assertTrue(((ExecutorService) fieldValue(marketService, "readExecutor")).isShutdown());
                assertTrue(((ExecutorService) fieldValue(marketService, "metricsExecutor")).isShutdown());
                assertTrue(((ExecutorService) fieldValue(installOrchestrator, "installExecutor")).isShutdown());
                assertTrue(hostReadLane(runtime).isClosed());

                // Retrying close completes cleanly and subsequent closes are no-ops.
                runtime.close();
                runtime.close();
                assertFalse(active.get());
            } finally {
                runtime.close();
            }
        } finally {
            hostSession.close();
            scheduler.shutdown();
        }
    }

    private static void awaitTrue(final java.util.function.BooleanSupplier condition) {
        Await.condition("condition did not become true in time", condition, java.time.Duration.ofSeconds(10));
    }

    private ObjectNode previewRuntimeReport(final List<LocalPluginRuntime.LoadedPluginSummary> summaries) {
        return KernelReportSnapshotFactory.create(
                        "runtime-test",
                        Instant.EPOCH,
                        temporary,
                        HostSession.State.CLOSED,
                        null,
                        null,
                        new LocalPluginRuntime.LoadReport(List.of(), List.of(), List.of()),
                        summaries,
                        true)
                .get(KernelReportType.PREVIEW_RUNTIME);
    }

    private static DisposableScope scope(final String id, final List<String> order, final boolean fail) {
        final DisposableScope scope = new DisposableScope();
        scope.register(() -> {
            order.add(id + "-scope");
            if (fail) {
                throw new AssertionError("C:/Users/private/scope");
            }
        });
        return scope;
    }

    private static LoadedFixture loaded(
            final String id, final TurboismPlugin plugin, final DisposableScope scope, final URLClassLoader loader) {
        final PluginDescriptor descriptor = new CorePluginDescriptor(
                id,
                id,
                "1.0.0",
                "test",
                List.of(plugin.getClass().getName()),
                "0.1.0",
                List.of(),
                "MIT",
                Optional.of("https://turboism.dev"),
                List.of(),
                new CorePluginDescriptor.CoreI18n("META-INF/turboism/i18n/messages", List.of()),
                List.of(),
                List.of(),
                List.of(),
                new CorePluginDescriptor.CoreEnvironment(false, "none"),
                Optional.empty(),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                false);
        final PluginRuntime pluginRuntime = new PluginRuntime(id, descriptor);
        pluginRuntime.setEntrypoints(List.of(plugin));
        pluginRuntime.transitionTo(PluginLifecycleState.ENABLED);
        final RuntimePluginLocalization localization = RuntimePluginLocalization.create(
                id, loader, descriptor.i18n(), null, Locale.US, Locale.US, ignored -> {});
        return new LoadedFixture(Path.of("plugins/" + id + ".jar"), pluginRuntime, plugin, scope, loader, localization);
    }

    private static void addLoaded(final LocalPluginRuntime runtime, final LoadedFixture fixture) throws Exception {
        addLoaded(runtime, fixture, new CleanupEvidenceCollector());
    }

    private static void addLoaded(
            final LocalPluginRuntime runtime,
            final LoadedFixture fixture,
            final CleanupEvidenceCollector cleanupEvidence)
            throws Exception {
        addLoaded(
                runtime,
                fixture,
                cleanupEvidence,
                new PluginGenerationGuard(fixture.runtime().id()));
    }

    @SuppressWarnings("unchecked")
    private static void addLoaded(
            final LocalPluginRuntime runtime,
            final LoadedFixture fixture,
            final CleanupEvidenceCollector cleanupEvidence,
            final PluginGenerationGuard guard)
            throws Exception {
        final Class<?> type = Class.forName("dev.turboism.kernel.LocalPluginRuntime$LoadedPlugin");
        final Constructor<?> constructor = type.getDeclaredConstructor(
                Path.class,
                PluginRuntime.class,
                List.class,
                DisposableScope.class,
                URLClassLoader.class,
                RuntimePluginLocalization.class,
                CleanupEvidenceCollector.class,
                dev.turboism.core.event.RuntimeEventBroker.Owner.class,
                dev.turboism.kernel.context.CorePluginContext.class,
                PluginGenerationGuard.class);
        constructor.setAccessible(true);
        final Object value = constructor.newInstance(
                fixture.jar(),
                fixture.runtime(),
                List.of(fixture.plugin()),
                fixture.scope(),
                fixture.loader(),
                fixture.localization(),
                cleanupEvidence,
                activeEventOwner(runtime, fixture.runtime().id()),
                null,
                guard);
        final Field field = LocalPluginRuntime.class.getDeclaredField("loaded");
        field.setAccessible(true);
        ((List<Object>) field.get(runtime)).add(value);
    }

    private static KernelPluginRuntimeResources resourcesOf(final LocalPluginRuntime runtime) throws Exception {
        final Field resourcesField = LocalPluginRuntime.class.getDeclaredField("resources");
        resourcesField.setAccessible(true);
        return (KernelPluginRuntimeResources) resourcesField.get(runtime);
    }

    private static KernelPluginServicesFactory servicesFactory(final LocalPluginRuntime runtime) throws Exception {
        final KernelPluginContextFactory contextFactory = resourcesOf(runtime).contextFactory();
        final Field servicesFactoryField = KernelPluginContextFactory.class.getDeclaredField("servicesFactory");
        servicesFactoryField.setAccessible(true);
        return (KernelPluginServicesFactory) servicesFactoryField.get(contextFactory);
    }

    private static dev.turboism.core.event.RuntimeEventBroker.Owner activeEventOwner(
            final LocalPluginRuntime runtime, final String pluginId) throws Exception {
        final dev.turboism.core.event.RuntimeEventBroker.Owner owner =
                servicesFactory(runtime).admitEventOwner(pluginId);
        owner.activate();
        return owner;
    }

    private static SharedAsyncHostReadLane hostReadLane(final LocalPluginRuntime runtime) throws Exception {
        return resourcesOf(runtime).hostReadLane();
    }

    private static Object fieldValue(final Object target, final String fieldName) throws Exception {
        final Field field = target.getClass().getDeclaredField(fieldName);
        field.setAccessible(true);
        return field.get(target);
    }

    private static final class RecordingPlugin implements TurboismPlugin {
        private final String id;
        private final List<String> order;
        private final boolean fail;

        private RecordingPlugin(final String id, final List<String> order, final boolean fail) {
            this.id = id;
            this.order = order;
            this.fail = fail;
        }

        @Override
        public void disable() {
            order.add(id + "-disable");
            if (fail) {
                throw new AssertionError("private-disable-detail");
            }
        }

        @Override
        public void shutdown() {
            order.add(id + "-shutdown");
            if (fail) {
                throw new AssertionError("private-shutdown-detail");
            }
        }
    }

    private static final class TrackingClassLoader extends URLClassLoader {
        private final String id;
        private final SharedAsyncHostReadLane lane;
        private final List<String> order;

        private TrackingClassLoader(final String id, final SharedAsyncHostReadLane lane, final List<String> order) {
            super(new URL[0], LocalPluginRuntimeCloseTest.class.getClassLoader());
            this.id = id;
            this.lane = lane;
            this.order = order;
        }

        @Override
        public void close() throws java.io.IOException {
            order.add(id + "-loader:" + lane.isClosed());
            super.close();
        }
    }

    private static final class NoopLegacyRegistry implements PluginConfigRegistry {
        @Override
        public Registration readScope(String relativePath) {
            return () -> {};
        }

        @Override
        public Registration writeScope(String relativePath) {
            return () -> {};
        }

        @Override
        public Optional<String> readString(String relativePath, String key) {
            return Optional.empty();
        }

        @Override
        public void writeString(String relativePath, String key, String value) throws PluginConfigException {}
    }

    private record LoadedFixture(
            Path jar,
            PluginRuntime runtime,
            TurboismPlugin plugin,
            DisposableScope scope,
            URLClassLoader loader,
            RuntimePluginLocalization localization) {}
}
