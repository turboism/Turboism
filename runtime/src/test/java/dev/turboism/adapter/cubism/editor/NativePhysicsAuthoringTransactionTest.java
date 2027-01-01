package dev.turboism.adapter.cubism.editor;

import static dev.turboism.adapter.cubism.editor.EditorTestFixtures.internal;
import static dev.turboism.adapter.cubism.editor.EditorTestFixtures.method;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.editor.host.EditorHostThread;
import dev.turboism.adapter.cubism.editor.object.CoordinatorAuthoringWriter;
import dev.turboism.adapter.cubism.editor.physics.NativePhysicsBridge;
import dev.turboism.adapter.cubism.editor.physics.PhysicsAuthoringRuntime;
import dev.turboism.adapter.cubism.editor.physics.PhysicsSettingsLifecycleEvents;
import dev.turboism.adapter.cubism.editor.transaction.EditorAmbientTransactionRejection;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringTransactionCoordinator;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWrite;
import dev.turboism.adapter.cubism.editor.transaction.EditorRefreshRequirement;
import dev.turboism.adapter.cubism.lifecycle.SemanticOperationLifecycleCoordinator;
import dev.turboism.core.event.PluginEventBus;
import dev.turboism.core.event.PluginEventOwnerKey;
import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.runtime.DefaultWorkBudgetPolicy;
import dev.turboism.core.runtime.RuntimeScheduler;
import dev.turboism.core.runtime.work.PluginWorkExecutorRegistry;
import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.contract.StaticSelector;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorEditSessionSelectorContract;
import dev.turboism.mapping.verification.selector.EditorPhysicsReadSelectorContract;
import dev.turboism.permissions.PermissionChecker;
import dev.turboism.sdk.cubism.event.CubismOperation;
import dev.turboism.sdk.cubism.event.CubismOperationLifecycleEvent;
import dev.turboism.sdk.cubism.event.CubismOperationOrigin;
import dev.turboism.sdk.cubism.event.ModelUpdateEvent;
import dev.turboism.sdk.cubism.event.PhysicsSettingsLifecycleEvent;
import dev.turboism.sdk.cubism.history.HistoryEntry;
import dev.turboism.sdk.cubism.history.HistorySnapshot;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.PhysicsSettings;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionOptions;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionOutcome;
import dev.turboism.testkit.RuntimeTestKit;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

/**
 * Verifies unified physics authoring transactions: native Cubism Undo admission, dirty-state
 * marking, refresh, semantic EventBus notifications, no-op suppression, ambient rollback, kill
 * switch enforcement, and pendulum vertex normalization before output index validation.
 */
class NativePhysicsAuthoringTransactionTest {

