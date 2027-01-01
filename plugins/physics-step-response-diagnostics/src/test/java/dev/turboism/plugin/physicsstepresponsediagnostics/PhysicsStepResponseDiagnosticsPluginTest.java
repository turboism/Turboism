package dev.turboism.plugin.physicsstepresponsediagnostics;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.sdk.cubism.physics.PhysicsSimulatorService;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.plugin.PluginLogger;
import dev.turboism.sdk.plugin.PluginServices;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.ui.surface.HostPanelItem;
import dev.turboism.sdk.ui.surface.HostPanelSection;
import dev.turboism.sdk.ui.surface.HostPanelSurface;
import dev.turboism.sdk.ui.surface.HostPanelSurfaceEvent;
import dev.turboism.sdk.ui.surface.HostPanelSurfaceService;
import dev.turboism.sdk.ui.surface.PhysicsSimulatorParameterState;
import dev.turboism.sdk.ui.surface.SlotPosition;
import dev.turboism.test.plugin.NoopPluginLogger;
import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import java.util.prefs.Preferences;
import org.junit.jupiter.api.Test;

final class PhysicsStepResponseDiagnosticsPluginTest {

    private static final String TEST_PREFS_PREFIX = "turboism/test/physics-step-response-diagnostics/";

    @Test
    void runsStepHoldOnGroupOrRevisionChangeCancelsInFlightAndIgnoresStaleResults() throws Exception {
        final RecordingPersistence persistence = new RecordingPersistence(false);
        final List<Consumer<HostPanelSurfaceEvent>> surfaceListeners = new ArrayList<>();
        final HostPanelSurfaceService surfaceService = (surfaceId, listener) -> {
            assertEquals(HostPanelSurfaceService.PHYSICS_SIMULATOR_PARAMETERS_SURFACE_ID, surfaceId);
            surfaceListeners.add(listener);
            return () -> surfaceListeners.remove(listener);
        };

        final List<PhysicsSimulatorService.TransientSimulationRequest> requests = new ArrayList<>();
        final List<CompletableFuture<PhysicsSimulatorService.TransientSimulationResult>> futures = new ArrayList<>();
        final PhysicsSimulatorService simulatorService = fakeSimulatorService(requests, futures);

        final PhysicsStepResponseDiagnosticsPlugin plugin = new PhysicsStepResponseDiagnosticsPlugin(persistence);
        plugin.init(contextWith(surfaceService, simulatorService));
        plugin.enable();

        assertEquals(1, persistence.loadCount.get(), "collapse state must be loaded once on enable");

        final FakePanelSurface surface = new FakePanelSurface(new PhysicsSimulatorParameterState(
                "Hair", List.of("ParamAngleX"), List.of("ParamHairFront"), "PhysicsSetting1", "rev-1"));
        surfaceListeners.forEach(l -> l.accept(new HostPanelSurfaceEvent(HostPanelSurfaceEvent.Kind.OPENED, surface)));

        assertEquals(SlotPosition.TOP, surface.attachedPosition);
        assertEquals(1, requests.size(), "initial open with expanded section triggers one step_hold simulation");
        assertEquals(
                List.of(PhysicsSimulatorService.TransientSimulationRequest.SCENARIO_STEP_HOLD),
                requests.get(0).scenarios());
        assertEquals(List.of("PhysicsSetting1"), requests.get(0).groupIds());
        assertFalse(requests.get(0).applyToLiveOutputs(), "simulation must be read-only");

        // Same group + same revision should not trigger another simulation.
        surface.pushState(new PhysicsSimulatorParameterState(
                "Hair", List.of("ParamAngleX"), List.of("ParamHairFront"), "PhysicsSetting1", "rev-1"));
        assertEquals(1, requests.size(), "identical revision must not re-run simulation");

        // Revision change mid-flight must cancel the first future and start a second run.
        surface.pushState(new PhysicsSimulatorParameterState(
                "Hair", List.of("ParamAngleX"), List.of("ParamHairFront"), "PhysicsSetting1", "rev-2"));
        assertEquals(2, requests.size());
        assertTrue(futures.get(0).isCancelled(), "previous in-flight future must be cancelled on revision change");

        // Completing the second run renders a ResponseGraph with peak saturation %, clipping flag, and settle time.
        futures.get(1).complete(sampleResult(1.28F, 0.08F, 1.42F));
        assertEquals(2, surface.sections.size());
        final HostPanelItem firstItem = surface.sections.get(0).items().get(0);
        final HostPanelItem.ResponseGraph graph = assertInstanceOf(HostPanelItem.ResponseGraph.class, firstItem);
        assertEquals("PhysicsSetting1:rev-2", graph.revisionKey());
        assertEquals(1, graph.outputSeries().size());
        final HostPanelItem.ResponseSeries channel = graph.outputSeries().get(0);
        assertEquals("ParamHairFront", channel.label());
        assertEquals(128.0F, channel.peakPercent(), 0.01F);
        assertTrue(channel.clipping(), "reach > 1.0 must flag clipping warning");
        assertEquals("1.42s", channel.settleText());

        // Clicking manual recalculate forces a new run even on the same revision.
        surface.clickSection(PhysicsStepResponseDiagnosticsPlugin.SECTION_RECALCULATE);
        assertEquals(3, requests.size(), "manual recalculate must trigger a fresh simulation");
        assertFalse(futures.get(2).isDone());

        // Disabling cleans up subscriptions, cancels in-flight future, and detaches slot.
        plugin.disable();
        assertTrue(futures.get(2).isCancelled(), "disable must cancel in-flight simulation");
        assertTrue(surfaceListeners.isEmpty());
        assertTrue(surface.detached.get());
        assertTrue(surface.stateListeners.isEmpty());
    }

