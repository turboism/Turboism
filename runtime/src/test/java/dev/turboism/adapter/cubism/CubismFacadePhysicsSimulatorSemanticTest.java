package dev.turboism.adapter.cubism;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.editor.host.EditorHostThread;
import dev.turboism.adapter.cubism.editor.physics.PhysicsSettingsLifecycleEvents;
import dev.turboism.adapter.cubism.editor.physics.PhysicsSettingsWriteCoordinator;
import dev.turboism.adapter.cubism.editor.physics.PhysicsWriteCoordinatorLifecycleTest;
import dev.turboism.adapter.cubism.lifecycle.EditorObjectLifecycleCoordinator;
import dev.turboism.core.event.PluginEventBus;
import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.runtime.RuntimeScheduler;
import dev.turboism.permissions.CubismPermissionGate;
import dev.turboism.permissions.PermissionChecker;
import dev.turboism.sdk.cubism.event.CubismOperation;
import dev.turboism.sdk.cubism.event.CubismOperationLifecycleEvent;
import dev.turboism.sdk.cubism.event.PhysicsSettingsLifecycleEvent;
import dev.turboism.sdk.cubism.model.PhysicsSettings;
import dev.turboism.sdk.cubism.physics.PhysicsSimulatorService;
import dev.turboism.sdk.event.EventBus;
import dev.turboism.sdk.permission.PluginPermission;
import dev.turboism.test.Stubs;
import dev.turboism.testkit.RecordingHostSnapshotSource;
import dev.turboism.testkit.RuntimeTestKit;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;
import org.junit.jupiter.api.Test;

/**
 * Verifies {@link CubismFacadeImpl#physicsSimulator()} semantic operation lifecycle coverage:
 *
 * <ul>
 *   <li>All 20 write methods emit {@link CubismOperationLifecycleEvent} ({@code Before}/{@code On}/{@code After}).
 *   <li>Unconfirmed return values emit {@code Before} and {@code After(confirmed=false)} with zero {@code On}.
 *   <li>All 7 read-only query methods emit zero {@link CubismOperationLifecycleEvent} phases.
 *   <li>For {@link PhysicsSettingsWriteCoordinator.VetoGuardedPhysicsSimulator} delegates,
 *       {@link PhysicsSettingsLifecycleEvent.BeforeVeto} runs before {@link CubismOperationLifecycleEvent.Before},
 *       and a veto emits zero derived {@link CubismOperationLifecycleEvent} phases.
 * </ul>
 */
final class CubismFacadePhysicsSimulatorSemanticTest {

    @Test
    void allTwentyWriteMethodsEmitSemanticLifecycleAndSevenReadMethodsEmitNone() throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            final RuntimeEventBroker.Owner owner = broker.admit("test.facade.physics.semantic");
            owner.activate();
            final PluginEventBus bus = new PluginEventBus(broker, owner.key(), PermissionChecker.allowAll());

            final List<CubismOperationLifecycleEvent> events = new CopyOnWriteArrayList<>();
            final AtomicReference<CountDownLatch> afterLatch = new AtomicReference<>(new CountDownLatch(1));
            bus.subscribe(CubismOperationLifecycleEvent.Before.class, events::add);
            bus.subscribe(CubismOperationLifecycleEvent.On.class, events::add);
            bus.subscribe(CubismOperationLifecycleEvent.After.class, event -> {
                events.add(event);
                afterLatch.get().countDown();
            });

            final EditorObjectLifecycleCoordinator objectLifecycle = new EditorObjectLifecycleCoordinator();
            objectLifecycle.attachEventBroker(broker);

            final RecordingPhysicsSimulator stub = new RecordingPhysicsSimulator();
            final PhysicsSimulatorService service =
                    buildFacade(objectLifecycle, stub).physicsSimulator();

            // Read-only methods (including simulateTransient with applyToLiveOutputs=false or null) must emit ZERO
            // semantic operation events.
            final PhysicsSimulatorService.TransientSimulationRequest readOnlyTransientReq =
                    new PhysicsSimulatorService.TransientSimulationRequest(
                            List.of("Group1"),
                            PhysicsSimulatorService.TransientSimulationRequest.MODE_TRANSIENT,
                            List.of(),
                            12,
                            24,
                            18,
                            1.0F,
                            false,
                            0.05F,
                            5.0F,
                            false,
                            1,
                            120);
            service.listPresets();
            service.exportPresetsXml();
            service.exportPhysicsJson(true);
            service.cursorTrackingSettings();
            service.windowState();
            service.playlists();
            service.randomPoseConfig();
            service.simulateTransient(readOnlyTransientReq);
            service.simulateTransient(null);
            service.simulateTransientAsync(readOnlyTransientReq)
                    .toCompletableFuture()
                    .get(5, TimeUnit.SECONDS);
            service.simulateTransientAsync(null).toCompletableFuture().get(5, TimeUnit.SECONDS);
            assertTrue(events.isEmpty(), "Read-only PhysicsSimulatorService methods must emit zero semantic events");

