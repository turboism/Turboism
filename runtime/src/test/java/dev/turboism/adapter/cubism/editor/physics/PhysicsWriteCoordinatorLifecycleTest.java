package dev.turboism.adapter.cubism.editor.physics;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.editor.physics.simulator.PhysicsSimulatorLifecycleEvents;
import dev.turboism.adapter.cubism.editor.physics.simulator.PhysicsSimulatorWriteCoordinator;
import dev.turboism.core.event.PluginEventBus;
import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.runtime.RuntimeScheduler;
import dev.turboism.permissions.PermissionChecker;
import dev.turboism.sdk.cubism.event.PhysicsSettingsLifecycleEvent;
import dev.turboism.sdk.cubism.modeling.PhysicsSimulatorLifecycleEvent;
import dev.turboism.sdk.cubism.physics.PhysicsSimulatorService;
import dev.turboism.testkit.RuntimeTestKit;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Predicate;
import java.util.function.Supplier;
import org.junit.jupiter.api.Test;

/**
 * Verifies {@link PhysicsSettingsWriteCoordinator}, {@link NativePhysicsSimulatorBridge} session
 * lifecycle binding, JSON target-spec extraction, and unified 4-phase lifecycle & veto semantics
 * across all six {@link PhysicsSettingsLifecycleEvent.Operation} values.
 */
public final class PhysicsWriteCoordinatorLifecycleTest {

    /**
     * Test-only bridge allowing cross-package facade tests to invoke the package-private
     * {@link PhysicsSettingsWriteCoordinator#execute} entry point.
     */
    public static <T> T executeThroughCoordinator(
            final PhysicsSettingsLifecycleEvents lifecycleEvents,
            final PhysicsSettingsLifecycleEvent.Operation operation,
            final String modelIdentity,
            final int groupCount,
            final int settingFps,
            final Supplier<T> action) {
        return PhysicsSettingsWriteCoordinator.execute(
                lifecycleEvents, operation, modelIdentity, groupCount, settingFps, action);
    }

    /**
     * Test-only bridge allowing cross-package facade tests to invoke the package-private
     * {@link PhysicsSettingsWriteCoordinator#executeAsync} entry point.
     */
    public static <T> CompletionStage<T> executeAsyncThroughCoordinator(
            final PhysicsSettingsLifecycleEvents lifecycleEvents,
            final PhysicsSettingsLifecycleEvent.Operation operation,
            final String modelIdentity,
            final int groupCount,
            final int settingFps,
            final Supplier<? extends CompletionStage<T>> action,
            final Predicate<T> reachedResult) {
        return PhysicsSettingsWriteCoordinator.executeAsync(
                lifecycleEvents, operation, modelIdentity, groupCount, settingFps, action, reachedResult);
    }

    /**
     * Test-only bridge allowing cross-package facade tests to invoke the package-private
     * {@link PhysicsSimulatorWriteCoordinator#execute} entry point.
     */
    public static <T> T executeThroughSimulatorCoordinator(
            final PhysicsSimulatorLifecycleEvents lifecycleEvents,
            final PhysicsSimulatorLifecycleEvent.Operation operation,
            final Optional<String> subjectId,
            final Supplier<T> action,
            final Predicate<T> reachedResult) {
        return PhysicsSimulatorWriteCoordinator.execute(lifecycleEvents, operation, subjectId, action, reachedResult);
    }

    /**
     * Test-only bridge allowing cross-package facade tests to invoke the package-private
     * {@link PhysicsSimulatorWriteCoordinator#executeVoid} entry point.
     */
    public static void executeVoidThroughSimulatorCoordinator(
            final PhysicsSimulatorLifecycleEvents lifecycleEvents,
            final PhysicsSimulatorLifecycleEvent.Operation operation,
            final Optional<String> subjectId,
            final Runnable action) {
        PhysicsSimulatorWriteCoordinator.executeVoid(lifecycleEvents, operation, subjectId, action);
    }

    @Test
    void operationEnumPreservesReplaceOrdinalAndCoversAllEightWritePaths() {
        final PhysicsSettingsLifecycleEvent.Operation[] values = PhysicsSettingsLifecycleEvent.Operation.values();
        assertEquals(8, values.length);
        assertEquals(0, PhysicsSettingsLifecycleEvent.Operation.REPLACE.ordinal());
        assertEquals(PhysicsSettingsLifecycleEvent.Operation.APPLY_PRESET, values[1]);
        assertEquals(PhysicsSettingsLifecycleEvent.Operation.ADJUST_OUTPUT_SCALE, values[2]);
        assertEquals(PhysicsSettingsLifecycleEvent.Operation.IMPORT_JSON, values[3]);
        assertEquals(PhysicsSettingsLifecycleEvent.Operation.RESET_CALCULATION_FPS, values[4]);
        assertEquals(PhysicsSettingsLifecycleEvent.Operation.CLEAN_INVALID_PARAMETERS, values[5]);
        assertEquals(PhysicsSettingsLifecycleEvent.Operation.SIMULATE_TRANSIENT, values[6]);
        assertEquals(PhysicsSettingsLifecycleEvent.Operation.SIMULATE, values[7]);
    }

    @Test
    void simulatorCoordinatorEmitsFourPhasesHonorsVetoUnconfirmedAndWorksWithoutActiveModel() throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            final RuntimeEventBroker.Owner owner = broker.admit("test.physics.simulator.coordinator");
            owner.activate();
            final PluginEventBus bus = new PluginEventBus(broker, owner.key(), PermissionChecker.allowAll());