    @Test
    void collapsedSectionSkipsSimulationAndPersistsToggle() throws Exception {
        final RecordingPersistence persistence = new RecordingPersistence(true);
        final List<Consumer<HostPanelSurfaceEvent>> surfaceListeners = new ArrayList<>();
        final HostPanelSurfaceService surfaceService = (surfaceId, listener) -> {
            surfaceListeners.add(listener);
            return () -> surfaceListeners.remove(listener);
        };

        final List<PhysicsSimulatorService.TransientSimulationRequest> requests = new ArrayList<>();
        final List<CompletableFuture<PhysicsSimulatorService.TransientSimulationResult>> futures = new ArrayList<>();
        final PhysicsSimulatorService simulatorService = fakeSimulatorService(requests, futures);

        final PhysicsStepResponseDiagnosticsPlugin plugin = new PhysicsStepResponseDiagnosticsPlugin(persistence);
        plugin.init(contextWith(surfaceService, simulatorService));
        plugin.enable();

        final FakePanelSurface surface = new FakePanelSurface(new PhysicsSimulatorParameterState(
                "Hair", List.of("ParamAngleX"), List.of("ParamHairFront"), "PhysicsSetting1", "rev-1"));
        surfaceListeners.forEach(l -> l.accept(new HostPanelSurfaceEvent(HostPanelSurfaceEvent.Kind.OPENED, surface)));

        assertTrue(requests.isEmpty(), "collapsed section must not run simulation on open");
        assertEquals(1, surface.sections.size());
        assertTrue(surface.sections.get(0).title().startsWith("▸ "));
        assertTrue(surface.sections.get(0).items().isEmpty());

        // Revision change while collapsed must still skip simulation.
        surface.pushState(new PhysicsSimulatorParameterState(
                "Hair", List.of("ParamAngleX"), List.of("ParamHairFront"), "PhysicsSetting1", "rev-2"));
        assertTrue(requests.isEmpty(), "collapsed section must skip simulation on revision change");

        // Expanding persists false and triggers simulation immediately.
        surface.clickSection(PhysicsStepResponseDiagnosticsPlugin.SECTION_DIAGNOSTICS);
        assertEquals(List.of(false), persistence.saved);
        assertEquals(1, requests.size(), "expanding section must schedule simulation");
        assertTrue(surface.sections.get(0).title().startsWith("▾ "));

        // Collapsing while simulation is in-flight cancels it and persists true.
        surface.clickSection(PhysicsStepResponseDiagnosticsPlugin.SECTION_DIAGNOSTICS);
        assertEquals(List.of(false, true), persistence.saved);
        assertTrue(futures.get(0).isCancelled(), "collapsing must cancel in-flight simulation");

        plugin.disable();
    }

    @Test
    void preferencesStorePersistsCollapseAcrossRestarts() throws Exception {
        final String node = TEST_PREFS_PREFIX + UUID.randomUUID();
        try {
            final CollapseStateStore.Persistence persistence =
                    CollapseStateStore.userPreferencesPersistence(node, NoopPluginLogger.INSTANCE);
            final CollapseStateStore first = new CollapseStateStore(persistence);
            assertFalse(first.isCollapsed());
            assertTrue(first.toggleCollapsed());

            final CollapseStateStore second = new CollapseStateStore(persistence);
            assertTrue(second.isCollapsed());
        } finally {
            Preferences.userRoot().node(node).removeNode();
        }
    }

