package dev.turboism.kernel.context;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.RuntimeHostAdapters;
import dev.turboism.adapter.cubism.HostSnapshotSource;
import dev.turboism.adapter.cubism.archive.NativeDocumentArchiveBridge;
import dev.turboism.adapter.cubism.archive.RuntimeDocumentArchiveService;
import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.runtime.RuntimeScheduler;
import dev.turboism.sdk.config.PluginConfigRegistry;
import dev.turboism.sdk.cubism.archive.DocumentArchiveExtensionService;
import dev.turboism.sdk.cubism.archive.DocumentArchiveSettings;
import dev.turboism.sdk.cubism.filechooser.FileChooserHistoryService;
import dev.turboism.sdk.cubism.mesh.MeshEditContributionSurface;
import dev.turboism.sdk.cubism.mesh.MeshEditService;
import dev.turboism.sdk.cubism.mesh.MeshMirrorControl;
import dev.turboism.sdk.cubism.warp.WarpAltMirrorParticipation;
import dev.turboism.sdk.diagnostics.DiagnosticReport;
import dev.turboism.sdk.mcp.McpConnectionService;
import dev.turboism.sdk.mcp.McpHttpConnection;
import dev.turboism.sdk.performance.PerformanceProbeService;
import dev.turboism.sdk.performance.PerformanceSnapshot;
import dev.turboism.sdk.plugin.DisposableScope;
import dev.turboism.sdk.plugin.PluginDescriptor;
import dev.turboism.sdk.plugin.PluginLogger;
import dev.turboism.sdk.plugin.PluginPaths;
import dev.turboism.sdk.plugin.PluginService;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.script.ScriptDescriptor;
import dev.turboism.sdk.script.ScriptId;
import dev.turboism.sdk.script.ScriptRunHandle;
import dev.turboism.sdk.script.ScriptRunRequest;
import dev.turboism.sdk.script.ScriptService;
import dev.turboism.sdk.ui.UiHostCapabilityService;
import dev.turboism.sdk.ui.UiScheduler;
import dev.turboism.sdk.ui.context.ContextMenuRegistry;
import dev.turboism.sdk.ui.dialog.HostDialogAutomationService;
import dev.turboism.sdk.ui.filter.PaletteFilterRegistry;
import dev.turboism.sdk.ui.resource.UiIconAvailability;
import dev.turboism.sdk.ui.resource.UiResourceService;
import dev.turboism.sdk.ui.toolbar.MainToolbarRegistry;
import dev.turboism.sdk.ui.toolbar.PaletteToolbarRegistry;
import dev.turboism.sdk.ui.viewcontext.ViewContextMenuRegistry;
import dev.turboism.test.Stubs;
import dev.turboism.test.plugin.FakePluginPaths;
import dev.turboism.test.ui.FakeDirectUiScheduler;
import dev.turboism.testkit.RuntimeTestKit;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.parallel.ResourceLock;

/**
 * Covers {@link CorePluginContext#services()}'s {@code installed()}: the reported set must reflect what the
 * context installed — null-installed and {@code unavailable()}-sentinel slots are absent even
 * behind the version-gating proxy, and late installs become visible on the next call.
 */
@ResourceLock("chart-data-registry")
class CorePluginContextAvailableServicesTest {

    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-09-12T00:00:00Z"), ZoneOffset.UTC);