            final PhysicsSimulatorLifecycleEvents events = new PhysicsSimulatorLifecycleEvents();
            events.attachEventBroker(broker);

            final List<PhysicsSimulatorLifecycleEvent> recorded = new CopyOnWriteArrayList<>();
            final AtomicBoolean vetoNext = new AtomicBoolean(false);
            final AtomicReference<CountDownLatch> afterLatch = new AtomicReference<>(new CountDownLatch(1));

            bus.subscribe(PhysicsSimulatorLifecycleEvent.BeforeVeto.class, event -> {
                recorded.add(event);
                if (vetoNext.get()) {
                    event.cancel("sim-vetoed-" + event.operation().name());
                }
            });
            bus.subscribe(PhysicsSimulatorLifecycleEvent.Before.class, recorded::add);
            bus.subscribe(PhysicsSimulatorLifecycleEvent.On.class, recorded::add);
            bus.subscribe(PhysicsSimulatorLifecycleEvent.After.class, event -> {
                recorded.add(event);
                afterLatch.get().countDown();
            });

            // Disconnect active model identity to verify global preset/simulator operations do not require one.
            NativePhysicsSimulatorBridge.disconnectLifecycleEvents();

            final PhysicsSimulatorLifecycleEvent.Operation[] ops = PhysicsSimulatorLifecycleEvent.Operation.values();
            assertEquals(14, ops.length);
            for (final PhysicsSimulatorLifecycleEvent.Operation op : ops) {
                final Optional<String> subject = Optional.of("subject-" + op.name());

                // 1. Vetoed path: mutation never executes, zero Before/On/After.
                vetoNext.set(true);
                recorded.clear();
                final AtomicInteger mutations = new AtomicInteger();
                final IllegalStateException vetoed = assertThrows(
                        IllegalStateException.class,
                        () -> PhysicsSimulatorWriteCoordinator.execute(events, op, subject, () -> {
                            mutations.incrementAndGet();
                            return "should-not-run";
                        }));
                assertTrue(vetoed.getMessage().contains("sim-vetoed-" + op.name()));
                assertEquals(0, mutations.get(), "Vetoed operation must never run mutation for " + op);
                assertEquals(1, recorded.size(), "Only BeforeVeto may fire when cancelled for " + op);
                final PhysicsSimulatorLifecycleEvent.BeforeVeto vetoEvent =
                        (PhysicsSimulatorLifecycleEvent.BeforeVeto) recorded.get(0);
                assertEquals(op, vetoEvent.operation());
                assertEquals(subject, vetoEvent.subjectId());

                // 2. Admitted success path: BeforeVeto -> Before -> On -> After(succeeded=true).
                vetoNext.set(false);
                recorded.clear();
                afterLatch.set(new CountDownLatch(1));
                final String result = PhysicsSimulatorWriteCoordinator.execute(events, op, subject, () -> {
                    mutations.incrementAndGet();
                    return "ok-" + op.name();
                });
                assertEquals("ok-" + op.name(), result);
                assertEquals(1, mutations.get());
                assertTrue(afterLatch.get().await(5, TimeUnit.SECONDS), "Expected After for " + op);
                assertEquals(
                        1,
                        recorded.stream()
                                .filter(PhysicsSimulatorLifecycleEvent.BeforeVeto.class::isInstance)
                                .count());
                assertEquals(
                        1,
                        recorded.stream()
                                .filter(PhysicsSimulatorLifecycleEvent.Before.class::isInstance)
                                .count());
                assertEquals(
                        1,
                        recorded.stream()
                                .filter(PhysicsSimulatorLifecycleEvent.On.class::isInstance)
                                .count());
                final PhysicsSimulatorLifecycleEvent.After after = recorded.stream()
                        .filter(PhysicsSimulatorLifecycleEvent.After.class::isInstance)
                        .map(PhysicsSimulatorLifecycleEvent.After.class::cast)
                        .findFirst()
                        .orElseThrow();
                assertTrue(after.succeeded(), "Expected succeeded=true for " + op);
                assertEquals(op, after.operation());
                assertEquals(subject, after.subjectId());

                // 3. Unconfirmed outcome: BeforeVeto -> Before -> After(succeeded=false), zero On.
                recorded.clear();
                afterLatch.set(new CountDownLatch(1));
                final String unconfirmed = PhysicsSimulatorWriteCoordinator.execute(
                        events, op, subject, () -> "noop", value -> false);
                assertEquals("noop", unconfirmed);
                assertTrue(afterLatch.get().await(5, TimeUnit.SECONDS), "Expected After for unconfirmed " + op);
                assertEquals(
                        0,
                        recorded.stream()
                                .filter(PhysicsSimulatorLifecycleEvent.On.class::isInstance)
                                .count(),
                        "Unconfirmed operation must emit zero On for " + op);
                final PhysicsSimulatorLifecycleEvent.After unconfirmedAfter = recorded.stream()
                        .filter(PhysicsSimulatorLifecycleEvent.After.class::isInstance)
                        .map(PhysicsSimulatorLifecycleEvent.After.class::cast)
                        .findFirst()
                        .orElseThrow();
                assertFalse(unconfirmedAfter.succeeded(), "Expected succeeded=false for unconfirmed " + op);

                // 4. Failure path: BeforeVeto -> Before -> After(succeeded=false), zero On.
                recorded.clear();
                afterLatch.set(new CountDownLatch(1));
                assertThrows(
                        IllegalStateException.class,
                        () -> PhysicsSimulatorWriteCoordinator.execute(events, op, subject, () -> {
                            throw new IllegalStateException("sim-boom-" + op.name());
                        }));
                assertTrue(afterLatch.get().await(5, TimeUnit.SECONDS), "Expected failure After for " + op);
                assertEquals(
                        0,
                        recorded.stream()
                                .filter(PhysicsSimulatorLifecycleEvent.On.class::isInstance)
                                .count());
                final PhysicsSimulatorLifecycleEvent.After failedAfter = recorded.stream()
                        .filter(PhysicsSimulatorLifecycleEvent.After.class::isInstance)
                        .map(PhysicsSimulatorLifecycleEvent.After.class::cast)
                        .findFirst()
                        .orElseThrow();
                assertFalse(failedAfter.succeeded());
            }
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void bridgeLifecycleBindingResolvesModelIdentityAndClearsOnDisconnect() {
        final PhysicsSettingsLifecycleEvents events = new PhysicsSettingsLifecycleEvents();
        final PhysicsSimulatorLifecycleEvents simulatorEvents = new PhysicsSimulatorLifecycleEvents();
        try {
            NativePhysicsSimulatorBridge.disconnectLifecycleEvents();
            assertNull(NativePhysicsSimulatorBridge.lifecycleEvents());
            assertNull(NativePhysicsSimulatorBridge.simulatorLifecycleEvents());
            assertEquals("active-model", NativePhysicsSimulatorBridge.resolveModelIdentity());

            NativePhysicsSimulatorBridge.connectLifecycleEvents(events, simulatorEvents, () -> "model-live-42");
            assertSame(events, NativePhysicsSimulatorBridge.lifecycleEvents());
            assertSame(simulatorEvents, NativePhysicsSimulatorBridge.simulatorLifecycleEvents());
            assertEquals("model-live-42", NativePhysicsSimulatorBridge.resolveModelIdentity());

            NativePhysicsSimulatorBridge.connectLifecycleEvents(events, () -> "   ");
            assertEquals("active-model", NativePhysicsSimulatorBridge.resolveModelIdentity());

            NativePhysicsSimulatorBridge.connectLifecycleEvents(events, () -> {
                throw new IllegalStateException("detached");
            });
            assertEquals("active-model", NativePhysicsSimulatorBridge.resolveModelIdentity());

            NativePhysicsSimulatorBridge.disconnectAuthoringRuntime();
            assertNull(NativePhysicsSimulatorBridge.lifecycleEvents());
            assertNull(NativePhysicsSimulatorBridge.simulatorLifecycleEvents());
            assertEquals("active-model", NativePhysicsSimulatorBridge.resolveModelIdentity());
        } finally {
            NativePhysicsSimulatorBridge.disconnectLifecycleEvents();
        }
    }