    @Test
    void parameterChangesMinimizeRenderCallsAcrossCollapsedUnchangedAndCompletedStates() throws Exception {
        final RecordingPersistence persistence = new RecordingPersistence(true);
        final List<Consumer<HostPanelSurfaceEvent>> surfaceListeners = new ArrayList<>();
        final HostPanelSurfaceService surfaceService = (surfaceId, listener) -> {
            surfaceListeners.add(listener);
            return () -> surfaceListeners.remove(listener);
        };

        final List<PhysicsSimulatorService.TransientSimulationRequest> requests = new ArrayList<>();
        final List<CompletableFuture<PhysicsSimulatorService.TransientSimulationResult>> futures = new ArrayList<>();
        final PhysicsSimulatorService simulatorService = fakeSimulatorService(requests, futures);

        final PhysicsStepResponseDiagnosticsPlugin plugin = new PhysicsStepResponseDiagnosticsPlugin(persistence);
        plugin.init(contextWith(surfaceService, simulatorService));
        plugin.enable();

        final FakePanelSurface surface = new FakePanelSurface(new PhysicsSimulatorParameterState(
                "Hair", List.of("ParamAngleX"), List.of("ParamHairFront"), "PhysicsSetting1", "rev-1"));
        surfaceListeners.forEach(l -> l.accept(new HostPanelSurfaceEvent(HostPanelSurfaceEvent.Kind.OPENED, surface)));

        // Collapsed state: parameter revision change on same group must trigger zero redundant renders.
        final int updatesBeforeCollapsedChange = surface.updateCount.get();
        surface.pushState(new PhysicsSimulatorParameterState(
                "Hair", List.of("ParamAngleX"), List.of("ParamHairFront"), "PhysicsSetting1", "rev-2"));
        assertEquals(
                updatesBeforeCollapsedChange,
                surface.updateCount.get(),
                "collapsed revision change with unchanged header must not re-render");
        assertTrue(requests.isEmpty());

        // Expand section and complete initial simulation -> renders once for simulating, once for graph.
        surface.clickSection(PhysicsStepResponseDiagnosticsPlugin.SECTION_DIAGNOSTICS);
        assertEquals(1, requests.size());
        futures.get(0).complete(sampleResult(0.85F, 0.0F, 1.10F));
        assertInstanceOf(
                HostPanelItem.ResponseGraph.class,
                surface.sections.get(0).items().get(0));

        // Unchanged state while expanded must trigger zero renders and zero new simulations.
        final int updatesBeforeNoOp = surface.updateCount.get();
        surface.pushState(new PhysicsSimulatorParameterState(
                "Hair", List.of("ParamAngleX"), List.of("ParamHairFront"), "PhysicsSetting1", "rev-2"));
        assertEquals(
                updatesBeforeNoOp,
                surface.updateCount.get(),
                "unchanged expanded state must not call updateSectionedContent");
        assertEquals(1, requests.size());

        // Same-group revision change with existing graph: starting simulation retains current graph
        // while updating the recalculate section header to an in-progress label (1 in-place render),
        // and completion renders the updated graph and restores the recalculate label (2 renders total).
        final int updatesBeforeParamEdit = surface.updateCount.get();
        surface.pushState(new PhysicsSimulatorParameterState(
                "Hair", List.of("ParamAngleX"), List.of("ParamHairFront"), "PhysicsSetting1", "rev-3"));
        assertEquals(2, requests.size());
        assertEquals(
                updatesBeforeParamEdit + 1,
                surface.updateCount.get(),
                "starting same-group recalculation must update recalculate header while retaining current graph");
        final HostPanelItem.ResponseGraph retainedGraph = assertInstanceOf(
                HostPanelItem.ResponseGraph.class,
                surface.sections.get(0).items().get(0));
        assertEquals("PhysicsSetting1:rev-2", retainedGraph.revisionKey());
        assertEquals("↻ Recalculating step response…", surface.sections.get(1).title());

        futures.get(1).complete(sampleResult(1.12F, 0.04F, 1.35F));
        assertEquals(
                updatesBeforeParamEdit + 2,
                surface.updateCount.get(),
                "completing simulation must trigger one updateSectionedContent call");
        final HostPanelItem.ResponseGraph updatedGraph = assertInstanceOf(
                HostPanelItem.ResponseGraph.class,
                surface.sections.get(0).items().get(0));
        assertEquals("PhysicsSetting1:rev-3", updatedGraph.revisionKey());
        assertEquals("↻ Recalculate Step Response", surface.sections.get(1).title());

        plugin.disable();
    }