    @Test
    void safeModeReportsSentinelsAndNullsAbsentAndInstalledServicesPresent() {
        final CorePluginContext context = new CorePluginContext(
                dependencies(TEMP), PluginContextEnvironment.safeMode().build());
        final Set<PluginService> available = context.services().installed();

        final Set<PluginService> expectedAbsent = Set.of(
                PluginService.LOCALIZATION,
                PluginService.TASKS,
                PluginService.HOST_READS,
                PluginService.STORAGE,
                PluginService.SCRIPTS,
                PluginService.USER_FILES,
                PluginService.FILE_CHOOSER_HISTORY,
                PluginService.PHYSICS_EDITOR,
                PluginService.MESH_TOOLS,
                PluginService.MODELING_TOOLS,
                PluginService.TEMPORARY_DEFORM_TOOLS,
                PluginService.AUTOMESH_ALGORITHMS,
                PluginService.SCENE_TABLE,
                PluginService.CUBISM_LOG,
                PluginService.APPEARANCE,
                PluginService.RECENT_FILES,
                PluginService.SCREENSHOTS,
                PluginService.RECENT_PREVIEWS,
                PluginService.WORKSPACE,
                PluginService.WORKSPACE_LAYOUT,
                PluginService.RUNTIME_SETTINGS,
                PluginService.MCP_CONNECTIONS,
                PluginService.UI_RESOURCES,
                PluginService.EXPORT_SETTINGS,
                PluginService.ACTION_CATALOG,
                PluginService.PROJECT_WORK_TIME,
                PluginService.HOST_VIEW_PANEL,
                PluginService.PREVIEW_FRAMES,
                PluginService.RECENT_PREVIEW_CACHE,
                PluginService.PARTS_TREE_CUSTOM_OBJECTS,
                PluginService.DEFORMER_TREE_CUSTOM_OBJECTS,
                PluginService.OBJECT_MIRROR_RELATIONS,
                PluginService.HOST_TABLE_SURFACES,
                PluginService.HOST_PANEL_SURFACES,
                PluginService.PLUGIN_CATALOG,
                PluginService.PLUGIN_DEV_RELOAD);
        final Set<PluginService> expectedPresent = Set.of(
                PluginService.SELECTION_QUERY,
                PluginService.MODEL_HIERARCHY_QUERY,
                PluginService.CUBISM_READ,
                PluginService.MODEL_OBJECTS,
                PluginService.MODEL_SELECTION,
                PluginService.CUBISM_CLIP_MASKS,
                PluginService.MESH_EDIT,
                PluginService.MESH_MIRROR_CONTROL,
                PluginService.MESH_EDIT_CONTRIBUTION,
                PluginService.WARP_ALT_MIRROR_PARTICIPATION,
                PluginService.ART_MESH_MIRROR,
                PluginService.VIEW_CONTEXT_MENU,
                PluginService.MODELING_GUIDES,
                PluginService.DOCUMENT_ARCHIVE_EXTENSIONS,
                PluginService.EDITOR_COMMANDS,
                PluginService.BACKUP,
                PluginService.MAIN_TOOLBAR,
                PluginService.PALETTE_TOOLBAR,
                PluginService.PALETTE_FILTER,
                PluginService.UI_HOST,
                PluginService.HOST_DIALOGS,
                PluginService.CONTEXT_MENU,
                PluginService.CONFIG,
                PluginService.PERFORMANCE_STATS);

        for (PluginService service : PluginService.values()) {
            assertEquals(
                    expectedPresent.contains(service),
                    available.contains(service),
                    "unexpected availability for " + service + " (expectedAbsent=" + expectedAbsent.contains(service)
                            + ")");
        }
        for (PluginService service : expectedAbsent) {
            assertFalse(available.contains(service), service + " should be absent in safe mode");
        }
        // Every enum member is classified by exactly one of the two sets.
        assertEquals(PluginService.values().length, expectedAbsent.size() + expectedPresent.size());
    }

    @Test
    void lateServiceInstallsBecomeVisibleWithoutContextReconstruction() {
        final CorePluginContext context = new CorePluginContext(
                dependencies(TEMP), PluginContextEnvironment.safeMode().build());
        assertFalse(context.services().installed().contains(PluginService.SCRIPTS));
        assertFalse(context.services().installed().contains(PluginService.MCP_CONNECTIONS));

        context.installScriptService(new ScriptService() {
            @Override
            public List<ScriptDescriptor> list() {
                return List.of();
            }

            @Override
            public Optional<ScriptDescriptor> find(final ScriptId id) {
                return Optional.empty();
            }

            @Override
            public ScriptRunHandle run(final ScriptRunRequest request) {
                throw new UnsupportedOperationException("test fake");
            }
        });
        context.installMcpConnectionService(new McpConnectionService() {
            @Override
            public Optional<McpHttpConnection> current() {
                return Optional.empty();
            }

            @Override
            public Registration publish(final McpHttpConnection connection) {
                return () -> {};
            }
        });

        assertTrue(context.services().installed().contains(PluginService.SCRIPTS));
        assertTrue(context.services().installed().contains(PluginService.MCP_CONNECTIONS));
    }