    @Test
    void coordinatorEmitsFourPhasesOnSuccessAndHonorsBeforeVetoAcrossAllSixOperations() throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            final RuntimeEventBroker.Owner owner = broker.admit("test.physics.write.coordinator");
            owner.activate();
            final PluginEventBus bus = new PluginEventBus(broker, owner.key(), PermissionChecker.allowAll());

            final PhysicsSettingsLifecycleEvents events = new PhysicsSettingsLifecycleEvents();
            events.attachEventBroker(broker);

            final List<PhysicsSettingsLifecycleEvent> recorded = new CopyOnWriteArrayList<>();
            final AtomicBoolean vetoNext = new AtomicBoolean(false);
            final AtomicReference<CountDownLatch> afterLatch = new AtomicReference<>(new CountDownLatch(1));

            bus.subscribe(PhysicsSettingsLifecycleEvent.BeforeVeto.class, event -> {
                recorded.add(event);
                if (vetoNext.get()) {
                    event.cancel("vetoed-" + event.operation().name());
                }
            });
            bus.subscribe(PhysicsSettingsLifecycleEvent.Before.class, recorded::add);
            bus.subscribe(PhysicsSettingsLifecycleEvent.On.class, recorded::add);
            bus.subscribe(PhysicsSettingsLifecycleEvent.After.class, event -> {
                recorded.add(event);
                afterLatch.get().countDown();
            });