    @Test
    void distinguishesSimulationFailuresFromServiceUnavailabilityAndLogsErrors() throws Exception {
        final RecordingPersistence persistence = new RecordingPersistence(false);
        final List<Consumer<HostPanelSurfaceEvent>> surfaceListeners = new ArrayList<>();
        final HostPanelSurfaceService surfaceService = (surfaceId, listener) -> {
            surfaceListeners.add(listener);
            return () -> surfaceListeners.remove(listener);
        };
        final RecordingPluginLogger logger = new RecordingPluginLogger();
        final AtomicInteger callIndex = new AtomicInteger();
        final List<CompletableFuture<PhysicsSimulatorService.TransientSimulationResult>> futures = new ArrayList<>();
        final PhysicsSimulatorService simulatorService = (PhysicsSimulatorService) Proxy.newProxyInstance(
                PhysicsSimulatorService.class.getClassLoader(),
                new Class<?>[] {PhysicsSimulatorService.class},
                (proxy, method, args) -> {
                    if ("simulateTransientAsync".equals(method.getName())) {
                        final int call = callIndex.getAndIncrement();
                        if (call == 0) {
                            throw new IllegalStateException("sync-boom");
                        }
                        if (call == 1) {
                            return null;
                        }
                        final CompletableFuture<PhysicsSimulatorService.TransientSimulationResult> future =
                                new CompletableFuture<>();
                        futures.add(future);
                        return future;
                    }
                    throw new UnsupportedOperationException(method.getName());
                });

        final PhysicsStepResponseDiagnosticsPlugin plugin = new PhysicsStepResponseDiagnosticsPlugin(persistence);
        plugin.init(contextWith(surfaceService, simulatorService, logger, defaultLocalization()));
        plugin.enable();

        final FakePanelSurface surface = new FakePanelSurface(new PhysicsSimulatorParameterState(
                "Hair", List.of("ParamAngleX"), List.of("ParamHairFront"), "PhysicsSetting1", "rev-1"));
        surfaceListeners.forEach(l -> l.accept(new HostPanelSurfaceEvent(HostPanelSurfaceEvent.Kind.OPENED, surface)));

        // Call 0: synchronous RuntimeException -> Status.FAILED + error log.
        assertEquals(
                "Step-response simulation failed. Click Recalculate to retry",
                assertInstanceOf(
                                HostPanelItem.Text.class,
                                surface.sections.get(0).items().get(0))
                        .text());
        assertEquals(1, logger.errors.size());
        assertTrue(logger.errors.get(0).contains("PhysicsSetting1"));
        assertInstanceOf(IllegalStateException.class, logger.errorCauses.get(0));

        // Call 1: null CompletionStage -> Status.FAILED + warn log.
        surface.clickSection(PhysicsStepResponseDiagnosticsPlugin.SECTION_RECALCULATE);
        assertEquals(
                "Step-response simulation failed. Click Recalculate to retry",
                assertInstanceOf(
                                HostPanelItem.Text.class,
                                surface.sections.get(0).items().get(0))
                        .text());
        assertEquals(1, logger.warnings.size());
        assertTrue(logger.warnings.get(0).contains("PhysicsSetting1"));

        // Call 2: asynchronous failure -> Status.FAILED + error log.
        surface.clickSection(PhysicsStepResponseDiagnosticsPlugin.SECTION_RECALCULATE);
        final RuntimeException asyncBoom = new RuntimeException("async-boom");
        futures.get(0).completeExceptionally(asyncBoom);
        assertEquals(
                "Step-response simulation failed. Click Recalculate to retry",
                assertInstanceOf(
                                HostPanelItem.Text.class,
                                surface.sections.get(0).items().get(0))
                        .text());
        assertEquals(2, logger.errors.size());
        assertTrue(logger.errors.get(1).contains("PhysicsSetting1"));
        assertEquals(asyncBoom, logger.errorCauses.get(1));

        // Call 3: asynchronous null result -> Status.FAILED + warn log.
        surface.clickSection(PhysicsStepResponseDiagnosticsPlugin.SECTION_RECALCULATE);
        futures.get(1).complete(null);
        assertEquals(
                "Step-response simulation failed. Click Recalculate to retry",
                assertInstanceOf(
                                HostPanelItem.Text.class,
                                surface.sections.get(0).items().get(0))
                        .text());
        assertEquals(2, logger.warnings.size());

        // Call 4: unavailable result -> Status.UNAVAILABLE without error/warn log.
        surface.clickSection(PhysicsStepResponseDiagnosticsPlugin.SECTION_RECALCULATE);
        futures.get(2)
                .complete(new PhysicsSimulatorService.TransientSimulationResult(
                        false, 60, 210, false, List.of(), List.of(), List.of(), List.of()));
        assertEquals(
                "Physics simulator service unavailable",
                assertInstanceOf(
                                HostPanelItem.Text.class,
                                surface.sections.get(0).items().get(0))
                        .text());
        assertEquals(2, logger.errors.size());
        assertEquals(2, logger.warnings.size());

        plugin.disable();

        // Missing simulatorService -> Status.UNAVAILABLE.
        final PhysicsStepResponseDiagnosticsPlugin noServicePlugin =
                new PhysicsStepResponseDiagnosticsPlugin(new RecordingPersistence(false));
        noServicePlugin.init(contextWith(surfaceService, null, logger, defaultLocalization()));
        noServicePlugin.enable();
        final FakePanelSurface noServiceSurface = new FakePanelSurface(new PhysicsSimulatorParameterState(
                "Hair", List.of("ParamAngleX"), List.of("ParamHairFront"), "PhysicsSetting1", "rev-1"));
        surfaceListeners.forEach(
                l -> l.accept(new HostPanelSurfaceEvent(HostPanelSurfaceEvent.Kind.OPENED, noServiceSurface)));
        assertEquals(
                "Physics simulator service unavailable",
                assertInstanceOf(
                                HostPanelItem.Text.class,
                                noServiceSurface.sections.get(0).items().get(0))
                        .text());
        noServicePlugin.disable();
    }