    @Test
    void physicsAuthoringWriteCommitsUndoDirtyRefreshAndSemanticEventsAndRestoresOnUndo() {
        final Harness harness = new Harness();
        final AtomicInteger replayCount = new AtomicInteger();

        harness.runtime
                .authoringWriter()
                .apply(EditorAuthoringWrite.of("cubism.model.physics.replace", "Turboism: Replace Physics Settings")
                        .subject("model-1:physics:settings")
                        .refusalLabel("Replace physics settings")
                        .admit((edit, label) -> harness.runtime.admitSimpleUndo(
                                edit, label, harness.settingsSet, replayCount::incrementAndGet))
                        .mutate(() -> {
                            harness.settingsSet.settingFps = 30;
                            harness.settingsSet.gravityX = 0.25F;
                            harness.settingsSet.gravityY = -2.0F;
                        })
                        .verifyApplied(() -> Integer.valueOf(30).equals(harness.settingsSet.settingFps))
                        .compensate(() -> {
                            harness.settingsSet.settingFps = 60;
                            harness.settingsSet.gravityX = 0.0F;
                            harness.settingsSet.gravityY = -1.0F;
                        })
                        .restored(() -> Integer.valueOf(60).equals(harness.settingsSet.settingFps))
                        .refresh(PhysicsAuthoringRuntime.PHYSICS_REFRESH_REQUIREMENTS)
                        .afterCommit(() -> harness.runtime.notifyCommitted(
                                "model-1:physics:settings", "Turboism: Replace Physics Settings"))
                        .build());

        assertEquals(1, harness.host.commitCount, "exactly one native edit must commit");
        assertEquals(1, harness.host.admittedUndos.size(), "exactly one SimpleUndo entry must be admitted");
        assertTrue(harness.host.dirtyMarked, "document must be marked dirty");
        assertTrue(harness.host.refreshedModelInstances, "model instances must be refreshed");
        assertTrue(harness.host.repaintedCanvas, "canvas must be repainted");
        harness.awaitEvents(3);
        assertEquals(
                List.of(CubismOperation.UPDATE_PHYSICS_SETTINGS, CubismOperation.UPDATE_MODEL),
                harness.observedOperations,
                "both physics and model semantic operations must publish on EventBus");
        assertEquals(1, harness.modelUpdateEvents.get(), "ModelUpdateEvent.After must fire on EventBus");
        assertEquals(30, harness.settingsSet.settingFps);
        assertEquals(0.25F, harness.settingsSet.gravityX);
        assertEquals(-2.0F, harness.settingsSet.gravityY);

        // Simulate native Cubism Undo replay.
        harness.host.undoLast();
        assertEquals(60, harness.settingsSet.settingFps, "Undo must restore prior calculation FPS");
        assertEquals(0.0F, harness.settingsSet.gravityX, "Undo must restore prior gravity X");
        assertEquals(-1.0F, harness.settingsSet.gravityY, "Undo must restore prior gravity Y");
        assertEquals(1, replayCount.get(), "Undo replay listener must run on native Undo");
    }