            for (final PhysicsSettingsLifecycleEvent.Operation op : PhysicsSettingsLifecycleEvent.Operation.values()) {
                final int expectedGroups = op.ordinal() + 1;
                final int expectedFps = 30 + op.ordinal() * 10;

                // 1. Vetoed path: mutation never executes, zero Before/On/After.
                vetoNext.set(true);
                recorded.clear();
                final AtomicInteger mutations = new AtomicInteger();
                final IllegalStateException vetoed = assertThrows(
                        IllegalStateException.class,
                        () -> PhysicsSettingsWriteCoordinator.execute(
                                events, op, "model-42", expectedGroups, expectedFps, () -> {
                                    mutations.incrementAndGet();
                                    return "should-not-run";
                                }));
                assertTrue(vetoed.getMessage().contains("vetoed-" + op.name()));
                assertEquals(0, mutations.get(), "Vetoed operation must never run mutation for " + op);
                assertEquals(1, recorded.size(), "Only BeforeVeto may fire when cancelled for " + op);
                final PhysicsSettingsLifecycleEvent.BeforeVeto vetoEvent =
                        (PhysicsSettingsLifecycleEvent.BeforeVeto) recorded.get(0);
                assertEquals(op, vetoEvent.operation());
                assertEquals("model-42", vetoEvent.modelIdentity());
                assertEquals(expectedGroups, vetoEvent.groupCount());
                assertEquals(expectedFps, vetoEvent.settingFps());

                // 2. Admitted success path: BeforeVeto -> Before -> On -> After(succeeded=true).
                vetoNext.set(false);
                recorded.clear();
                afterLatch.set(new CountDownLatch(1));
                final String result = PhysicsSettingsWriteCoordinator.execute(
                        events, op, "model-42", expectedGroups, expectedFps, () -> {
                            mutations.incrementAndGet();
                            return "ok-" + op.name();
                        });
                assertEquals("ok-" + op.name(), result);
                assertEquals(1, mutations.get());
                assertTrue(afterLatch.get().await(5, TimeUnit.SECONDS), "Expected After for " + op);

                final List<PhysicsSettingsLifecycleEvent> snapshot = new ArrayList<>(recorded);
                assertEquals(
                        1,
                        snapshot.stream()
                                .filter(PhysicsSettingsLifecycleEvent.BeforeVeto.class::isInstance)
                                .count());
                assertEquals(
                        1,
                        snapshot.stream()
                                .filter(PhysicsSettingsLifecycleEvent.Before.class::isInstance)
                                .count());
                assertEquals(
                        1,
                        snapshot.stream()
                                .filter(PhysicsSettingsLifecycleEvent.On.class::isInstance)
                                .count());
                final PhysicsSettingsLifecycleEvent.After after = snapshot.stream()
                        .filter(PhysicsSettingsLifecycleEvent.After.class::isInstance)
                        .map(PhysicsSettingsLifecycleEvent.After.class::cast)
                        .findFirst()
                        .orElseThrow();
                assertTrue(after.succeeded(), "Expected succeeded=true for " + op);
                assertEquals(op, after.operation());
                assertEquals("model-42", after.modelIdentity());
                assertEquals(expectedGroups, after.groupCount());
                assertEquals(expectedFps, after.settingFps());

                // 3. Admitted failure path: BeforeVeto -> Before -> After(succeeded=false), zero On.
                recorded.clear();
                afterLatch.set(new CountDownLatch(1));
                assertThrows(
                        IllegalStateException.class,
                        () -> PhysicsSettingsWriteCoordinator.execute(
                                events, op, "model-42", expectedGroups, expectedFps, () -> {
                                    throw new IllegalStateException("boom-" + op.name());
                                }));
                assertTrue(afterLatch.get().await(5, TimeUnit.SECONDS), "Expected failure After for " + op);
                assertEquals(
                        0,
                        recorded.stream()
                                .filter(PhysicsSettingsLifecycleEvent.On.class::isInstance)
                                .count(),
                        "Failed write must emit zero On for " + op);
                final PhysicsSettingsLifecycleEvent.After failedAfter = recorded.stream()
                        .filter(PhysicsSettingsLifecycleEvent.After.class::isInstance)
                        .map(PhysicsSettingsLifecycleEvent.After.class::cast)
                        .findFirst()
                        .orElseThrow();
                assertFalse(failedAfter.succeeded(), "Expected succeeded=false for " + op);
                assertEquals(op, failedAfter.operation());
            }
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void extractJsonTargetSpecReadsPhysicsSettingsCountAndMetaFpsWithSafeFallback() {
        final byte[] validJson = """
                {
                  "Version": 3,
                  "Meta": { "Fps": 30 },
                  "PhysicsSettings": [
                    { "Id": "PhysicsSetting1" },
                    { "Id": "PhysicsSetting2" },
                    { "Id": "PhysicsSetting3" }
                  ]
                }
                """.getBytes(StandardCharsets.UTF_8);
        final int[] parsed = NativePhysicsSimulationEngine.extractJsonTargetSpec(validJson, 1, 60);
        assertEquals(3, parsed[0], "groupCount must reflect PhysicsSettings array length");
        assertEquals(30, parsed[1], "settingFps must reflect Meta.Fps");

        final byte[] invalidJson = "not-valid-json".getBytes(StandardCharsets.UTF_8);
        final int[] fallback = NativePhysicsSimulationEngine.extractJsonTargetSpec(invalidJson, 2, 60);
        assertEquals(2, fallback[0], "malformed JSON falls back to current groupCount");
        assertEquals(60, fallback[1], "malformed JSON falls back to current settingFps");
    }

    @Test
    void settingsBackupCapturesRestoresAndVerifiesSettingsSetState() {
        final StubSettingsSet settingsSet =
                new StubSettingsSet(60, new ArrayList<>(List.of("group-A", "group-B")), "gravity-0", "wind-0");
        final StubModelSource modelSource = new StubModelSource();
        final NativePhysicsSimulatorBridge.HostContext context = new NativePhysicsSimulatorBridge.HostContext(
                getClass().getClassLoader(), null, null, null, null, modelSource, settingsSet, null);

        final PhysicsSettingsWriteCoordinator.SettingsBackup backup =
                PhysicsSettingsWriteCoordinator.captureSettingsBackup(settingsSet);
        assertTrue(PhysicsSettingsWriteCoordinator.verifySettingsBackup(settingsSet, backup));

        // Mutate settingsSet as if a write partially succeeded and then failed (including gravity and wind).
        settingsSet.setSettingFPS(30);
        settingsSet.clearSource();
        settingsSet.add("group-X", 0);
        settingsSet.setGravity("gravity-mutated");
        settingsSet.setWind("wind-mutated");
        assertFalse(PhysicsSettingsWriteCoordinator.verifySettingsBackup(settingsSet, backup));

        // Restore via coordinator helper and verify state & refresh hooks.
        PhysicsSettingsWriteCoordinator.restoreSettingsBackup(context, backup);
        assertTrue(PhysicsSettingsWriteCoordinator.verifySettingsBackup(settingsSet, backup));
        assertEquals(60, settingsSet.getSettingFPS());
        assertEquals(List.of("group-A", "group-B"), settingsSet.getSources());
        assertEquals("gravity-0", settingsSet.getGravity());
        assertEquals("wind-0", settingsSet.getWind());
        assertEquals(1, settingsSet.setupCalls.get(), "restore must invoke setup(source)");
        assertEquals(1, modelSource.updateCalls.get(), "restore must invoke updateModelInstances()");

        // Verify gravity-only and wind-only drift are both detected.
        settingsSet.setGravity("gravity-drift");
        assertFalse(PhysicsSettingsWriteCoordinator.verifySettingsBackup(settingsSet, backup));
        settingsSet.setGravity("gravity-0");
        settingsSet.setWind("wind-drift");
        assertFalse(PhysicsSettingsWriteCoordinator.verifySettingsBackup(settingsSet, backup));
    }