    @Test
    void mcpConnectionsServiceIsBoundaryWrappedAndUnavailableAfterScopeClose() throws Exception {
        final CorePluginContext.Dependencies deps = dependencies(TEMP);
        final CorePluginContext context =
                new CorePluginContext(deps, PluginContextEnvironment.safeMode().build());
        try {
            context.installMcpConnectionService(new McpConnectionService() {
                @Override
                public Optional<McpHttpConnection> current() {
                    return Optional.empty();
                }

                @Override
                public Registration publish(final McpHttpConnection connection) {
                    return () -> {};
                }
            });
            assertTrue(context.services().installed().contains(PluginService.MCP_CONNECTIONS));
            final McpConnectionService resolved =
                    context.services().find(McpConnectionService.class).orElseThrow();
            assertTrue(
                    java.lang.reflect.Proxy.isProxyClass(resolved.getClass()),
                    "MCP_CONNECTIONS must be wrapped behind SdkBoundaryProxy");

            deps.disposableScope().close();

            assertFalse(context.services().installed().contains(PluginService.MCP_CONNECTIONS));
            assertTrue(context.services().find(McpConnectionService.class).isEmpty());
        } finally {
            deps.disposableScope().close();
            deps.runtimeScheduler().shutdown();
        }
    }

    @Test
    void serviceDirectoryMirrorsAccessorsAndInstalledSet() {
        final CorePluginContext context = new CorePluginContext(
                dependencies(TEMP), PluginContextEnvironment.safeMode().build());

        assertEquals(context.services().installed(), context.services().installed());
        // Absent services resolve to empty rather than the unavailable sentinel.
        context.services()
                .installed()
                .forEach(service -> org.junit.jupiter.api.Assertions.assertTrue(
                        context.services().find(service.type()).isPresent(),
                        service + " is installed but the directory returned empty"));
        org.junit.jupiter.api.Assertions.assertTrue(context.services()
                .find(dev.turboism.sdk.storage.PluginStorage.class)
                .isEmpty());
    }

    @Test
    void wrappedUnavailableSentinelIsReportedAbsent() {
        final CorePluginContext context = new CorePluginContext(
                dependencies(TEMP),
                PluginContextEnvironment.safeMode()
                        .fileChooserHistory(FileChooserHistoryService.unavailable())
                        .build());
        assertFalse(context.services().installed().contains(PluginService.FILE_CHOOSER_HISTORY));
    }

    @Test
    void installedUiResourceServiceIsReportedPresent() {
        final UiResourceService installed = reference -> UiIconAvailability.AVAILABLE;
        final CorePluginContext context = new CorePluginContext(
                dependencies(TEMP),
                PluginContextEnvironment.builder(
                                RuntimeHostAdapters.withUiResources(RuntimeHostAdapters.safeMode(), installed))
                        .build());
        assertTrue(context.services().installed().contains(PluginService.UI_RESOURCES));
    }

    @Test
    void sentinelRegistriesInstalledViaDependenciesAreReportedAbsent() {
        final CorePluginContext.Dependencies base = dependencies(TEMP);
        final CorePluginContext context = new CorePluginContext(
                new CorePluginContext.Dependencies(
                        base.descriptor(),
                        base.logger(),
                        base.paths(),
                        base.permissions(),
                        base.eventBus(),
                        base.actions(),
                        base.menus(),
                        MainToolbarRegistry.unavailable(),
                        PaletteToolbarRegistry.unavailable(),
                        PaletteFilterRegistry.unavailable(),
                        ContextMenuRegistry.unavailable(),
                        PluginConfigRegistry.unavailable(),
                        base.uiScheduler(),
                        base.runtimeScheduler(),
                        base.diagnostics(),
                        base.disposableScope(),
                        base.hostSnapshotSource(),
                        base.m12ReadSnapshotSource(),
                        base.uiHostStateSource(),
                        base.cubismAuditSink(),
                        base.clock(),
                        base.eventBroker()),
                PluginContextEnvironment.safeMode().build());
        final Set<PluginService> available = context.services().installed();
        assertFalse(available.contains(PluginService.MAIN_TOOLBAR));
        assertFalse(available.contains(PluginService.PALETTE_TOOLBAR));
        assertFalse(available.contains(PluginService.PALETTE_FILTER));
        assertFalse(available.contains(PluginService.CONTEXT_MENU));
        assertFalse(available.contains(PluginService.CONFIG));
    }