            // All 20 write methods must emit Before -> On -> After(confirmed=true).
            final PhysicsSimulatorService.CreatePresetRequest createReq =
                    new PhysicsSimulatorService.CreatePresetRequest(
                            PhysicsSimulatorService.PresetKind.INPUT,
                            "PresetA",
                            true,
                            null,
                            null,
                            List.of(),
                            List.of());
            final PhysicsSimulatorService.ApplyPresetRequest applyReq =
                    new PhysicsSimulatorService.ApplyPresetRequest("Group1", "Hair", "InputA", null, false);
            final PhysicsSimulatorService.SimulationRequest simReq =
                    new PhysicsSimulatorService.SimulationRequest(List.of("Group1"), 16, 1.0F, false);
            final PhysicsSimulatorService.TransientSimulationRequest liveTransientReq =
                    new PhysicsSimulatorService.TransientSimulationRequest(
                            List.of("Group1"),
                            PhysicsSimulatorService.TransientSimulationRequest.MODE_TRANSIENT,
                            List.of(),
                            12,
                            24,
                            18,
                            1.0F,
                            true,
                            0.05F,
                            5.0F,
                            false,
                            1,
                            120);
            final PhysicsSimulatorService.OutputAdjustmentRequest adjustReq =
                    new PhysicsSimulatorService.OutputAdjustmentRequest(
                            PhysicsSimulatorService.OutputAdjustmentAction.FIT,
                            List.of("Group1"),
                            false,
                            100.0F,
                            10.0F,
                            null);
            final PhysicsSimulatorService.WindowControlRequest windowReq =
                    new PhysicsSimulatorService.WindowControlRequest(
                            Boolean.TRUE,
                            null,
                            null,
                            null,
                            null,
                            null,
                            null,
                            null,
                            null,
                            null,
                            null,
                            null,
                            null,
                            null,
                            null,
                            null,
                            null,
                            null,
                            null,
                            null,
                            false,
                            false,
                            false,
                            false,
                            false,
                            false);
            final PhysicsSimulatorService.PlaylistMutationRequest playlistReq =
                    new PhysicsSimulatorService.PlaylistMutationRequest(
                            PhysicsSimulatorService.PlaylistMutationAction.CREATE_PLAYLIST,
                            null,
                            "Playlist1",
                            null,
                            null,
                            -1,
                            null,
                            null,
                            null);
            final PhysicsSimulatorService.RandomPoseUpdateRequest randomPoseReq =
                    new PhysicsSimulatorService.RandomPoseUpdateRequest(0, 0, List.of(), List.of());

            assertConfirmedWrite(
                    events,
                    afterLatch,
                    CubismOperation.UPDATE_PHYSICS_SETTINGS,
                    "physics.presets.create",
                    () -> service.createPreset(createReq));
            assertConfirmedWrite(
                    events,
                    afterLatch,
                    CubismOperation.UPDATE_PHYSICS_SETTINGS,
                    "physics.presets.update",
                    () -> service.updatePreset(createReq));
            assertConfirmedWrite(
                    events,
                    afterLatch,
                    CubismOperation.UPDATE_PHYSICS_SETTINGS,
                    "physics.presets.rename",
                    () -> service.renamePreset(PhysicsSimulatorService.PresetKind.INPUT, "A", "B"));
            assertConfirmedWrite(
                    events,
                    afterLatch,
                    CubismOperation.UPDATE_PHYSICS_SETTINGS,
                    "physics.presets.delete",
                    () -> service.deletePreset(PhysicsSimulatorService.PresetKind.INPUT, "B"));
            assertConfirmedWrite(
                    events,
                    afterLatch,
                    CubismOperation.UPDATE_PHYSICS_SETTINGS,
                    "physics.presets.import",
                    () -> service.importPresetsXml("<presets/>".getBytes(StandardCharsets.UTF_8)));
            assertConfirmedWrite(
                    events,
                    afterLatch,
                    CubismOperation.UPDATE_PHYSICS_SETTINGS,
                    "physics.presets.reset",
                    () -> service.resetPresets(PhysicsSimulatorService.PresetKind.INPUT));
            assertConfirmedWrite(
                    events,
                    afterLatch,
                    CubismOperation.UPDATE_PHYSICS_SETTINGS,
                    "physics.presets.apply",
                    () -> service.applyPreset(applyReq));
            assertConfirmedWrite(
                    events,
                    afterLatch,
                    CubismOperation.EXECUTE_EDITOR_COMMAND,
                    "physics.simulate",
                    () -> service.simulate(simReq));
            assertConfirmedWrite(
                    events,
                    afterLatch,
                    CubismOperation.UPDATE_PHYSICS_SETTINGS,
                    "physics.simulate.transient",
                    () -> service.simulateTransient(liveTransientReq));
            assertConfirmedWrite(
                    events,
                    afterLatch,
                    CubismOperation.UPDATE_PHYSICS_SETTINGS,
                    "physics.simulate.transient",
                    () -> service.simulateTransientAsync(liveTransientReq)
                            .toCompletableFuture()
                            .join());
            assertConfirmedWrite(
                    events,
                    afterLatch,
                    CubismOperation.UPDATE_PHYSICS_SETTINGS,
                    "physics.output-scale",
                    () -> service.adjustOutputScale(adjustReq));
            assertConfirmedWrite(
                    events,
                    afterLatch,
                    CubismOperation.UPDATE_PHYSICS_SETTINGS,
                    "physics.json.import",
                    () -> service.importPhysicsJson("{}".getBytes(StandardCharsets.UTF_8)));
            assertConfirmedWrite(
                    events,
                    afterLatch,
                    CubismOperation.UPDATE_PHYSICS_SETTINGS,
                    "physics.reset-fps",
                    service::resetCalculationFps);
            assertConfirmedWrite(
                    events,
                    afterLatch,
                    CubismOperation.UPDATE_PHYSICS_SETTINGS,
                    "physics.cursor.write",
                    () -> service.replaceCursorTrackingSettings(List.of()));
            assertConfirmedWrite(
                    events, afterLatch, CubismOperation.RESET_PARAMETER_TO_DEFAULT, "physics.parameters.reset", () -> {
                        service.resetParametersToDefault();
                        return Boolean.TRUE;
                    });
            assertConfirmedWrite(
                    events,
                    afterLatch,
                    CubismOperation.UPDATE_PHYSICS_SETTINGS,
                    "physics.parameters.clean",
                    service::cleanInvalidParameters);
            assertConfirmedWrite(
                    events,
                    afterLatch,
                    CubismOperation.UPDATE_EDITOR_UI_STATE,
                    "physics.window.open",
                    service::openWindow);
            assertConfirmedWrite(
                    events,
                    afterLatch,
                    CubismOperation.UPDATE_EDITOR_UI_STATE,
                    "physics.window.close",
                    service::closeWindow);
            assertConfirmedWrite(
                    events,
                    afterLatch,
                    CubismOperation.UPDATE_EDITOR_UI_STATE,
                    "physics.window.configure",
                    () -> service.configureWindow(windowReq));
            assertConfirmedWrite(
                    events,
                    afterLatch,
                    CubismOperation.UPDATE_SCENE_BLENDING_SETTINGS,
                    "physics.playlists.write",
                    () -> service.managePlaylists(playlistReq));
            assertConfirmedWrite(
                    events,
                    afterLatch,
                    CubismOperation.UPDATE_PHYSICS_SETTINGS,
                    "physics.random_pose.write",
                    () -> service.updateRandomPoseConfig(randomPoseReq));
            assertConfirmedWrite(
                    events,
                    afterLatch,
                    CubismOperation.SET_PARAMETER_VALUE,
                    "physics.random_pose.write",
                    () -> service.executeRandomPose(0));