    @Test
    void settingsBackupRestoresExplicitNullGravityAndWind() {
        final StubSettingsSet settingsSet = new StubSettingsSet(60, new ArrayList<>(List.of("group-A")), null, null);
        final StubModelSource modelSource = new StubModelSource();
        final NativePhysicsSimulatorBridge.HostContext context = new NativePhysicsSimulatorBridge.HostContext(
                getClass().getClassLoader(), null, null, null, null, modelSource, settingsSet, null);

        final PhysicsSettingsWriteCoordinator.SettingsBackup backup =
                PhysicsSettingsWriteCoordinator.captureSettingsBackup(settingsSet);
        assertTrue(PhysicsSettingsWriteCoordinator.verifySettingsBackup(settingsSet, backup));

        settingsSet.setGravity("non-null-gravity");
        settingsSet.setWind("non-null-wind");
        assertFalse(PhysicsSettingsWriteCoordinator.verifySettingsBackup(settingsSet, backup));

        PhysicsSettingsWriteCoordinator.restoreSettingsBackup(context, backup);
        assertNull(settingsSet.getGravity(), "restore must explicitly clear gravity back to null");
        assertNull(settingsSet.getWind(), "restore must explicitly clear wind back to null");
        assertTrue(PhysicsSettingsWriteCoordinator.verifySettingsBackup(settingsSet, backup));
    }

    @Test
    void negativeGroupCountOrSettingFpsRejectedBeforeBeforeVeto() throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            final RuntimeEventBroker.Owner owner = broker.admit("test.physics.write.negative");
            owner.activate();
            final PluginEventBus bus = new PluginEventBus(broker, owner.key(), PermissionChecker.allowAll());

            final PhysicsSettingsLifecycleEvents events = new PhysicsSettingsLifecycleEvents();
            events.attachEventBroker(broker);

            final List<PhysicsSettingsLifecycleEvent> recorded = new CopyOnWriteArrayList<>();
            bus.subscribe(PhysicsSettingsLifecycleEvent.BeforeVeto.class, recorded::add);
            bus.subscribe(PhysicsSettingsLifecycleEvent.Before.class, recorded::add);

            final AtomicInteger runs = new AtomicInteger();
            assertThrows(
                    IllegalArgumentException.class,
                    () -> PhysicsSettingsWriteCoordinator.execute(
                            events,
                            PhysicsSettingsLifecycleEvent.Operation.RESET_CALCULATION_FPS,
                            "model-1",
                            -1,
                            60,
                            runs::incrementAndGet));
            assertThrows(
                    IllegalArgumentException.class,
                    () -> PhysicsSettingsWriteCoordinator.execute(
                            events,
                            PhysicsSettingsLifecycleEvent.Operation.RESET_CALCULATION_FPS,
                            "model-1",
                            1,
                            -5,
                            runs::incrementAndGet));
            assertEquals(0, runs.get(), "Mutation must not execute for negative counts or fps");
            assertTrue(recorded.isEmpty(), "Negative counts or fps must be rejected before emitting BeforeVeto");
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void unreachedOutcomeEmitsBeforeAndAfterUnconfirmedWithoutOn() throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            final RuntimeEventBroker.Owner owner = broker.admit("test.physics.write.noop");
            owner.activate();
            final PluginEventBus bus = new PluginEventBus(broker, owner.key(), PermissionChecker.allowAll());

            final PhysicsSettingsLifecycleEvents events = new PhysicsSettingsLifecycleEvents();
            events.attachEventBroker(broker);

            final List<PhysicsSettingsLifecycleEvent> recorded = new CopyOnWriteArrayList<>();
            final AtomicReference<CountDownLatch> afterLatch = new AtomicReference<>(new CountDownLatch(1));
            bus.subscribe(PhysicsSettingsLifecycleEvent.BeforeVeto.class, recorded::add);
            bus.subscribe(PhysicsSettingsLifecycleEvent.Before.class, recorded::add);
            bus.subscribe(PhysicsSettingsLifecycleEvent.On.class, recorded::add);
            bus.subscribe(PhysicsSettingsLifecycleEvent.After.class, event -> {
                recorded.add(event);
                afterLatch.get().countDown();
            });