    /**
     * Pins why these members are reported without an {@code installed(...)} probe: every
     * slot below resolves to a runtime object the context constructs unconditionally
     * (the {@code Authorized*} delegates, {@code uiHost}, {@code hostDialogs}) or lazily
     * materializes on demand ({@code performanceStats}), so none of them can be an
     * {@code unavailable()} sentinel.
     */
    @Test
    void unconditionalMembersAreBackedByRealImplementations() {
        final CorePluginContext context = new CorePluginContext(
                dependencies(TEMP), PluginContextEnvironment.safeMode().build());
        assertTrue(context.services()
                .find(MeshMirrorControl.class)
                .orElse(MeshMirrorControl.unavailable())
                .isAvailable());
        assertTrue(context.services()
                .find(MeshEditService.class)
                .orElse(MeshEditService.unavailable())
                .isAvailable());
        assertTrue(context.services()
                .find(MeshEditContributionSurface.class)
                .orElse(MeshEditContributionSurface.unavailable())
                .isAvailable());
        assertTrue(context.services()
                .find(WarpAltMirrorParticipation.class)
                .orElse(WarpAltMirrorParticipation.unavailable())
                .isAvailable());
        assertTrue(context.services()
                .find(ViewContextMenuRegistry.class)
                .orElse(ViewContextMenuRegistry.unavailable())
                .isAvailable());
        assertTrue(context.services()
                .find(UiHostCapabilityService.class)
                .orElse(UiHostCapabilityService.unavailable())
                .isAvailable());
        assertTrue(context.services()
                .find(HostDialogAutomationService.class)
                .orElse(HostDialogAutomationService.unavailable())
                .isAvailable());
        assertTrue(context.services()
                .find(PerformanceProbeService.class)
                .orElse(PerformanceProbeService.unavailable())
                .isAvailable());
    }

    @Test
    void performanceSubscriptionsBelongToTheActualContextScope() throws Exception {
        final CorePluginContext.Dependencies dependencies = performanceDependencies(TEMP);
        final ManualPerformanceProbe shared = new ManualPerformanceProbe();
        dependencies
                .eventBroker()
                .observationBaseline(PerformanceProbeService.class)
                .set(shared);
        final CorePluginContext context = new CorePluginContext(
                dependencies, PluginContextEnvironment.safeMode().build());
        final PerformanceProbeService retained =
                context.services().find(PerformanceProbeService.class).orElse(PerformanceProbeService.unavailable());
        try {
            retained.sample(Duration.ofSeconds(1), ignored -> {});
            assertEquals(1, shared.consumers.size());
            dependencies.disposableScope().close();
            assertEquals(0, shared.consumers.size(), "scope disposal must detach shared registrations");
            assertThrows(IllegalStateException.class, retained::snapshot);
            assertThrows(IllegalStateException.class, () -> retained.sample(Duration.ofSeconds(1), ignored -> {}));
            assertEquals(0, shared.closes.get(), "a plugin never owns the shared sampler");
        } finally {
            dependencies.disposableScope().close();
            dependencies.runtimeScheduler().shutdown();
        }
    }

    @Test
    void disposingOnePerformanceScopePreservesAnotherPluginSubscription() throws Exception {
        final CorePluginContext.Dependencies first = performanceDependencies(TEMP);
        final CorePluginContext.Dependencies second = performanceDependencies(TEMP);
        final ManualPerformanceProbe shared = new ManualPerformanceProbe();
        first.eventBroker().observationBaseline(PerformanceProbeService.class).set(shared);
        second.eventBroker().observationBaseline(PerformanceProbeService.class).set(shared);
        final AtomicInteger firstCalls = new AtomicInteger();
        final AtomicInteger secondCalls = new AtomicInteger();
        try {
            new CorePluginContext(first, PluginContextEnvironment.safeMode().build())
                    .services()
                    .require(PerformanceProbeService.class)
                    .sample(Duration.ofSeconds(1), ignored -> firstCalls.incrementAndGet());
            new CorePluginContext(second, PluginContextEnvironment.safeMode().build())
                    .services()
                    .require(PerformanceProbeService.class)
                    .sample(Duration.ofSeconds(1), ignored -> secondCalls.incrementAndGet());
            first.disposableScope().close();
            shared.emit();
            assertEquals(0, firstCalls.get());
            assertEquals(1, secondCalls.get());
            assertEquals(1, shared.consumers.size());
            assertEquals(0, shared.closes.get());
        } finally {
            first.disposableScope().close();
            second.disposableScope().close();
            first.runtimeScheduler().shutdown();
            second.runtimeScheduler().shutdown();
        }
    }