    @Test
    void nativePhysicsBridgeReplaceEmitsLifecycleEventsAndHonorsBeforeVeto() throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try {
            final Harness harness = new Harness();
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            final RuntimeEventBroker.Owner owner = broker.admit("test.physics-settings.lifecycle");
            owner.activate();
            final PluginEventBus bus = new PluginEventBus(broker, owner.key(), PermissionChecker.allowAll());
            final List<PhysicsSettingsLifecycleEvent> recorded = new CopyOnWriteArrayList<>();
            final AtomicBoolean vetoNext = new AtomicBoolean(true);
            final CountDownLatch afterLatch = new CountDownLatch(1);

            bus.subscribe(PhysicsSettingsLifecycleEvent.BeforeVeto.class, event -> {
                recorded.add(event);
                if (vetoNext.get()) {
                    event.cancel("physics-replace-blocked");
                }
            });
            bus.subscribe(PhysicsSettingsLifecycleEvent.Before.class, recorded::add);
            bus.subscribe(PhysicsSettingsLifecycleEvent.On.class, recorded::add);
            bus.subscribe(PhysicsSettingsLifecycleEvent.After.class, event -> {
                recorded.add(event);
                afterLatch.countDown();
            });

            final PhysicsSettingsLifecycleEvents events = new PhysicsSettingsLifecycleEvents();
            events.attachEventBroker(broker);
            final PhysicsSettings.DocumentSpec spec =
                    new PhysicsSettings.DocumentSpec(0.0F, -1.0F, 0.0F, 0.0F, 60, List.of());

            final VerifiedMemberResolver emptyResolver = TestVerifiedResolvers.create(
                    "5.3.05",
                    "test-physics-lifecycle",
                    Set.of("fixture.other"),
                    List.of(method("fixture.dummy", Object.class, "toString", "()Ljava/lang/String;")),
                    getClass().getClassLoader());

            // 1. Vetoed replace short-circuits before touching modelGuard/host with zero Before/On/After.
            final AtomicInteger guardCalls = new AtomicInteger();
            final IllegalStateException vetoed = assertThrows(
                    IllegalStateException.class,
                    () -> NativePhysicsBridge.replace(
                            emptyResolver,
                            (id, m) -> guardCalls.incrementAndGet(),
                            harness.runtime,
                            "model-1",
                            new Object(),
                            new Object(),
                            spec,
                            events));
            assertTrue(vetoed.getMessage().contains("physics-replace-blocked"));
            assertEquals(0, guardCalls.get());
            assertEquals(1, recorded.size());
            assertTrue(recorded.get(0) instanceof PhysicsSettingsLifecycleEvent.BeforeVeto);
            recorded.clear();

            // 2. Unvetoed failure emits Before -> After(succeeded=false) with no On.
            vetoNext.set(false);
            assertThrows(
                    RuntimeException.class,
                    () -> NativePhysicsBridge.replace(
                            emptyResolver,
                            (id, m) -> {
                                guardCalls.incrementAndGet();
                                throw new IllegalStateException("host-guard-failed");
                            },
                            harness.runtime,
                            "model-1",
                            new Object(),
                            new Object(),
                            spec,
                            events));
            assertTrue(afterLatch.await(5, TimeUnit.SECONDS), "Expected After lifecycle event");
            assertEquals(1, guardCalls.get());
            assertEquals(
                    1,
                    recorded.stream()
                            .filter(PhysicsSettingsLifecycleEvent.Before.class::isInstance)
                            .count());
            assertEquals(
                    0,
                    recorded.stream()
                            .filter(PhysicsSettingsLifecycleEvent.On.class::isInstance)
                            .count());
            final PhysicsSettingsLifecycleEvent.After failedAfter = recorded.stream()
                    .filter(PhysicsSettingsLifecycleEvent.After.class::isInstance)
                    .map(PhysicsSettingsLifecycleEvent.After.class::cast)
                    .findFirst()
                    .orElseThrow();
            assertFalse(failedAfter.succeeded());
            assertEquals("model-1", failedAfter.modelIdentity());
            assertEquals(0, failedAfter.groupCount());
            assertEquals(60, failedAfter.settingFps());
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void validateParametersExistAcceptsEmptyVerticesWithOutputVertexIndexOneAfterNormalization() {
        final PhysicsSettings.GroupSpec group = new PhysicsSettings.GroupSpec(
                "PhysicsSetting1",
                "Hair",
                true,
                -10.0F,
                0.0F,
                10.0F,
                -10.0F,
                0.0F,
                10.0F,
                List.of(),
                List.of(new PhysicsSettings.OutputBinding(
                        new ParameterId("ParamHairFront"), 1, "ANGLE", 100.0F, false, 1.0F, 1.0F, 1.0F)),
                List.of());
        final PhysicsSettings.DocumentSpec spec =
                new PhysicsSettings.DocumentSpec(0.0F, -1.0F, 0.0F, 0.0F, 60, List.of(group));

        final List<PhysicsSettings.PendulumVertex> normalized =
                NativePhysicsBridge.normalizePendulumVertices(group.vertices());
        assertEquals(2, normalized.size(), "empty vertices must normalize to 2 default pendulum vertices");

        // Must NOT throw when output targets vertexIndex == 1 against normalized 2-vertex default chain.
        NativePhysicsBridge.validateParametersExist(spec, List.of(normalized), Map.of("ParamHairFront", new Object()));

        // Out-of-bounds vertexIndex == 2 must still be rejected.
        final PhysicsSettings.GroupSpec outOfBoundsGroup = new PhysicsSettings.GroupSpec(
                "PhysicsSetting1",
                "Hair",
                true,
                -10.0F,
                0.0F,
                10.0F,
                -10.0F,
                0.0F,
                10.0F,
                List.of(),
                List.of(new PhysicsSettings.OutputBinding(
                        new ParameterId("ParamHairFront"), 2, "ANGLE", 100.0F, false, 1.0F, 1.0F, 1.0F)),
                List.of());
        final PhysicsSettings.DocumentSpec outOfBoundsSpec =
                new PhysicsSettings.DocumentSpec(0.0F, -1.0F, 0.0F, 0.0F, 60, List.of(outOfBoundsGroup));
        assertThrows(
                IllegalArgumentException.class,
                () -> NativePhysicsBridge.validateParametersExist(
                        outOfBoundsSpec, List.of(normalized), Map.of("ParamHairFront", new Object())));
    }

    @Test
    void replaceNoOpSkipsUndoDirtyMarkingAndEvents() {
        final Harness harness = new Harness();
        final PhysicsSettings.DocumentSpec identical =
                new PhysicsSettings.DocumentSpec(0.0F, -1.0F, 0.5F, 0.0F, 60, List.of());

        NativePhysicsBridge.replace(
                harness.resolver,
                (identity, model) -> {},
                harness.runtime,
                "model-1",
                harness.modelSource,
                harness.model,
                identical);

        assertEquals(0, harness.host.beginCount, "no-op replace must not open a native edit");
        assertEquals(0, harness.host.commitCount, "no-op replace must not commit");
        assertTrue(harness.host.admittedUndos.isEmpty(), "no-op replace must push zero Undo entries");
        assertFalse(harness.host.dirtyMarked, "no-op replace must not mark clean document dirty");
        assertTrue(harness.observedOperations.isEmpty(), "no-op replace must emit zero semantic events");
        assertEquals(0, harness.modelUpdateEvents.get(), "no-op replace must emit zero ModelUpdateEvents");
    }

    @Test
    void failingAmbientTransactionRollsBackPhysicsAndSuppressesSemanticEvents() {
        final Harness harness = new Harness();

        final var result = EditorHostThread.dispatch(
                "test ambient rollback",
                () -> harness.coordinator.execute(
                        harness.currentBinding(), AuthoringTransactionOptions.of("ambient physics rollback"), () -> {
                            harness.runtime
                                    .authoringWriter()
                                    .apply(EditorAuthoringWrite.of(
                                                    "physics.adjustOutputScale", "Adjust Physics Output Scale")
                                            .subject("physics")
                                            .refusalLabel("Adjust physics output scale")
                                            .admit((edit, label) -> harness.runtime.admitSimpleUndo(
                                                    edit, label, harness.settingsSet, () -> {}))
                                            .mutate(() -> harness.settingsSet.settingFps = 45)
                                            .verifyApplied(
                                                    () -> Integer.valueOf(45).equals(harness.settingsSet.settingFps))
                                            .compensate(() -> harness.settingsSet.settingFps = 60)
                                            .restored(() -> Integer.valueOf(60).equals(harness.settingsSet.settingFps))
                                            .refresh(PhysicsAuthoringRuntime.PHYSICS_REFRESH_REQUIREMENTS)
                                            .afterCommit(() -> harness.runtime.notifyCommitted(
                                                    "physics", "Adjust Physics Output Scale"))
                                            .build());
                            assertEquals(45, harness.settingsSet.settingFps, "mutation applies within active scope");
                            assertTrue(
                                    harness.observedOperations.isEmpty(),
                                    "semantic events must not fire before ambient root commits");
                            throw new IllegalStateException("downstream failure");
                        }));

        assertEquals(AuthoringTransactionOutcome.ROLLED_BACK, result.outcome());
        assertEquals(60, harness.settingsSet.settingFps, "rollback must restore prior calculation FPS");
        assertEquals(0, harness.host.commitCount, "rolled-back transaction must not commit");
        assertTrue(harness.observedOperations.isEmpty(), "rolled-back transaction must emit zero semantic events");
        assertEquals(0, harness.modelUpdateEvents.get(), "rolled-back transaction must emit zero ModelUpdateEvents");
    }

    @Test
    void ambientEnvelopeKillSwitchRejectsPhysicsWriteInsideAmbientTransaction() {
        final Harness harness = new Harness();
        final String previous = System.getProperty(CoordinatorAuthoringWriter.ENABLED_PROPERTY);
        System.setProperty(CoordinatorAuthoringWriter.ENABLED_PROPERTY, "false");
        try {
            final var result = EditorHostThread.dispatch(
                    "test kill switch",
                    () -> harness.coordinator.execute(
                            harness.currentBinding(), AuthoringTransactionOptions.of("kill switch check"), () -> {
                                assertThrows(
                                        EditorAmbientTransactionRejection.class,
                                        () -> harness.runtime
                                                .authoringWriter()
                                                .apply(EditorAuthoringWrite.of(
                                                                "physics.resetCalculationFps", "Reset FPS")
                                                        .subject("physics")
                                                        .refusalLabel("Reset physics calculation FPS")
                                                        .admit((edit, label) -> harness.runtime.admitSimpleUndo(
                                                                edit, label, harness.settingsSet, () -> {}))
                                                        .mutate(() -> harness.settingsSet.settingFps = 120)
                                                        .verifyApplied(() -> Integer.valueOf(120)
                                                                .equals(harness.settingsSet.settingFps))
                                                        .compensate(() -> harness.settingsSet.settingFps = 60)
                                                        .restored(() -> Integer.valueOf(60)
                                                                .equals(harness.settingsSet.settingFps))
                                                        .refresh(PhysicsAuthoringRuntime.PHYSICS_REFRESH_REQUIREMENTS)
                                                        .afterCommit(() ->
                                                                harness.runtime.notifyCommitted("physics", "Reset FPS"))
                                                        .build()));
                                return null;
                            }));
            assertEquals(AuthoringTransactionOutcome.NO_CHANGE, result.outcome());
            assertEquals(60, harness.settingsSet.settingFps, "rejected write must not mutate physics");
            assertTrue(harness.observedOperations.isEmpty(), "rejected write must emit zero semantic events");
        } finally {
            if (previous == null) {
                System.clearProperty(CoordinatorAuthoringWriter.ENABLED_PROPERTY);
            } else {
                System.setProperty(CoordinatorAuthoringWriter.ENABLED_PROPERTY, previous);
            }
        }
    }

    private static final class Harness {
        final FakePhysicsSettingsSet settingsSet = new FakePhysicsSettingsSet();
        final FakeModelSource modelSource = new FakeModelSource(settingsSet);
        final FakeModel model = new FakeModel();
        final FakeTransactionHost host = new FakeTransactionHost();
        final EditorAuthoringTransactionCoordinator coordinator = new EditorAuthoringTransactionCoordinator(host);
        final VerifiedMemberResolver resolver = createResolver();
        final CoordinatorAuthoringWriter writer =
                new CoordinatorAuthoringWriter(coordinator, resolver, this::currentBinding);
        final PluginWorkExecutorRegistry executors = new PluginWorkExecutorRegistry(
                1,
                4,
                ignored -> {},
                java.time.Clock.fixed(java.time.Instant.parse("2026-08-23T00:00:00Z"), java.time.ZoneOffset.UTC));
        final RuntimeScheduler scheduler =
                new RuntimeScheduler(new DefaultWorkBudgetPolicy(), executors, ignored -> {});
        final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
        final SemanticOperationLifecycleCoordinator semantic = new SemanticOperationLifecycleCoordinator();
        final List<CubismOperation> observedOperations = new CopyOnWriteArrayList<>();
        final AtomicInteger modelUpdateEvents = new AtomicInteger();
        final AtomicInteger deliveredCount = new AtomicInteger();
        final PhysicsAuthoringRuntime runtime;

        Harness() {
            final RuntimeEventBroker.Owner observerOwner = broker.admit("plugin.observer");
            final PluginEventOwnerKey observer = observerOwner.key();
            broker.subscribe(observer, CubismOperationLifecycleEvent.After.class, event -> {
                observedOperations.add(event.operation().operation());
                deliveredCount.incrementAndGet();
            });
            broker.subscribe(observer, ModelUpdateEvent.After.class, event -> {
                modelUpdateEvents.incrementAndGet();
                deliveredCount.incrementAndGet();
            });
            observerOwner.activate();
            semantic.attachEventBroker(broker);
            this.runtime = new PhysicsAuthoringRuntime(writer, resolver, (subject, label) -> {
                semantic.publishObserved(
                        CubismOperation.UPDATE_PHYSICS_SETTINGS,
                        CubismOperationOrigin.TURBOISM_API,
                        Optional.ofNullable(subject),
                        Optional.ofNullable(label));
                semantic.publishObserved(
                        CubismOperation.UPDATE_MODEL,
                        CubismOperationOrigin.TURBOISM_API,
                        Optional.ofNullable(subject),
                        Optional.ofNullable(label));
            });
        }

        void awaitEvents(final int expected) {
            final long deadline = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(5);
            while (deliveredCount.get() < expected && System.nanoTime() < deadline) {
                Thread.onSpinWait();
            }
        }

        EditorAuthoringTransactionCoordinator.Binding currentBinding() {
            return new EditorAuthoringTransactionCoordinator.Binding(
                    "plugin.test", "document-1", 1, "model-1", 1, Thread.currentThread());
        }
    }

    private static VerifiedMemberResolver createResolver() {
        final String simpleUndoOwner = internal(FakeSimpleUndo.class);
        final String listenerOwner = internal(FakeUndoListener.class);
        final String settingsSetOwner = internal(FakePhysicsSettingsSet.class);

        final List<StaticSelector> selectors = List.of(
                method(
                        "cubism.editor-model.model-source.physics-settings-source-set",
                        FakeModelSource.class,
                        "getPhysicsSettingsSourceSet",
                        "()Ljava/lang/Object;"),
                StaticSelector.classSelector("cubism.editor-model.physics-settings-source-set.class", settingsSetOwner),
                method(
                        "cubism.editor-model.physics-settings-source-set.sources",
                        FakePhysicsSettingsSet.class,
                        "getSources",
                        "()Ljava/util/List;"),
                method(
                        "cubism.editor-model.model.parameter-set",
                        FakeModel.class,
                        "getParameterSet",
                        "()Ljava/lang/Object;"),
                method(
                        "cubism.editor-model.parameter-set.parameters",
                        FakeModel.class,
                        "getParameterSources",
                        "()Ljava/util/List;"),
                method(
                        "cubism.editor-model.parameter.source",
                        FakeParameter.class,
                        "getSource",
                        "()Ljava/lang/Object;"),
                method("cubism.editor-model.parameter.id", FakeParameter.class, "getId", "()Ljava/lang/Object;"),
                method("cubism.editor-model.id.value", FakeId.class, "getString", "()Ljava/lang/String;"),
                method(
                        "cubism.editor-model.parameter-source.guid",
                        FakeParameter.class,
                        "getGuid",
                        "()Ljava/lang/Object;"),
                method("cubism.editor-model.guid.value", FakeGuid.class, "getUuidString", "()Ljava/lang/String;"),
                StaticSelector.constructor(
                        "cubism.editor-model.simple-undo.create",
                        simpleUndoOwner,
                        "(Ljava/lang/String;Ljava/lang/Object;Ljava/lang/Object;)V",
                        StaticSelector.ACCESS_PUBLIC),
                method("cubism.editor-model.undo.add", FakeUndoEdit.class, "addUndo", "(Ljava/lang/Object;Z)Z"),
                method("cubism.editor-model.undo.group-undo", FakeUndoEdit.class, "undo", "()V"),
                StaticSelector.classSelector("cubism.editor-model.undo-listener.class", listenerOwner),
                method(
                        "cubism.editor-model.undo.add-listener",
                        FakeSimpleUndo.class,
                        "addListener",
                        "(L" + listenerOwner + ";)V"));

        return TestVerifiedResolvers.create(
                "5.3.02",
                EditorEditSessionSelectorContract.ADAPTER_SLICE_ID,
                Set.of(
                        EditorPhysicsReadSelectorContract.CAPABILITY_ID,
                        EditorPhysicsReadSelectorContract.WRITE_CAPABILITY_ID,
                        EditorEditSessionSelectorContract.EDIT_BEGIN_CAPABILITY_ID),
                selectors,
                Harness.class.getClassLoader());
    }

    private static final class FakeTransactionHost implements EditorAuthoringTransactionCoordinator.Host {
        final List<FakeSimpleUndo> admittedUndos = new ArrayList<>();
        private final List<HistoryEntry> entries = new ArrayList<>();
        int beginCount;
        int commitCount;
        boolean dirtyMarked;
        boolean refreshedModelInstances;
        boolean repaintedCanvas;
        long revision;
        int position;

        @Override
        public boolean isCurrent(final EditorAuthoringTransactionCoordinator.Binding candidate) {
            return true;
        }

        @Override
        public HistorySnapshot history(final EditorAuthoringTransactionCoordinator.Binding candidate) {
            return new HistorySnapshot(
                    HistorySnapshot.Availability.AVAILABLE,
                    1,
                    revision,
                    position,
                    List.copyOf(entries),
                    position > 0,
                    position < entries.size(),
                    "document-1",
                    "manager-1");
        }

        @Override
        public Object beginEdit(final EditorAuthoringTransactionCoordinator.Binding candidate, final String label) {
            beginCount++;
            return new FakeUndoEdit();
        }

        @Override
        public void endEdit(
                final EditorAuthoringTransactionCoordinator.Binding candidate, final Object edit, final boolean abort) {
            if (!abort && edit instanceof FakeUndoEdit undoEdit) {
                commitCount++;
                admittedUndos.addAll(undoEdit.undos);
                entries.subList(position, entries.size()).clear();
                entries.add(new HistoryEntry(
                        entries.size(), undoEdit.undos.isEmpty() ? "edit" : undoEdit.undos.get(0).label, true));
                position = entries.size();
                revision++;
            }
        }

        @Override
        public void undoEditGroup(final EditorAuthoringTransactionCoordinator.Binding candidate, final Object edit) {
            if (edit instanceof FakeUndoEdit undoEdit) {
                undoEdit.undo();
            }
        }

        @Override
        public void refresh(
                final EditorAuthoringTransactionCoordinator.Binding candidate,
                final Set<EditorRefreshRequirement> requirements) {
            final EnumSet<EditorRefreshRequirement> set = requirements.isEmpty()
                    ? EnumSet.noneOf(EditorRefreshRequirement.class)
                    : EnumSet.copyOf(requirements);
            if (set.contains(EditorRefreshRequirement.MARK_DIRTY)) {
                dirtyMarked = true;
            }
            if (set.contains(EditorRefreshRequirement.MODEL_INSTANCES)) {
                refreshedModelInstances = true;
            }
            if (set.contains(EditorRefreshRequirement.CANVAS)) {
                repaintedCanvas = true;
            }
        }

        @Override
        public Optional<String> committedHistoryEntryId(
                final EditorAuthoringTransactionCoordinator.Binding candidate,
                final HistorySnapshot before,
                final HistorySnapshot after,
                final String transactionId,
                final String label) {
            return after.entries().size() > before.entries().size()
                    ? Optional.of("entry-" + after.revision())
                    : Optional.empty();
        }

        @Override
        public String diagnosticId(final String code, final Throwable failure) {
            return code;
        }

        void undoLast() {
            if (!admittedUndos.isEmpty()) {
                admittedUndos.remove(admittedUndos.size() - 1).replayUndo();
            }
        }
    }

    @FunctionalInterface
    public interface FakeUndoListener {
        void onUndo(Object event);
    }

    public static final class FakeUndoEdit {
        final List<FakeSimpleUndo> undos = new ArrayList<>();

        public boolean addUndo(final Object undo, final boolean merge) {
            if (undo instanceof FakeSimpleUndo simple) {
                undos.add(simple);
                return true;
            }
            return false;
        }

        public void undo() {
            for (int i = undos.size() - 1; i >= 0; i--) {
                undos.get(i).replayUndo();
            }
        }
    }

    public static final class FakeSimpleUndo {
        final String label;
        final Object target;
        final List<FakeUndoListener> listeners = new ArrayList<>();
        final FakePhysicsSettingsSet.Snapshot snapshot;

        public FakeSimpleUndo(final String label, final Object target, final Object unused) {
            this.label = label;
            this.target = target;
            this.snapshot = target instanceof FakePhysicsSettingsSet set ? set.captureSnapshot() : null;
        }

        public void addListener(final FakeUndoListener listener) {
            listeners.add(listener);
        }

        void replayUndo() {
            if (target instanceof FakePhysicsSettingsSet set && snapshot != null) {
                set.restoreSnapshot(snapshot);
            }
            for (final FakeUndoListener listener : listeners) {
                listener.onUndo(this);
            }
        }
    }

    public static final class FakeModel {
        final List<FakeParameter> parameters = List.of(
                new FakeParameter("ParamAngleX", "guid-angle-x"),
                new FakeParameter("ParamHairFront", "guid-hair-front"));

        public Object getParameterSet() {
            return this;
        }

        public List<FakeParameter> getParameterSources() {
            return parameters;
        }
    }

    public static final class FakeModelSource {
        final FakePhysicsSettingsSet physics;

        FakeModelSource(final FakePhysicsSettingsSet physics) {
            this.physics = physics;
        }

        public Object getPhysicsSettingsSourceSet() {
            return physics;
        }
    }

    public static final class FakeParameter {
        final FakeId id;
        final FakeGuid guid;

        FakeParameter(final String id, final String guid) {
            this.id = new FakeId(id);
            this.guid = new FakeGuid(guid);
        }

        public Object getSource() {
            return this;
        }

        public Object getId() {
            return id;
        }

        public Object getGuid() {
            return guid;
        }
    }

    public static final class FakeId {
        final String value;

        public FakeId(final String value) {
            this.value = value;
        }

        public String getString() {
            return value;
        }
    }

    public static final class FakeGuid {
        final String uuid;

        public FakeGuid(final String uuid) {
            this.uuid = uuid;
        }

        public String getUuidString() {
            return uuid;
        }
    }

    public static final class FakeVec2 {
        final float x;
        final float y;

        public FakeVec2(final float x, final float y) {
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

    public static final class FakePhysicsSettingsSet {
        float gravityX = 0.0F;
        float gravityY = -1.0F;
        float windX = 0.5F;
        float windY = 0.0F;
        Integer settingFps = 60;
        final List<Object> sources = new ArrayList<>();

        public Object getGravity() {
            return new FakeVec2(gravityX, gravityY);
        }

        public Object getWind() {
            return new FakeVec2(windX, windY);
        }

        public Integer getSettingFPS() {
            return settingFps;
        }

        public List<Object> getSources() {
            return sources;
        }

        record Snapshot(float gravityX, float gravityY, float windX, float windY, Integer settingFps) {}

        Snapshot captureSnapshot() {
            return new Snapshot(gravityX, gravityY, windX, windY, settingFps);
        }

        void restoreSnapshot(final Snapshot snapshot) {
            this.gravityX = snapshot.gravityX;
            this.gravityY = snapshot.gravityY;
            this.windX = snapshot.windX;
            this.windY = snapshot.windY;
            this.settingFps = snapshot.settingFps;
        }
    }
}
