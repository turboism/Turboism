package dev.turboism.adapter.cubism.editor.physics;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.core.event.PluginEventBus;
import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.runtime.RuntimeScheduler;
import dev.turboism.permissions.PermissionChecker;
import dev.turboism.sdk.cubism.event.PhysicsSettingsLifecycleEvent;
import dev.turboism.testkit.RuntimeTestKit;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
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

    @Test
    void operationEnumPreservesReplaceOrdinalAndCoversAllSixWritePaths() {
        final PhysicsSettingsLifecycleEvent.Operation[] values = PhysicsSettingsLifecycleEvent.Operation.values();
        assertEquals(6, values.length);
        assertEquals(0, PhysicsSettingsLifecycleEvent.Operation.REPLACE.ordinal());
        assertEquals(PhysicsSettingsLifecycleEvent.Operation.APPLY_PRESET, values[1]);
        assertEquals(PhysicsSettingsLifecycleEvent.Operation.ADJUST_OUTPUT_SCALE, values[2]);
        assertEquals(PhysicsSettingsLifecycleEvent.Operation.IMPORT_JSON, values[3]);
        assertEquals(PhysicsSettingsLifecycleEvent.Operation.RESET_CALCULATION_FPS, values[4]);
        assertEquals(PhysicsSettingsLifecycleEvent.Operation.CLEAN_INVALID_PARAMETERS, values[5]);
    }

    @Test
    void bridgeLifecycleBindingResolvesModelIdentityAndClearsOnDisconnect() {
        final PhysicsSettingsLifecycleEvents events = new PhysicsSettingsLifecycleEvents();
        try {
            NativePhysicsSimulatorBridge.disconnectLifecycleEvents();
            assertNull(NativePhysicsSimulatorBridge.lifecycleEvents());
            assertEquals("active-model", NativePhysicsSimulatorBridge.resolveModelIdentity());

            NativePhysicsSimulatorBridge.connectLifecycleEvents(events, () -> "model-live-42");
            assertSame(events, NativePhysicsSimulatorBridge.lifecycleEvents());
            assertEquals("model-live-42", NativePhysicsSimulatorBridge.resolveModelIdentity());

            NativePhysicsSimulatorBridge.connectLifecycleEvents(events, () -> "   ");
            assertEquals("active-model", NativePhysicsSimulatorBridge.resolveModelIdentity());

            NativePhysicsSimulatorBridge.connectLifecycleEvents(events, () -> {
                throw new IllegalStateException("detached");
            });
            assertEquals("active-model", NativePhysicsSimulatorBridge.resolveModelIdentity());

            NativePhysicsSimulatorBridge.disconnectAuthoringRuntime();
            assertNull(NativePhysicsSimulatorBridge.lifecycleEvents());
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

        // Mutate settingsSet as if a write partially succeeded and then failed.
        settingsSet.setSettingFPS(30);
        settingsSet.clearSource();
        settingsSet.add("group-X", 0);
        assertFalse(PhysicsSettingsWriteCoordinator.verifySettingsBackup(settingsSet, backup));

        // Restore via coordinator helper and verify state & refresh hooks.
        PhysicsSettingsWriteCoordinator.restoreSettingsBackup(context, backup);
        assertTrue(PhysicsSettingsWriteCoordinator.verifySettingsBackup(settingsSet, backup));
        assertEquals(60, settingsSet.getSettingFPS());
        assertEquals(List.of("group-A", "group-B"), settingsSet.getSources());
        assertEquals(1, settingsSet.setupCalls.get(), "restore must invoke setup(source)");
        assertEquals(1, modelSource.updateCalls.get(), "restore must invoke updateModelInstances()");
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
}