            final int cleaned = PhysicsSettingsWriteCoordinator.execute(
                    events,
                    PhysicsSettingsLifecycleEvent.Operation.CLEAN_INVALID_PARAMETERS,
                    "model-noop",
                    2,
                    60,
                    () -> 0,
                    removed -> removed > 0);
            assertEquals(0, cleaned);
            assertTrue(afterLatch.get().await(5, TimeUnit.SECONDS), "Expected After for unreached outcome");
            assertEquals(
                    1,
                    recorded.stream()
                            .filter(PhysicsSettingsLifecycleEvent.BeforeVeto.class::isInstance)
                            .count());
            assertEquals(
                    1,
                    recorded.stream()
                            .filter(PhysicsSettingsLifecycleEvent.Before.class::isInstance)
                            .count());
            assertEquals(
                    0,
                    recorded.stream()
                            .filter(PhysicsSettingsLifecycleEvent.On.class::isInstance)
                            .count(),
                    "No-op or unreached write must emit zero On events");
            final PhysicsSettingsLifecycleEvent.After after = recorded.stream()
                    .filter(PhysicsSettingsLifecycleEvent.After.class::isInstance)
                    .map(PhysicsSettingsLifecycleEvent.After.class::cast)
                    .findFirst()
                    .orElseThrow();
            assertFalse(after.succeeded(), "Unreached write must emit After(succeeded=false)");
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void groupBackupDeepSnapshotsInputsAndVerticesAndDetectsInPlaceMutation() {
        final StubInput input = new StubInput(
                new StubGuid("guid-param-1"), StubInputType.X, 60.0F, false, 1.5F, new StubVector2(2.0F, 3.0F));
        final StubVertex vertex = new StubVertex(new StubVector2(0.0F, 10.0F), 0.85F, 0.9F, 1.2F, 8.0F);
        final StubPhysicsGroup group = new StubPhysicsGroup(
                new StubId("Group1"),
                new ArrayList<>(List.of(input)),
                new ArrayList<>(List.of(vertex)),
                -10.0F,
                0.0F,
                10.0F,
                -30.0F,
                0.0F,
                30.0F);

        final NativePhysicsPresetStore.GroupBackup backup = NativePhysicsPresetStore.captureGroupBackup(group);
        assertTrue(NativePhysicsPresetStore.verifyGroupBackup(group, backup));

        // Mutate the live input and vertex instances IN-PLACE (keeping list sizes identical).
        input.setWeight(99.0F);
        input.setReverse(true);
        vertex.setMobility(0.1F);
        vertex.setRadius(42.0F);
        assertFalse(
                NativePhysicsPresetStore.verifyGroupBackup(group, backup),
                "In-place mutation of live input/vertex fields must fail backup verification");

        // Restore must rebuild fresh instances with original snapshot values.
        final NativePhysicsSimulatorBridge.HostContext restoreContext = new NativePhysicsSimulatorBridge.HostContext(
                getClass().getClassLoader(), null, null, null, null, null, null, null);
        NativePhysicsPresetStore.restoreGroupBackup(restoreContext, group, backup);
        assertTrue(NativePhysicsPresetStore.verifyGroupBackup(group, backup));
        final StubInput restoredInput = (StubInput) group.getInputs().get(0);
        final StubVertex restoredVertex = (StubVertex) group.getVertices().get(0);
        assertNotSame(input, restoredInput, "Restore should construct fresh input instances from snapshot");
        assertNotSame(vertex, restoredVertex, "Restore should construct fresh vertex instances from snapshot");
        assertEquals(60.0F, restoredInput.getWeight());
        assertFalse(restoredInput.isReverse());
        assertEquals(0.85F, restoredVertex.getMobility());
        assertEquals(8.0F, restoredVertex.getRadius());
        assertEquals(1, group.updateCalls.get());
    }

    @Test
    void verifyPresetEntriesAppliedChecksNormalizedRangesInputsAndPendulumVertices() {
        final StubParameter param = new StubParameter(new StubGuid("guid-angle-x"), new StubId("ParamAngleX"));
        final StubParameterSet parameterSet = new StubParameterSet(List.of(param));
        final StubInput input = new StubInput(
                new StubGuid("guid-angle-x"), StubInputType.X, 60.0F, false, 1.0F, new StubVector2(1.0F, 1.0F));
        final StubVertex vertex = new StubVertex(new StubVector2(0.0F, 10.0F), 0.9F, 0.85F, 1.1F, 12.0F);
        final StubPhysicsGroup group = new StubPhysicsGroup(
                new StubId("Group1"),
                new ArrayList<>(List.of(input)),
                new ArrayList<>(List.of(vertex)),
                -10.0F,
                0.0F,
                10.0F,
                -30.0F,
                0.0F,
                30.0F);
        final StubSettingsSet settingsSet = new StubSettingsSet(60, new ArrayList<>(List.of(group)), null, null);
        final NativePhysicsSimulatorBridge.HostContext context = new NativePhysicsSimulatorBridge.HostContext(
                getClass().getClassLoader(), null, null, null, null, null, settingsSet, parameterSet);

        final PhysicsSimulatorService.PresetEntry matchingInput = new PhysicsSimulatorService.PresetEntry(
                "in-1",
                "InputMatch",
                "InputMatch",
                null,
                PhysicsSimulatorService.PresetKind.INPUT,
                false,
                new PhysicsSimulatorService.NormalizationRange(-10.0F, 0.0F, 10.0F),
                new PhysicsSimulatorService.NormalizationRange(-30.0F, 0.0F, 30.0F),
                List.of(new PhysicsSimulatorService.InputPresetEntry("ParamAngleX", "X", 60.0F, false)),
                List.of());
        final PhysicsSimulatorService.PresetEntry matchingPendulum = new PhysicsSimulatorService.PresetEntry(
                "pen-1",
                "PendulumMatch",
                "PendulumMatch",
                null,
                PhysicsSimulatorService.PresetKind.PHYSICS_MODEL,
                false,
                null,
                null,
                List.of(),
                List.of(new PhysicsSimulatorService.PendulumPresetVertex(0, 0.0F, 10.0F, 0.9F, 0.85F, 1.1F, 12.0F)));

        assertTrue(NativePhysicsPresetStore.verifyPresetEntriesApplied(
                context, settingsSet, "Group1", matchingInput, matchingPendulum));

        // Existing group with mismatched input weight or pendulum length must fail verification.
        input.setWeight(25.0F);
        assertFalse(NativePhysicsPresetStore.verifyPresetEntriesApplied(
                context, settingsSet, "Group1", matchingInput, matchingPendulum));
        input.setWeight(60.0F);
        vertex.setRadius(99.0F);
        assertFalse(NativePhysicsPresetStore.verifyPresetEntriesApplied(
                context, settingsSet, "Group1", matchingInput, matchingPendulum));
    }