            // Unconfirmed results emit Before -> After(confirmed=false) with zero On.
            stub.confirmOutcomes = false;
            assertUnconfirmedWrite(
                    events,
                    afterLatch,
                    CubismOperation.UPDATE_PHYSICS_SETTINGS,
                    () -> service.deletePreset(PhysicsSimulatorService.PresetKind.INPUT, "Missing"));
            assertUnconfirmedWrite(
                    events, afterLatch, CubismOperation.UPDATE_PHYSICS_SETTINGS, service::cleanInvalidParameters);
            assertUnconfirmedWrite(
                    events,
                    afterLatch,
                    CubismOperation.UPDATE_PHYSICS_SETTINGS,
                    () -> service.importPhysicsJson("{}".getBytes(StandardCharsets.UTF_8)));
            assertUnconfirmedWrite(events, afterLatch, CubismOperation.UPDATE_EDITOR_UI_STATE, service::openWindow);
            assertUnconfirmedWrite(events, afterLatch, CubismOperation.UPDATE_EDITOR_UI_STATE, service::closeWindow);
            assertUnconfirmedWrite(
                    events,
                    afterLatch,
                    CubismOperation.UPDATE_PHYSICS_SETTINGS,
                    () -> service.simulateTransient(liveTransientReq));
            assertUnconfirmedWrite(
                    events,
                    afterLatch,
                    CubismOperation.UPDATE_PHYSICS_SETTINGS,
                    () -> service.simulateTransientAsync(liveTransientReq)
                            .toCompletableFuture()
                            .join());
            assertUnconfirmedWrite(
                    events, afterLatch, CubismOperation.SET_PARAMETER_VALUE, () -> service.executeRandomPose(0));
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void thrownExceptionEmitsSemanticAfterUnconfirmedWithoutDanglingBefore() throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            final RuntimeEventBroker.Owner owner = broker.admit("test.facade.physics.semantic.exception");
            owner.activate();
            final PluginEventBus bus = new PluginEventBus(broker, owner.key(), PermissionChecker.allowAll());

            final PhysicsSettingsLifecycleEvents physicsEvents = new PhysicsSettingsLifecycleEvents();
            physicsEvents.attachEventBroker(broker);
            final EditorObjectLifecycleCoordinator objectLifecycle = new EditorObjectLifecycleCoordinator();
            objectLifecycle.attachEventBroker(broker);

            final List<CubismOperationLifecycleEvent> semanticEvents = new CopyOnWriteArrayList<>();
            final List<PhysicsSettingsLifecycleEvent> physicsRecorded = new CopyOnWriteArrayList<>();
            final AtomicReference<CountDownLatch> afterLatch = new AtomicReference<>(new CountDownLatch(1));

            bus.subscribe(CubismOperationLifecycleEvent.Before.class, semanticEvents::add);
            bus.subscribe(CubismOperationLifecycleEvent.On.class, semanticEvents::add);
            bus.subscribe(CubismOperationLifecycleEvent.After.class, event -> {
                semanticEvents.add(event);
                afterLatch.get().countDown();
            });
            bus.subscribe(PhysicsSettingsLifecycleEvent.BeforeVeto.class, physicsRecorded::add);
            bus.subscribe(PhysicsSettingsLifecycleEvent.Before.class, physicsRecorded::add);
            bus.subscribe(PhysicsSettingsLifecycleEvent.On.class, physicsRecorded::add);
            bus.subscribe(PhysicsSettingsLifecycleEvent.After.class, event -> {
                physicsRecorded.add(event);
                afterLatch.get().countDown();
            });

            // 1. Direct semantic-wrapped write throwing RuntimeException must close Before with After(confirmed=false).
            final RecordingPhysicsSimulator throwingDirect = new RecordingPhysicsSimulator() {
                @Override
                public boolean closeWindow() {
                    throw new IllegalStateException("window-close-exploded");
                }
            };
            final PhysicsSimulatorService directService =
                    buildFacade(objectLifecycle, throwingDirect).physicsSimulator();
            final IllegalStateException directError =
                    assertThrows(IllegalStateException.class, directService::closeWindow);
            assertEquals("window-close-exploded", directError.getMessage());
            assertTrue(afterLatch.get().await(5, TimeUnit.SECONDS), "Expected semantic After on thrown exception");
            assertEquals(
                    1,
                    semanticEvents.stream()
                            .filter(CubismOperationLifecycleEvent.Before.class::isInstance)
                            .count());
            assertEquals(
                    0,
                    semanticEvents.stream()
                            .filter(CubismOperationLifecycleEvent.On.class::isInstance)
                            .count(),
                    "Thrown exception must never emit semantic On");
            final CubismOperationLifecycleEvent.After directAfter = semanticEvents.stream()
                    .filter(CubismOperationLifecycleEvent.After.class::isInstance)
                    .map(CubismOperationLifecycleEvent.After.class::cast)
                    .findFirst()
                    .orElseThrow();
            assertFalse(directAfter.confirmed(), "Thrown exception must emit After(confirmed=false)");
            assertEquals(
                    CubismOperation.UPDATE_EDITOR_UI_STATE,
                    directAfter.operation().operation());