    @Test
    void formatsSeriesTooltipViaLocalizationAndFallsBackToEnglishWhenKeyMissing() throws Exception {
        final List<Consumer<HostPanelSurfaceEvent>> surfaceListeners = new ArrayList<>();
        final HostPanelSurfaceService surfaceService = (surfaceId, listener) -> {
            surfaceListeners.add(listener);
            return () -> surfaceListeners.remove(listener);
        };
        final List<PhysicsSimulatorService.TransientSimulationRequest> requests = new ArrayList<>();
        final List<CompletableFuture<PhysicsSimulatorService.TransientSimulationResult>> futures = new ArrayList<>();
        final PhysicsSimulatorService simulatorService = fakeSimulatorService(requests, futures);

        final PluginLocalization zhLocalization = (PluginLocalization) Proxy.newProxyInstance(
                PluginLocalization.class.getClassLoader(),
                new Class<?>[] {PluginLocalization.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "isAvailable" -> true;
                    case "contains" -> "diagnostics.series-tooltip".equals(args[0]);
                    case "format" -> {
                        final Object[] params = (Object[]) args[1];
                        yield params[0] + ": 峰值 " + params[1] + "%（到达 " + params[2] + "%），稳定 " + params[3];
                    }
                    case "text" -> args.length >= 2 ? args[1] : String.valueOf(args[0]);
                    default -> "";
                });

        final PhysicsStepResponseDiagnosticsPlugin localizedPlugin =
                new PhysicsStepResponseDiagnosticsPlugin(new RecordingPersistence(false));
        localizedPlugin.init(contextWith(surfaceService, simulatorService, NoopPluginLogger.INSTANCE, zhLocalization));
        localizedPlugin.enable();

        final FakePanelSurface surface = new FakePanelSurface(new PhysicsSimulatorParameterState(
                "Hair", List.of("ParamAngleX"), List.of("ParamHairFront"), "PhysicsSetting1", "rev-1"));
        surfaceListeners.forEach(l -> l.accept(new HostPanelSurfaceEvent(HostPanelSurfaceEvent.Kind.OPENED, surface)));
        futures.get(0).complete(sampleResult(1.28F, 0.08F, 1.42F));

        final HostPanelItem.ResponseGraph localizedGraph = assertInstanceOf(
                HostPanelItem.ResponseGraph.class,
                surface.sections.get(0).items().get(0));
        assertEquals(
                "ParamHairFront: 峰值 128%（到达 128%），稳定 1.42s",
                localizedGraph.outputSeries().get(0).summaryTooltip());
        localizedPlugin.disable();

        // Missing key falls back to English template.
        final PhysicsStepResponseDiagnosticsPlugin fallbackPlugin =
                new PhysicsStepResponseDiagnosticsPlugin(new RecordingPersistence(false));
        fallbackPlugin.init(contextWith(surfaceService, simulatorService));
        fallbackPlugin.enable();
        final FakePanelSurface fallbackSurface = new FakePanelSurface(new PhysicsSimulatorParameterState(
                "Hair", List.of("ParamAngleX"), List.of("ParamHairFront"), "PhysicsSetting1", "rev-1"));
        surfaceListeners.forEach(
                l -> l.accept(new HostPanelSurfaceEvent(HostPanelSurfaceEvent.Kind.OPENED, fallbackSurface)));
        futures.get(1).complete(sampleResult(1.28F, 0.08F, 1.42F));

        final HostPanelItem.ResponseGraph fallbackGraph = assertInstanceOf(
                HostPanelItem.ResponseGraph.class,
                fallbackSurface.sections.get(0).items().get(0));
        assertEquals(
                "ParamHairFront: peak 128% (reach 128%), settle 1.42s",
                fallbackGraph.outputSeries().get(0).summaryTooltip());
        fallbackPlugin.disable();
    }