    @Test
    void revalidateTargetModelFailsClosedOnModelSettingsIdentityOrGuardDrift() {
        final Object modelA = new Object();
        final Object modelB = new Object();
        final StubSettingsSet settingsA = new StubSettingsSet(60, new ArrayList<>(), null, null);
        final StubSettingsSet settingsB = new StubSettingsSet(60, new ArrayList<>(), null, null);
        final AtomicBoolean guardHealthy = new AtomicBoolean(true);
        final dev.turboism.adapter.cubism.editor.host.EditorModelGuard modelGuard =
                (expectedIdentity, expectedModel) -> {
                    if (!guardHealthy.get()) {
                        throw new IllegalStateException("model-closed");
                    }
                };

        final NativePhysicsSimulatorBridge.HostContext contextA = new NativePhysicsSimulatorBridge.HostContext(
                getClass().getClassLoader(), null, null, null, modelA, null, settingsA, null);
        final PhysicsSettingsWriteCoordinator.TargetSnapshot snapshot =
                new PhysicsSettingsWriteCoordinator.TargetSnapshot("model-A", modelA, settingsA, 0, 60);

        try {
            NativePhysicsSimulatorBridge.connectLifecycleEvents(new PhysicsSettingsLifecycleEvents(), () -> "model-A");
            PhysicsSettingsWriteCoordinator.revalidateTargetModel(modelGuard, snapshot, contextA);

            // Model reference changed.
            final NativePhysicsSimulatorBridge.HostContext differentModel =
                    new NativePhysicsSimulatorBridge.HostContext(
                            getClass().getClassLoader(), null, null, null, modelB, null, settingsA, null);
            assertThrows(
                    IllegalStateException.class,
                    () -> PhysicsSettingsWriteCoordinator.revalidateTargetModel(modelGuard, snapshot, differentModel));

            // SettingsSet reference changed.
            final NativePhysicsSimulatorBridge.HostContext differentSettings =
                    new NativePhysicsSimulatorBridge.HostContext(
                            getClass().getClassLoader(), null, null, null, modelA, null, settingsB, null);
            assertThrows(
                    IllegalStateException.class,
                    () -> PhysicsSettingsWriteCoordinator.revalidateTargetModel(
                            modelGuard, snapshot, differentSettings));

            // Model identity changed.
            NativePhysicsSimulatorBridge.connectLifecycleEvents(new PhysicsSettingsLifecycleEvents(), () -> "model-B");
            assertThrows(
                    IllegalStateException.class,
                    () -> PhysicsSettingsWriteCoordinator.revalidateTargetModel(modelGuard, snapshot, contextA));

            // Guard fails closed.
            NativePhysicsSimulatorBridge.connectLifecycleEvents(new PhysicsSettingsLifecycleEvents(), () -> "model-A");
            guardHealthy.set(false);
            assertThrows(
                    IllegalStateException.class,
                    () -> PhysicsSettingsWriteCoordinator.revalidateTargetModel(modelGuard, snapshot, contextA));
        } finally {
            NativePhysicsSimulatorBridge.disconnectLifecycleEvents();
        }
    }

    public static final class StubSettingsSet {
        private int settingFps;
        private final List<Object> sources;
        private Object gravity;
        private Object wind;
        final AtomicInteger setupCalls = new AtomicInteger();

        StubSettingsSet(final int settingFps, final List<Object> sources, final Object gravity, final Object wind) {
            this.settingFps = settingFps;
            this.sources = sources;
            this.gravity = gravity;
            this.wind = wind;
        }

        public int getSettingFPS() {
            return settingFps;
        }

        public void setSettingFPS(final int fps) {
            this.settingFps = fps;
        }

        public List<Object> getSources() {
            return sources;
        }

        public void clearSource() {
            sources.clear();
        }

        public void add(final Object source, final int index) {
            sources.add(index, source);
        }

        public Object getGravity() {
            return gravity;
        }

        public void setGravity(final Object gravity) {
            this.gravity = gravity;
        }

        public Object getWind() {
            return wind;
        }

        public void setWind(final Object wind) {
            this.wind = wind;
        }

        public void setup(final Object modelSource) {
            setupCalls.incrementAndGet();
        }
    }

    public static final class StubModelSource {
        final AtomicInteger updateCalls = new AtomicInteger();

        public void updateModelInstances() {
            updateCalls.incrementAndGet();
        }
    }

    public enum StubInputType {
        X,
        Y,
        Angle
    }

    public static final class StubGuid {
        private final String value;

        public StubGuid(final String value) {
            this.value = value;
        }

        public String getValue() {
            return value;
        }

        public String getUuidString() {
            return value;
        }
    }

    public static final class StubId {
        private final String value;

        public StubId(final String value) {
            this.value = value;
        }

        public String getIdString() {
            return value;
        }
    }