            // 2. Veto-guarded write throwing after admission must close BOTH physics and semantic Before phases.
            semanticEvents.clear();
            physicsRecorded.clear();
            afterLatch.set(new CountDownLatch(2));
            final VetoGuardedStub throwingGuarded = new VetoGuardedStub(physicsEvents) {
                @Override
                public int resetCalculationFps() {
                    return PhysicsWriteCoordinatorLifecycleTest.executeThroughCoordinator(
                            physicsEvents,
                            PhysicsSettingsLifecycleEvent.Operation.RESET_CALCULATION_FPS,
                            "model-guarded",
                            1,
                            60,
                            () -> {
                                throw new IllegalStateException("fps-reset-exploded");
                            });
                }
            };
            final PhysicsSimulatorService guardedService =
                    buildFacade(objectLifecycle, throwingGuarded).physicsSimulator();
            final IllegalStateException guardedError =
                    assertThrows(IllegalStateException.class, guardedService::resetCalculationFps);
            assertEquals("fps-reset-exploded", guardedError.getMessage());
            assertTrue(
                    afterLatch.get().await(5, TimeUnit.SECONDS),
                    "Expected both physics After and semantic After on thrown exception");
            assertEquals(
                    0,
                    semanticEvents.stream()
                            .filter(CubismOperationLifecycleEvent.On.class::isInstance)
                            .count());
            assertEquals(
                    0,
                    physicsRecorded.stream()
                            .filter(PhysicsSettingsLifecycleEvent.On.class::isInstance)
                            .count());
            final CubismOperationLifecycleEvent.After guardedSemanticAfter = semanticEvents.stream()
                    .filter(CubismOperationLifecycleEvent.After.class::isInstance)
                    .map(CubismOperationLifecycleEvent.After.class::cast)
                    .findFirst()
                    .orElseThrow();
            assertFalse(guardedSemanticAfter.confirmed());
            final PhysicsSettingsLifecycleEvent.After guardedPhysicsAfter = physicsRecorded.stream()
                    .filter(PhysicsSettingsLifecycleEvent.After.class::isInstance)
                    .map(PhysicsSettingsLifecycleEvent.After.class::cast)
                    .findFirst()
                    .orElseThrow();
            assertFalse(guardedPhysicsAfter.succeeded());
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void vetoGuardedPhysicsWritesEvaluateBeforeVetoBeforeSemanticBeforeAndEmitZeroSemanticOnVeto() throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            final RuntimeEventBroker.Owner owner = broker.admit("test.facade.physics.veto.order");
            owner.activate();
            final PluginEventBus bus = new PluginEventBus(broker, owner.key(), PermissionChecker.allowAll());

            final PhysicsSettingsLifecycleEvents physicsEvents = new PhysicsSettingsLifecycleEvents();
            physicsEvents.attachEventBroker(broker);
            final EditorObjectLifecycleCoordinator objectLifecycle = new EditorObjectLifecycleCoordinator();
            objectLifecycle.attachEventBroker(broker);

            final List<EventBus.TurboismEvent> timeline = new CopyOnWriteArrayList<>();
            final AtomicBoolean vetoNext = new AtomicBoolean(true);
            final AtomicReference<CountDownLatch> completionLatch = new AtomicReference<>(new CountDownLatch(2));

            bus.subscribe(PhysicsSettingsLifecycleEvent.BeforeVeto.class, event -> {
                timeline.add(event);
                if (vetoNext.get()) {
                    event.cancel("blocked-by-policy");
                }
            });
            bus.subscribe(PhysicsSettingsLifecycleEvent.Before.class, timeline::add);
            bus.subscribe(PhysicsSettingsLifecycleEvent.On.class, timeline::add);
            bus.subscribe(PhysicsSettingsLifecycleEvent.After.class, event -> {
                timeline.add(event);
                completionLatch.get().countDown();
            });
            bus.subscribe(CubismOperationLifecycleEvent.Before.class, timeline::add);
            bus.subscribe(CubismOperationLifecycleEvent.On.class, timeline::add);
            bus.subscribe(CubismOperationLifecycleEvent.After.class, event -> {
                timeline.add(event);
                completionLatch.get().countDown();
            });

            final VetoGuardedStub delegate = new VetoGuardedStub(physicsEvents);
            final PhysicsSimulatorService service =
                    buildFacade(objectLifecycle, delegate).physicsSimulator();