    @Test
    void lateDelegateRegistrationIsClosedWhenScopeDisposesDuringAdmission() throws Exception {
        final CorePluginContext.Dependencies dependencies = performanceDependencies(TEMP);
        final ManualPerformanceProbe shared = new ManualPerformanceProbe();
        dependencies
                .eventBroker()
                .observationBaseline(PerformanceProbeService.class)
                .set(shared);
        final PerformanceProbeService service = new CorePluginContext(
                        dependencies, PluginContextEnvironment.safeMode().build())
                .services()
                .require(PerformanceProbeService.class);
        shared.onAdmission = () -> {
            try {
                dependencies.disposableScope().close();
            } catch (Exception failure) {
                throw new IllegalStateException(failure);
            }
        };
        try {
            assertThrows(IllegalStateException.class, () -> service.sample(Duration.ofSeconds(1), ignored -> {}));
            assertEquals(0, shared.consumers.size(), "late returned delegate handles cannot be orphaned");
        } finally {
            dependencies.disposableScope().close();
            dependencies.runtimeScheduler().shutdown();
        }
    }

    @Test
    void fallbackSamplerAndLazyAccessFailClosedWithThePluginScope() throws Exception {
        final CorePluginContext.Dependencies dependencies = performanceDependencies(TEMP);
        final CorePluginContext context = new CorePluginContext(
                dependencies, PluginContextEnvironment.safeMode().build());
        try {
            final PerformanceProbeService fallback = context.services()
                    .find(PerformanceProbeService.class)
                    .orElse(PerformanceProbeService.unavailable());
            fallback.sample(Duration.ofHours(1), ignored -> {});
            dependencies.disposableScope().close();
            assertThrows(IllegalStateException.class, fallback::snapshot);
            assertThrows(
                    IllegalStateException.class,
                    () -> context.services()
                            .find(PerformanceProbeService.class)
                            .orElse(PerformanceProbeService.unavailable())
                            .sample(Duration.ofHours(1), ignored -> {}));
        } finally {
            dependencies.disposableScope().close();
            dependencies.runtimeScheduler().shutdown();
        }
    }

    private static CorePluginContext.Dependencies performanceDependencies(final Path dataDir) {
        return dependencies(dataDir, List.of(new PluginDescriptor.PermissionRef() {
            @Override
            public String id() {
                return "turboism.performance.stats.read";
            }

            @Override
            public String scope() {
                return "application";
            }

            @Override
            public Optional<String> reason() {
                return Optional.of("scope regression");
            }
        }));
    }

    private static final class ManualPerformanceProbe implements PerformanceProbeService, AutoCloseable {
        private final List<Consumer<PerformanceSnapshot>> consumers = new CopyOnWriteArrayList<>();
        private final AtomicInteger closes = new AtomicInteger();
        private Runnable onAdmission = () -> {};

        @Override
        public PerformanceSnapshot snapshot() {
            return new PerformanceSnapshot(0, 0, 0, 0, 0, 0, 0, 0, 0, 0);
        }

        @Override
        public Registration sample(final Duration interval, final Consumer<PerformanceSnapshot> consumer) {
            onAdmission.run();
            consumers.add(consumer);
            return () -> consumers.remove(consumer);
        }

        private void emit() {
            consumers.forEach(consumer -> consumer.accept(snapshot()));
        }

        @Override
        public void close() {
            closes.incrementAndGet();
            consumers.clear();
        }
    }

    private static CorePluginContext.Dependencies dependencies(final Path dataDir) {
        return dependencies(dataDir, List.of());
    }

    private static CorePluginContext.Dependencies dependencies(
            final Path dataDir, final List<PluginDescriptor.PermissionRef> permissions) {
        return CorePluginContext.Dependencies.builder(
                        descriptor(permissions),
                        logger(),
                        paths(dataDir),
                        uiScheduler(),
                        RuntimeTestKit.scheduler(CLOCK, 1, 4),
                        diagnostics(),
                        new DisposableScope())
                .hostSnapshotSource(noopHostSnapshotSource())
                .cubismAuditSink(ignored -> {})
                .clock(CLOCK)
                .build();
    }

    private static PluginDescriptor descriptor(final List<PluginDescriptor.PermissionRef> requestedPermissions) {
        return Stubs.descriptorBuilder("dev.turboism.test.AvailableServicesTest")
                .name("Available Services Test")
                .version("0.1.0")
                .entrypoints("dev.turboism.test.AvailableServicesPlugin")
                .license("Project License")
                .website("https://turboism.dev")
                .permissions(requestedPermissions)
                .i18n("META-INF/turboism/i18n/messages")
                .build();
    }