    public static final class StubVector2 {
        private final float x;
        private final float y;

        public StubVector2(final float x, final float y) {
            this.x = x;
            this.y = y;
        }

        public float getX() {
            return x;
        }

        public float getY() {
            return y;
        }
    }

    public static final class StubParameter {
        private final StubGuid guid;
        private final StubId id;

        public StubParameter(final StubGuid guid, final StubId id) {
            this.guid = guid;
            this.id = id;
        }

        public StubGuid getGuid() {
            return guid;
        }

        public StubId getId() {
            return id;
        }
    }

    public static final class StubParameterSet {
        private final List<StubParameter> parameters;

        public StubParameterSet(final List<StubParameter> parameters) {
            this.parameters = parameters;
        }

        public List<StubParameter> getParameters() {
            return parameters;
        }
    }

    public static final class StubInput {
        private StubGuid source;
        private StubInputType type;
        private float weight;
        private boolean reverse;
        private float angleScale;
        private StubVector2 translationScale;

        public StubInput() {}

        public StubInput(
                final StubGuid source,
                final StubInputType type,
                final float weight,
                final boolean reverse,
                final float angleScale,
                final StubVector2 translationScale) {
            this.source = source;
            this.type = type;
            this.weight = weight;
            this.reverse = reverse;
            this.angleScale = angleScale;
            this.translationScale = translationScale;
        }

        public StubGuid getSource() {
            return source;
        }

        public void setSource(final StubGuid source) {
            this.source = source;
        }

        public StubInputType getType() {
            return type;
        }

        public void setType(final StubInputType type) {
            this.type = type;
        }

        public float getWeight() {
            return weight;
        }

        public void setWeight(final float weight) {
            this.weight = weight;
        }

        public boolean isReverse() {
            return reverse;
        }

        public void setReverse(final boolean reverse) {
            this.reverse = reverse;
        }

        public float getAngleScale() {
            return angleScale;
        }

        public void setAngleScale(final float angleScale) {
            this.angleScale = angleScale;
        }

        public StubVector2 getTranslationScale() {
            return translationScale;
        }

        public void setTranslationScale(final StubVector2 translationScale) {
            this.translationScale = translationScale;
        }
    }

    public static final class StubVertex {
        private StubVector2 position;
        private float mobility;
        private float delay;
        private float acceleration;
        private float radius;

        public StubVertex() {}

        public StubVertex(
                final StubVector2 position,
                final float mobility,
                final float delay,
                final float acceleration,
                final float radius) {
            this.position = position;
            this.mobility = mobility;
            this.delay = delay;
            this.acceleration = acceleration;
            this.radius = radius;
        }

        public StubVector2 getPosition() {
            return position;
        }

        public void setPosition(final StubVector2 position) {
            this.position = position;
        }

        public float getMobility() {
            return mobility;
        }

        public void setMobility(final float mobility) {
            this.mobility = mobility;
        }

        public float getDelay() {
            return delay;
        }

        public void setDelay(final float delay) {
            this.delay = delay;
        }

        public float getAcceleration() {
            return acceleration;
        }

        public void setAcceleration(final float acceleration) {
            this.acceleration = acceleration;
        }

        public float getRadius() {
            return radius;
        }

        public void setRadius(final float radius) {
            this.radius = radius;
        }
    }

    public static final class StubPhysicsGroup {
        private final StubId id;
        private List<Object> inputs;
        private List<Object> vertices;
        private float posMin;
        private float posDefault;
        private float posMax;
        private float angMin;
        private float angDefault;
        private float angMax;
        final AtomicInteger updateCalls = new AtomicInteger();

        public StubPhysicsGroup(
                final StubId id,
                final List<Object> inputs,
                final List<Object> vertices,
                final float posMin,
                final float posDefault,
                final float posMax,
                final float angMin,
                final float angDefault,
                final float angMax) {
            this.id = id;
            this.inputs = inputs;
            this.vertices = vertices;
            this.posMin = posMin;
            this.posDefault = posDefault;
            this.posMax = posMax;
            this.angMin = angMin;
            this.angDefault = angDefault;
            this.angMax = angMax;
        }

        public StubId getId() {
            return id;
        }

        public List<Object> getInputs() {
            return inputs;
        }

        public void setInputs(final List<Object> inputs) {
            this.inputs = inputs;
        }

        public List<Object> getVertices() {
            return vertices;
        }

        public void setVertices(final List<Object> vertices) {
            this.vertices = vertices;
        }

        public float getNormalizedPositionValueMin() {
            return posMin;
        }

        public void setNormalizedPositionValueMin(final float value) {
            this.posMin = value;
        }

        public float getNormalizedPositionDefaultValue() {
            return posDefault;
        }

        public void setNormalizedPositionDefaultValue(final float value) {
            this.posDefault = value;
        }

        public float getNormalizedPositionValueMax() {
            return posMax;
        }

        public void setNormalizedPositionValueMax(final float value) {
            this.posMax = value;
        }

        public float getNormalizedAngleValueMin() {
            return angMin;
        }

        public void setNormalizedAngleValueMin(final float value) {
            this.angMin = value;
        }

        public float getNormalizedAngleDefaultValue() {
            return angDefault;
        }

        public void setNormalizedAngleDefaultValue(final float value) {
            this.angDefault = value;
        }

        public float getNormalizedAngleValueMax() {
            return angMax;
        }

        public void setNormalizedAngleValueMax(final float value) {
            this.angMax = value;
        }

        public void updatePhysicsSettings() {
            updateCalls.incrementAndGet();
        }
    }
}