            // 1. Vetoed path across all 6 BeforeVeto-guarded methods: ZERO CubismOperationLifecycleEvent phases.
            final PhysicsSimulatorService.TransientSimulationRequest liveTransientReq =
                    new PhysicsSimulatorService.TransientSimulationRequest(
                            List.of("Group1"),
                            PhysicsSimulatorService.TransientSimulationRequest.MODE_TRANSIENT,
                            List.of(),
                            12,
                            24,
                            18,
                            1.0F,
                            true,
                            0.05F,
                            5.0F,
                            false,
                            1,
                            120);
            final List<Runnable> sixGuardedCalls = List.of(
                    () -> service.applyPreset(
                            new PhysicsSimulatorService.ApplyPresetRequest("Group1", "Hair", "InputA", null, false)),
                    () -> service.simulateTransient(liveTransientReq),
                    () -> service.simulateTransientAsync(liveTransientReq),
                    () -> service.adjustOutputScale(new PhysicsSimulatorService.OutputAdjustmentRequest(
                            PhysicsSimulatorService.OutputAdjustmentAction.FIT,
                            List.of("Group1"),
                            false,
                            100.0F,
                            10.0F,
                            null)),
                    () -> service.importPhysicsJson("{}".getBytes(StandardCharsets.UTF_8)),
                    service::resetCalculationFps,
                    service::cleanInvalidParameters);

            for (final Runnable call : sixGuardedCalls) {
                timeline.clear();
                final IllegalStateException thrown = assertThrows(IllegalStateException.class, call::run);
                assertTrue(thrown.getMessage().contains("blocked-by-policy"));
                assertEquals(1, timeline.size(), "Only BeforeVeto should be emitted when cancelled");
                assertTrue(timeline.get(0) instanceof PhysicsSettingsLifecycleEvent.BeforeVeto);
                assertEquals(
                        0,
                        timeline.stream()
                                .filter(CubismOperationLifecycleEvent.class::isInstance)
                                .count(),
                        "Vetoed physics write must emit ZERO CubismOperationLifecycleEvent phases");
            }

            // 2. Admitted path: BeforeVeto is recorded before semantic Before, and both Afters succeed.
            vetoNext.set(false);
            timeline.clear();
            completionLatch.set(new CountDownLatch(2));
            assertEquals(60, service.resetCalculationFps());
            assertTrue(completionLatch.get().await(5, TimeUnit.SECONDS), "Expected both After events");

            int vetoIndex = -1;
            int semanticBeforeIndex = -1;
            for (int i = 0; i < timeline.size(); i++) {
                final EventBus.TurboismEvent event = timeline.get(i);
                if (vetoIndex < 0 && event instanceof PhysicsSettingsLifecycleEvent.BeforeVeto) {
                    vetoIndex = i;
                }
                if (semanticBeforeIndex < 0 && event instanceof CubismOperationLifecycleEvent.Before) {
                    semanticBeforeIndex = i;
                }
            }
            assertTrue(vetoIndex >= 0, "Expected PhysicsSettingsLifecycleEvent.BeforeVeto");
            assertTrue(semanticBeforeIndex > vetoIndex, "BeforeVeto must precede CubismOperationLifecycleEvent.Before");
            assertTrue(
                    timeline.stream().anyMatch(PhysicsSettingsLifecycleEvent.On.class::isInstance),
                    "Expected PhysicsSettingsLifecycleEvent.On");
            assertTrue(
                    timeline.stream().anyMatch(CubismOperationLifecycleEvent.On.class::isInstance),
                    "Expected CubismOperationLifecycleEvent.On");