    private static PluginLogger logger() {
        return Stubs.noopLogger();
    }

    private static PluginPaths paths(final Path dataDir) {
        return FakePluginPaths.of(dataDir);
    }

    private static UiScheduler uiScheduler() {
        return FakeDirectUiScheduler.immediateOnly();
    }

    private static DiagnosticReport diagnostics() {
        return Stubs.diagnostics(CLOCK.instant());
    }

    private static HostSnapshotSource noopHostSnapshotSource() {
        return RuntimeTestKit.emptyHostSnapshotSource();
    }

    @Test
    void documentArchiveSettingsSubscriptionBindsPluginOwnerAndCleansUpWithDisposableScope() throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler(CLOCK, 1, 4);
        final List<RuntimeEventBroker.SubscriberFailure> failures = new CopyOnWriteArrayList<>();
        final CountDownLatch failureRecorded = new CountDownLatch(1);
        final RuntimeEventBroker broker = new RuntimeEventBroker(
                scheduler,
                64,
                ignored -> {},
                failure -> {
                    failures.add(failure);
                    failureRecorded.countDown();
                },
                Duration.ofSeconds(5));
        final RuntimeDocumentArchiveService archiveService = NativeDocumentArchiveBridge.service();
        final RuntimeEventBroker previousBroker = archiveService.attachedEventBroker();
        final DocumentArchiveSettings previousSettings = archiveService.settings();
        final DisposableScope scope = new DisposableScope();
        try {
            archiveService.attachEventBroker(broker);
            final CorePluginContext.Dependencies deps = CorePluginContext.Dependencies.builder(
                            descriptor(List.of()),
                            logger(),
                            paths(TEMP),
                            uiScheduler(),
                            scheduler,
                            diagnostics(),
                            scope)
                    .eventBroker(broker)
                    .hostSnapshotSource(noopHostSnapshotSource())
                    .cubismAuditSink(ignored -> {})
                    .clock(CLOCK)
                    .build();
            final CorePluginContext context = new CorePluginContext(
                    deps, PluginContextEnvironment.safeMode().build());
            final DocumentArchiveExtensionService service = context.services()
                    .find(DocumentArchiveExtensionService.class)
                    .orElseThrow();

            final Thread callerThread = Thread.currentThread();
            final AtomicReference<Thread> callbackThread = new AtomicReference<>();
            final AtomicInteger healthyCalls = new AtomicInteger();
            final CountDownLatch firstDelivery = new CountDownLatch(1);
            service.onSettingsChanged(settings -> {
                throw new IllegalStateException("plugin archive listener boom");
            });
            service.onSettingsChanged(settings -> {
                callbackThread.set(Thread.currentThread());
                healthyCalls.incrementAndGet();
                firstDelivery.countDown();
            });

            final DocumentArchiveSettings toggled = new DocumentArchiveSettings(
                    !previousSettings.writeConfigToProjectFile(), previousSettings.useStandaloneFormat());
            archiveService.applySettings(toggled);

            assertTrue(firstDelivery.await(3, TimeUnit.SECONDS), "plugin archive settings callback must be delivered");
            assertTrue(failureRecorded.await(3, TimeUnit.SECONDS), "failing plugin callback must be recorded");
            assertFalse(
                    callerThread == callbackThread.get(),
                    "plugin archive settings callback must run asynchronously off the caller thread");
            assertEquals(1, healthyCalls.get());
            assertTrue(
                    failures.stream()
                            .anyMatch(f -> "dev.turboism.test.AvailableServicesTest"
                                            .equals(f.owner().pluginId())
                                    && "cubism.archive.extension.settings.observe".equals(f.operationId())
                                    && "java.lang.IllegalStateException".equals(f.exceptionType())),
                    "failure must be attributed to plugin owner under cubism.archive.extension.settings.observe: "
                            + failures);

            scope.close();
            archiveService.applySettings(previousSettings);
            broker.awaitPendingDeliveries(Duration.ofSeconds(2));
            assertEquals(1, healthyCalls.get(), "closing DisposableScope must unsubscribe plugin listener");
        } finally {
            scope.close();
            archiveService.applySettings(previousSettings);
            archiveService.attachEventBroker(previousBroker);
            scheduler.shutdown();
        }
    }

    @TempDir
    static Path TEMP;
}