    @Test
    void declaresNoTimerOrSchedulerFields() {
        for (final Field field : PhysicsStepResponseDiagnosticsPlugin.class.getDeclaredFields()) {
            assertFalse(javax.swing.Timer.class.isAssignableFrom(field.getType()));
            assertFalse(java.util.Timer.class.isAssignableFrom(field.getType()));
            assertFalse(ScheduledExecutorService.class.isAssignableFrom(field.getType()));
        }
    }

    private static PhysicsSimulatorService.TransientSimulationResult sampleResult(
            final float reach, final float saturationRatio, final float settleSeconds) {
        final PhysicsSimulatorService.TransientChannelMetric channel =
                new PhysicsSimulatorService.TransientChannelMetric(
                        PhysicsSimulatorService.TransientSimulationRequest.SCENARIO_STEP_HOLD,
                        "PhysicsSetting1",
                        "ParamHairFront",
                        1,
                        "ANGLE",
                        100.0F,
                        1.0F,
                        -0.4F,
                        Math.min(1.0F, reach),
                        Math.min(1.0F, reach),
                        saturationRatio,
                        1.0F,
                        settleSeconds,
                        0.02F,
                        saturationRatio == 0.0F,
                        true,
                        List.of(0.0F, 0.6F, 1.0F, 0.4F, 0.02F),
                        reach,
                        List.of(0.0F, 0.6F, 1.0F, 0.4F, 0.02F));
        return new PhysicsSimulatorService.TransientSimulationResult(
                true, 60, 210, true, List.of(), List.of(channel), List.of(), List.of(1.0F, 1.0F, 0.0F, 0.0F, 0.0F));
    }

    private static PhysicsSimulatorService fakeSimulatorService(
            final List<PhysicsSimulatorService.TransientSimulationRequest> requests,
            final List<CompletableFuture<PhysicsSimulatorService.TransientSimulationResult>> futures) {
        return (PhysicsSimulatorService) Proxy.newProxyInstance(
                PhysicsSimulatorService.class.getClassLoader(),
                new Class<?>[] {PhysicsSimulatorService.class},
                (proxy, method, args) -> {
                    if ("simulateTransientAsync".equals(method.getName()) && args != null && args.length == 1) {
                        requests.add((PhysicsSimulatorService.TransientSimulationRequest) args[0]);
                        final CompletableFuture<PhysicsSimulatorService.TransientSimulationResult> future =
                                new CompletableFuture<>();
                        futures.add(future);
                        return future;
                    }
                    throw new UnsupportedOperationException(method.getName());
                });
    }

    private static PluginContext contextWith(
            final HostPanelSurfaceService surfaceService, final PhysicsSimulatorService simulatorService) {
        return contextWith(surfaceService, simulatorService, NoopPluginLogger.INSTANCE, defaultLocalization());
    }