            // 3. Admitted async path for simulateTransientAsync: BeforeVeto precedes semantic Before, both Afters fire.
            timeline.clear();
            completionLatch.set(new CountDownLatch(2));
            final PhysicsSimulatorService.TransientSimulationResult asyncResult = service.simulateTransientAsync(
                            liveTransientReq)
                    .toCompletableFuture()
                    .get(5, TimeUnit.SECONDS);
            assertTrue(asyncResult.available());
            assertTrue(completionLatch.get().await(5, TimeUnit.SECONDS), "Expected both async After events");
            int asyncVetoIndex = -1;
            int asyncSemanticBeforeIndex = -1;
            for (int i = 0; i < timeline.size(); i++) {
                final EventBus.TurboismEvent event = timeline.get(i);
                if (asyncVetoIndex < 0 && event instanceof PhysicsSettingsLifecycleEvent.BeforeVeto) {
                    asyncVetoIndex = i;
                }
                if (asyncSemanticBeforeIndex < 0 && event instanceof CubismOperationLifecycleEvent.Before) {
                    asyncSemanticBeforeIndex = i;
                }
            }
            assertTrue(asyncVetoIndex >= 0, "Expected async PhysicsSettingsLifecycleEvent.BeforeVeto");
            assertTrue(
                    asyncSemanticBeforeIndex > asyncVetoIndex,
                    "Async BeforeVeto must precede CubismOperationLifecycleEvent.Before");
            assertEquals(
                    1,
                    timeline.stream()
                            .filter(PhysicsSettingsLifecycleEvent.BeforeVeto.class::isInstance)
                            .count(),
                    "Expected exactly one async PhysicsSettingsLifecycleEvent.BeforeVeto");
            assertEquals(
                    1,
                    timeline.stream()
                            .filter(PhysicsSettingsLifecycleEvent.After.class::isInstance)
                            .count(),
                    "Expected exactly one async PhysicsSettingsLifecycleEvent.After");
            assertEquals(
                    1,
                    timeline.stream()
                            .filter(CubismOperationLifecycleEvent.After.class::isInstance)
                            .count(),
                    "Expected exactly one async CubismOperationLifecycleEvent.After");
            assertTrue(
                    timeline.stream().anyMatch(PhysicsSettingsLifecycleEvent.On.class::isInstance),
                    "Expected async PhysicsSettingsLifecycleEvent.On");
            assertTrue(
                    timeline.stream().anyMatch(CubismOperationLifecycleEvent.On.class::isInstance),
                    "Expected async CubismOperationLifecycleEvent.On");
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void vetoGuardedPhysicsWritesPropagateUnifiedDeferredSemanticScopeAcrossRealEdtDispatch() throws Exception {
        assertFalse(javax.swing.SwingUtilities.isEventDispatchThread());
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            final RuntimeEventBroker.Owner owner = broker.admit("test.facade.physics.cross.edt");
            owner.activate();
            final PluginEventBus bus = new PluginEventBus(broker, owner.key(), PermissionChecker.allowAll());

            final PhysicsSettingsLifecycleEvents physicsEvents = new PhysicsSettingsLifecycleEvents();
            physicsEvents.attachEventBroker(broker);
            final EditorObjectLifecycleCoordinator objectLifecycle = new EditorObjectLifecycleCoordinator();
            objectLifecycle.attachEventBroker(broker);

            final List<EventBus.TurboismEvent> timeline = new CopyOnWriteArrayList<>();
            final AtomicBoolean vetoNext = new AtomicBoolean(false);
            final AtomicReference<CountDownLatch> completionLatch = new AtomicReference<>(new CountDownLatch(2));

            bus.subscribe(PhysicsSettingsLifecycleEvent.BeforeVeto.class, event -> {
                timeline.add(event);
                if (vetoNext.get()) {
                    event.cancel("blocked-on-edt");
                }
            });
            bus.subscribe(PhysicsSettingsLifecycleEvent.Before.class, timeline::add);
            bus.subscribe(PhysicsSettingsLifecycleEvent.On.class, timeline::add);
            bus.subscribe(PhysicsSettingsLifecycleEvent.After.class, event -> {
                timeline.add(event);
                completionLatch.get().countDown();
            });
            bus.subscribe(CubismOperationLifecycleEvent.Before.class, timeline::add);
            bus.subscribe(CubismOperationLifecycleEvent.On.class, timeline::add);
            bus.subscribe(CubismOperationLifecycleEvent.After.class, event -> {
                timeline.add(event);
                completionLatch.get().countDown();
            });

            final AtomicBoolean ranOnEdt = new AtomicBoolean(false);
            final VetoGuardedStub crossEdtDelegate = new VetoGuardedStub(physicsEvents) {
                @Override
                public int resetCalculationFps() {
                    return EditorHostThread.dispatch("physics-reset-fps-edt", () -> {
                        ranOnEdt.set(javax.swing.SwingUtilities.isEventDispatchThread());
                        return super.resetCalculationFps();
                    });
                }
            };
            final PhysicsSimulatorService service =
                    buildFacade(objectLifecycle, crossEdtDelegate).physicsSimulator();

            // 1. Admitted cross-EDT physics write emits both physics and semantic Before/On/After(confirmed=true).
            assertEquals(60, service.resetCalculationFps());
            assertTrue(ranOnEdt.get());
            assertTrue(completionLatch.get().await(5, TimeUnit.SECONDS));
            assertTrue(timeline.stream().anyMatch(CubismOperationLifecycleEvent.Before.class::isInstance));
            assertTrue(timeline.stream().anyMatch(CubismOperationLifecycleEvent.On.class::isInstance));
            final CubismOperationLifecycleEvent.After semanticAfter = timeline.stream()
                    .filter(CubismOperationLifecycleEvent.After.class::isInstance)
                    .map(CubismOperationLifecycleEvent.After.class::cast)
                    .findFirst()
                    .orElseThrow();
            assertTrue(semanticAfter.confirmed());

            // 2. Vetoed cross-EDT physics write emits zero CubismOperationLifecycleEvent phases.
            vetoNext.set(true);
            timeline.clear();
            final IllegalStateException vetoed =
                    assertThrows(IllegalStateException.class, service::resetCalculationFps);
            assertTrue(vetoed.getMessage().contains("blocked-on-edt"));
            assertEquals(
                    0,
                    timeline.stream()
                            .filter(CubismOperationLifecycleEvent.class::isInstance)
                            .count(),
                    "Cross-EDT vetoed physics write must emit zero CubismOperationLifecycleEvent phases");
        } finally {
            scheduler.shutdown();
        }
    }

    private static void assertConfirmedWrite(
            final List<CubismOperationLifecycleEvent> events,
            final AtomicReference<CountDownLatch> afterLatch,
            final CubismOperation expectedOperation,
            final String expectedSubjectId,
            final Supplier<?> invocation)
            throws InterruptedException {
        events.clear();
        afterLatch.set(new CountDownLatch(1));
        invocation.get();
        assertTrue(afterLatch.get().await(5, TimeUnit.SECONDS), "Expected After for " + expectedSubjectId);
        final List<CubismOperationLifecycleEvent> snapshot = new ArrayList<>(events);
        final CubismOperationLifecycleEvent.Before before = snapshot.stream()
                .filter(CubismOperationLifecycleEvent.Before.class::isInstance)
                .map(CubismOperationLifecycleEvent.Before.class::cast)
                .findFirst()
                .orElseThrow(() -> new AssertionError("Missing Before for " + expectedSubjectId));
        final CubismOperationLifecycleEvent.On on = snapshot.stream()
                .filter(CubismOperationLifecycleEvent.On.class::isInstance)
                .map(CubismOperationLifecycleEvent.On.class::cast)
                .findFirst()
                .orElseThrow(() -> new AssertionError("Missing On for " + expectedSubjectId));
        final CubismOperationLifecycleEvent.After after = snapshot.stream()
                .filter(CubismOperationLifecycleEvent.After.class::isInstance)
                .map(CubismOperationLifecycleEvent.After.class::cast)
                .findFirst()
                .orElseThrow(() -> new AssertionError("Missing After for " + expectedSubjectId));
        assertEquals(expectedOperation, before.operation().operation());
        assertEquals(expectedSubjectId, before.operation().subjectId().orElseThrow());
        assertEquals(expectedOperation, on.operation().operation());
        assertTrue(after.confirmed(), "Expected confirmed=true for " + expectedSubjectId);
    }

    private static void assertUnconfirmedWrite(
            final List<CubismOperationLifecycleEvent> events,
            final AtomicReference<CountDownLatch> afterLatch,
            final CubismOperation expectedOperation,
            final Supplier<?> invocation)
            throws InterruptedException {
        events.clear();
        afterLatch.set(new CountDownLatch(1));
        invocation.get();
        assertTrue(afterLatch.get().await(5, TimeUnit.SECONDS), "Expected After for unconfirmed write");
        assertTrue(
                events.stream().anyMatch(CubismOperationLifecycleEvent.Before.class::isInstance),
                "Expected Before for unconfirmed write");
        assertEquals(
                0,
                events.stream()
                        .filter(CubismOperationLifecycleEvent.On.class::isInstance)
                        .count(),
                "Unconfirmed write must not emit On");
        final CubismOperationLifecycleEvent.After after = events.stream()
                .filter(CubismOperationLifecycleEvent.After.class::isInstance)
                .map(CubismOperationLifecycleEvent.After.class::cast)
                .findFirst()
                .orElseThrow();
        assertEquals(expectedOperation, after.operation().operation());
        assertFalse(after.confirmed(), "Expected confirmed=false");
    }

    private static CubismFacadeImpl buildFacade(
            final EditorObjectLifecycleCoordinator objectLifecycle, final PhysicsSimulatorService physicsDelegate) {
        final CubismEditorBridgePort unavailablePort = CubismEditorBridgePort.unavailable();
        final CubismEditorBridgePort port = (CubismEditorBridgePort) Proxy.newProxyInstance(
                CubismEditorBridgePort.class.getClassLoader(),
                new Class<?>[] {CubismEditorBridgePort.class},
                (proxy, method, args) -> {
                    if ("physicsSimulator".equals(method.getName())) {
                        return physicsDelegate;
                    }
                    return method.invoke(unavailablePort, args);
                });
        final List<PluginPermission> permissions = List.of(
                Stubs.permission(CubismFacadeImpl.MODEL_READ_PERMISSION),
                Stubs.permission(CubismFacadeImpl.MODEL_WRITE_PERMISSION));
        return CubismFacadeImpl.builder(
                        RecordingHostSnapshotSource.builder().hostPresent(true).build(),
                        new CubismPermissionGate("plugin.physics.test", permissions, ignored -> {}, Clock.systemUTC()))
                .editorObjectLifecycle(objectLifecycle)
                .editorBridgeServices(port)
                .build();
    }

    private static class RecordingPhysicsSimulator implements PhysicsSimulatorService {
        boolean confirmOutcomes = true;

        private static final PresetEntry PRESET = new PresetEntry(
                "preset-1", "PresetA", "PresetA", null, PresetKind.INPUT, false, null, null, List.of(), List.of());
        private static final PresetCatalog CATALOG = new PresetCatalog(true, List.of(PRESET), List.of());
        private static final PhysicsSettings SETTINGS = (PhysicsSettings) Proxy.newProxyInstance(
                PhysicsSettings.class.getClassLoader(),
                new Class<?>[] {PhysicsSettings.class},
                (proxy, method, args) -> null);

        @Override
        public PresetCatalog listPresets() {
            return CATALOG;
        }

        @Override
        public PresetEntry createPreset(final CreatePresetRequest request) {
            return PRESET;
        }

        @Override
        public PresetEntry updatePreset(final CreatePresetRequest request) {
            return PRESET;
        }

        @Override
        public PresetEntry renamePreset(final PresetKind kind, final String currentName, final String newName) {
            return PRESET;
        }

        @Override
        public boolean deletePreset(final PresetKind kind, final String name) {
            return confirmOutcomes;
        }

        @Override
        public PresetCatalog importPresetsXml(final byte[] xmlBytes) {
            return CATALOG;
        }

        @Override
        public byte[] exportPresetsXml() {
            return "<presets/>".getBytes(StandardCharsets.UTF_8);
        }

        @Override
        public PresetCatalog resetPresets(final PresetKind kind) {
            return CATALOG;
        }

        @Override
        public PhysicsSettings applyPreset(final ApplyPresetRequest request) {
            return SETTINGS;
        }

        @Override
        public SimulationResult simulate(final SimulationRequest request) {
            return new SimulationResult(confirmOutcomes, 60, 16, List.of());
        }

        @Override
        public TransientSimulationResult simulateTransient(final TransientSimulationRequest request) {
            return buildTransientSimulationResult();
        }

        @Override
        public java.util.concurrent.CompletionStage<TransientSimulationResult> simulateTransientAsync(
                final TransientSimulationRequest request) {
            return java.util.concurrent.CompletableFuture.completedFuture(buildTransientSimulationResult());
        }

        private TransientSimulationResult buildTransientSimulationResult() {
            return new TransientSimulationResult(confirmOutcomes, 60, 16, true, List.of(), List.of(), List.of());
        }

        @Override
        public OutputAdjustmentResult adjustOutputScale(final OutputAdjustmentRequest request) {
            return new OutputAdjustmentResult(confirmOutcomes, request.action(), List.of());
        }

        @Override
        public PhysicsJsonImportResult importPhysicsJson(final byte[] jsonBytes) {
            return new PhysicsJsonImportResult(true, confirmOutcomes, List.of(), Map.of(), 60);
        }

        @Override
        public PhysicsJsonExportResult exportPhysicsJson(final boolean includeFps) {
            return new PhysicsJsonExportResult(true, "{}", List.of());
        }

        @Override
        public int resetCalculationFps() {
            return confirmOutcomes ? 60 : 0;
        }

        @Override
        public List<CursorTrackingBinding> cursorTrackingSettings() {
            return List.of();
        }

        @Override
        public List<CursorTrackingBinding> replaceCursorTrackingSettings(final List<CursorTrackingBinding> bindings) {
            return List.copyOf(bindings);
        }

        @Override
        public void resetParametersToDefault() {}

        @Override
        public int cleanInvalidParameters() {
            return confirmOutcomes ? 2 : 0;
        }

        @Override
        public SimulatorWindowState windowState() {
            return windowState(confirmOutcomes);
        }

        @Override
        public SimulatorWindowState openWindow() {
            return windowState(confirmOutcomes);
        }

        @Override
        public boolean closeWindow() {
            return confirmOutcomes;
        }

        @Override
        public SimulatorWindowState configureWindow(final WindowControlRequest request) {
            return windowState(confirmOutcomes);
        }

        @Override
        public PlaylistCatalog playlists() {
            return new PlaylistCatalog(confirmOutcomes, false, null, null, List.of(), List.of());
        }

        @Override
        public PlaylistCatalog managePlaylists(final PlaylistMutationRequest request) {
            return new PlaylistCatalog(confirmOutcomes, false, null, null, List.of(), List.of());
        }

        @Override
        public RandomPoseCatalog randomPoseConfig() {
            return new RandomPoseCatalog(confirmOutcomes, 0, List.of());
        }

        @Override
        public RandomPoseCatalog updateRandomPoseConfig(final RandomPoseUpdateRequest request) {
            return new RandomPoseCatalog(confirmOutcomes, 0, List.of());
        }

        @Override
        public List<String> executeRandomPose(final Integer presetIndex) {
            return confirmOutcomes ? List.of("ParamAngleX") : List.of();
        }

        private static SimulatorWindowState windowState(final boolean open) {
            return new SimulatorWindowState(
                    open,
                    open,
                    SimulatorTab.PHYSICS,
                    "Group1",
                    true,
                    false,
                    false,
                    false,
                    false,
                    false,
                    false,
                    false,
                    60,
                    1.0F,
                    PreviewMode.values()[0],
                    false,
                    false,
                    false,
                    FadeType.NONE,
                    0,
                    0,
                    null,
                    null);
        }
    }

    private static class VetoGuardedStub extends RecordingPhysicsSimulator
            implements PhysicsSettingsWriteCoordinator.VetoGuardedPhysicsSimulator {

        private final PhysicsSettingsLifecycleEvents physicsEvents;

        private VetoGuardedStub(final PhysicsSettingsLifecycleEvents physicsEvents) {
            this.physicsEvents = physicsEvents;
        }

        @Override
        public PhysicsSettings applyPreset(final ApplyPresetRequest request) {
            return PhysicsWriteCoordinatorLifecycleTest.executeThroughCoordinator(
                    physicsEvents,
                    PhysicsSettingsLifecycleEvent.Operation.APPLY_PRESET,
                    "model-guarded",
                    1,
                    60,
                    () -> super.applyPreset(request));
        }

        @Override
        public TransientSimulationResult simulateTransient(final TransientSimulationRequest request) {
            if (request == null || !request.applyToLiveOutputs()) {
                return super.simulateTransient(request);
            }
            return PhysicsWriteCoordinatorLifecycleTest.executeThroughCoordinator(
                    physicsEvents,
                    PhysicsSettingsLifecycleEvent.Operation.SIMULATE_TRANSIENT,
                    "model-guarded",
                    1,
                    60,
                    () -> super.simulateTransient(request));
        }

        @Override
        public java.util.concurrent.CompletionStage<TransientSimulationResult> simulateTransientAsync(
                final TransientSimulationRequest request) {
            if (request == null || !request.applyToLiveOutputs()) {
                return super.simulateTransientAsync(request);
            }
            return PhysicsWriteCoordinatorLifecycleTest.executeAsyncThroughCoordinator(
                    physicsEvents,
                    PhysicsSettingsLifecycleEvent.Operation.SIMULATE_TRANSIENT,
                    "model-guarded",
                    1,
                    60,
                    () -> super.simulateTransientAsync(request),
                    result -> result != null && result.available());
        }

        @Override
        public OutputAdjustmentResult adjustOutputScale(final OutputAdjustmentRequest request) {
            return PhysicsWriteCoordinatorLifecycleTest.executeThroughCoordinator(
                    physicsEvents,
                    PhysicsSettingsLifecycleEvent.Operation.ADJUST_OUTPUT_SCALE,
                    "model-guarded",
                    1,
                    60,
                    () -> super.adjustOutputScale(request));
        }

        @Override
        public PhysicsJsonImportResult importPhysicsJson(final byte[] jsonBytes) {
            return PhysicsWriteCoordinatorLifecycleTest.executeThroughCoordinator(
                    physicsEvents,
                    PhysicsSettingsLifecycleEvent.Operation.IMPORT_JSON,
                    "model-guarded",
                    2,
                    30,
                    () -> super.importPhysicsJson(jsonBytes));
        }

        @Override
        public int resetCalculationFps() {
            return PhysicsWriteCoordinatorLifecycleTest.executeThroughCoordinator(
                    physicsEvents,
                    PhysicsSettingsLifecycleEvent.Operation.RESET_CALCULATION_FPS,
                    "model-guarded",
                    1,
                    60,
                    super::resetCalculationFps);
        }

        @Override
        public int cleanInvalidParameters() {
            return PhysicsWriteCoordinatorLifecycleTest.executeThroughCoordinator(
                    physicsEvents,
                    PhysicsSettingsLifecycleEvent.Operation.CLEAN_INVALID_PARAMETERS,
                    "model-guarded",
                    1,
                    60,
                    super::cleanInvalidParameters);
        }
    }
}