    private static PluginContext contextWith(
            final HostPanelSurfaceService surfaceService,
            final PhysicsSimulatorService simulatorService,
            final PluginLogger logger,
            final PluginLocalization localization) {
        final PluginServices.Builder servicesBuilder =
                PluginServices.builder().install(HostPanelSurfaceService.class, surfaceService);
        if (simulatorService != null) {
            servicesBuilder.install(PhysicsSimulatorService.class, simulatorService);
        }
        final var services = servicesBuilder.build();
        return (PluginContext) Proxy.newProxyInstance(
                PluginContext.class.getClassLoader(), new Class<?>[] {PluginContext.class}, (proxy, method, args) -> {
                    return switch (method.getName()) {
                        case "services" -> services;
                        case "logger" -> logger;
                        case "localization" -> localization;
                        default -> throw new UnsupportedOperationException(method.getName());
                    };
                });
    }

    private static PluginLocalization defaultLocalization() {
        return (PluginLocalization) Proxy.newProxyInstance(
                PluginLocalization.class.getClassLoader(),
                new Class<?>[] {PluginLocalization.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "isAvailable" -> true;
                    case "contains" -> false;
                    case "text" -> args != null && args.length >= 2 ? args[1] : String.valueOf(args[0]);
                    default -> args != null && args.length > 0 ? String.valueOf(args[0]) : "";
                });
    }

    private static final class RecordingPluginLogger implements PluginLogger {
        private final List<String> warnings = new ArrayList<>();
        private final List<String> errors = new ArrayList<>();
        private final List<Throwable> errorCauses = new ArrayList<>();

        @Override
        public void debug(final String message) {}

        @Override
        public void info(final String message) {}

        @Override
        public void warn(final String message) {
            warnings.add(message);
        }

        @Override
        public void error(final String message) {
            errors.add(message);
            errorCauses.add(null);
        }

        @Override
        public void error(final String message, final Throwable throwable) {
            errors.add(message);
            errorCauses.add(throwable);
        }
    }

    private static final class RecordingPersistence implements CollapseStateStore.Persistence {
        private final AtomicInteger loadCount = new AtomicInteger();
        private final List<Boolean> saved = new ArrayList<>();
        private boolean stored;

        private RecordingPersistence(final boolean initial) {
            this.stored = initial;
        }

        @Override
        public boolean load() {
            loadCount.incrementAndGet();
            return stored;
        }

        @Override
        public void save(final boolean collapsed) {
            stored = collapsed;
            saved.add(collapsed);
        }
    }

    private static final class FakePanelSurface implements HostPanelSurface {
        private PhysicsSimulatorParameterState state;
        private SlotPosition attachedPosition;
        private List<HostPanelSection> sections = List.of();
        private Consumer<String> headerClick;
        private final List<Consumer<PhysicsSimulatorParameterState>> stateListeners = new ArrayList<>();
        private final AtomicBoolean detached = new AtomicBoolean();
        private final AtomicInteger updateCount = new AtomicInteger();

        private FakePanelSurface(final PhysicsSimulatorParameterState state) {
            this.state = state;
        }

        private void pushState(final PhysicsSimulatorParameterState next) {
            this.state = next;
            for (final Consumer<PhysicsSimulatorParameterState> listener : List.copyOf(stateListeners)) {
                listener.accept(next);
            }
        }

        private void clickSection(final String sectionId) {
            headerClick.accept(sectionId);
        }

        @Override
        public String surfaceId() {
            return HostPanelSurfaceService.PHYSICS_SIMULATOR_PARAMETERS_SURFACE_ID;
        }

        @Override
        public Registration attachSectionedContent(
                final SlotPosition position,
                final List<HostPanelSection> sections,
                final Consumer<String> onSectionHeaderClick) {
            this.attachedPosition = position;
            this.sections = List.copyOf(sections);
            this.headerClick = onSectionHeaderClick;
            return () -> detached.set(true);
        }

        @Override
        public void updateSectionedContent(final Registration handle, final List<HostPanelSection> sections) {
            updateCount.incrementAndGet();
            this.sections = List.copyOf(sections);
        }

        @Override
        public Optional<PhysicsSimulatorParameterState> physicsParameterState() {
            return Optional.of(state);
        }

        @Override
        public Registration subscribePhysicsParameterState(final Consumer<PhysicsSimulatorParameterState> listener) {
            stateListeners.add(listener);
            return () -> stateListeners.remove(listener);
        }
    }
}
