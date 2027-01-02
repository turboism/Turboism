package dev.turboism.adapter.cubism.editor.bridge;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.editor.EditorTestFixtures;
import dev.turboism.adapter.cubism.editor.physics.PhysicsAuthoringRuntime;
import dev.turboism.core.event.DeferredSemanticLifecycleScope;
import dev.turboism.core.event.PluginEventOwnerKey;
import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.runtime.RuntimeScheduler;
import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.event.ParameterControllerLifecycleEvent;
import dev.turboism.sdk.cubism.event.ParameterControllerLifecycleEvent.Operation;
import dev.turboism.sdk.cubism.event.ParameterControllerLifecycleEvent.ScopeKind;
import dev.turboism.sdk.cubism.model.ParameterControllerKind;
import dev.turboism.sdk.cubism.model.ParameterControllerPointKind;
import dev.turboism.sdk.cubism.model.ParameterControllers;
import dev.turboism.sdk.cubism.model.Point2;
import dev.turboism.testkit.RuntimeTestKit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

/**
 * Verifies four-phase {@link ParameterControllerLifecycleEvent} publication, synchronous
 * {@code BeforeVeto} short-circuiting, GUID backfill, scope tagging, validation-before-veto,
 * and {@link DeferredSemanticLifecycleScope} coordination across all ten parameter-controller
 * write operations.
 */
final class ParameterControllerLifecycleEventsTest {

    private static final String MODEL_ID = "model-identity-1";
    private static final String TRACK_GUID = "track-guid-1";
    private static final String SCENE_GUID = "scene-guid-1";

    @Test
    void allTenModelScopeWritesPublishFourPhasesWithGuidBackfillAndCalculationOrderCount() throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler, 256, ignored -> {}, ignored -> {});
            final var owner = broker.admit("test.pc.lifecycle.model");
            owner.activate();

            final ParameterControllerLifecycleEvents events = new ParameterControllerLifecycleEvents();
            events.attachEventBroker(broker);

            final RecordingDispatchSupport support = new RecordingDispatchSupport(events);
            final PhysicsAuthoringRuntime authoring =
                    new PhysicsAuthoringRuntime(write -> {}, support.resolver, (src, desc) -> {});
            final Object modelSource = new Object();
            final Object model = new Object();

            final List<ParameterControllerLifecycleEvent> recorded = new CopyOnWriteArrayList<>();
            final List<String> phases = new CopyOnWriteArrayList<>();
            final AtomicReference<CountDownLatch> afterLatch = new AtomicReference<>(new CountDownLatch(1));

            subscribeRecorder(broker, owner.key(), recorded, phases, afterLatch, null);

            // 1. UPSERT_POINT (create new point with null GUID -> backfilled in On/After)
            reset(recorded, phases, afterLatch);
            final String createdPoint =
                    support.upsertPoint((id, m) -> {}, authoring, MODEL_ID, modelSource, model, pointSpec(null));
            assertEquals("generated-point-1", createdPoint);
            awaitAfter(afterLatch);
            assertFourPhases(
                    recorded,
                    phases,
                    Operation.UPSERT_POINT,
                    ScopeKind.MODEL,
                    MODEL_ID,
                    List.of(),
                    List.of(),
                    Optional.empty(),
                    Optional.of("generated-point-1"),
                    Optional.empty());

            // 2. REMOVE_POINT
            reset(recorded, phases, afterLatch);
            support.removePoint((id, m) -> {}, authoring, MODEL_ID, modelSource, model, "point-1");
            awaitAfter(afterLatch);
            assertFourPhases(
                    recorded,
                    phases,
                    Operation.REMOVE_POINT,
                    ScopeKind.MODEL,
                    MODEL_ID,
                    List.of(),
                    List.of(),
                    Optional.of("point-1"),
                    Optional.of("point-1"),
                    Optional.empty());

            // 3. UPSERT_CONTROLLER (create new controller with null GUID -> backfilled in On/After)
            reset(recorded, phases, afterLatch);
            support.upsertController((id, m) -> {}, authoring, MODEL_ID, modelSource, model, controllerSpec(null));
            awaitAfter(afterLatch);
            assertFourPhases(
                    recorded,
                    phases,
                    Operation.UPSERT_CONTROLLER,
                    ScopeKind.MODEL,
                    MODEL_ID,
                    List.of(),
                    List.of("generated-ctrl-1"),
                    Optional.empty(),
                    Optional.empty(),
                    Optional.empty());

            // 4. REMOVE_CONTROLLER
            reset(recorded, phases, afterLatch);
            support.removeController((id, m) -> {}, authoring, MODEL_ID, modelSource, model, "ctrl-1");
            awaitAfter(afterLatch);
            assertFourPhases(
                    recorded,
                    phases,
                    Operation.REMOVE_CONTROLLER,
                    ScopeKind.MODEL,
                    MODEL_ID,
                    List.of("ctrl-1"),
                    List.of("ctrl-1"),
                    Optional.empty(),
                    Optional.empty(),
                    Optional.empty());

            // 5. MOVE_POINT
            reset(recorded, phases, afterLatch);
            support.movePoint(
                    (id, m) -> {},
                    authoring,
                    MODEL_ID,
                    modelSource,
                    model,
                    "point-1",
                    new ParameterControllers.PointPosition(null, null, new Point2(1.0F, 2.0F)));
            awaitAfter(afterLatch);
            assertFourPhases(
                    recorded,
                    phases,
                    Operation.MOVE_POINT,
                    ScopeKind.MODEL,
                    MODEL_ID,
                    List.of(),
                    List.of(),
                    Optional.of("point-1"),
                    Optional.of("point-1"),
                    Optional.empty());

            // 6. CONVERT_TO_LINE_CONTROLLER
            reset(recorded, phases, afterLatch);
            final String lineGuid = support.convertToLineController(
                    (id, m) -> {}, authoring, MODEL_ID, modelSource, model, "start-1", "end-1");
            assertEquals("line-ctrl-1", lineGuid);
            awaitAfter(afterLatch);
            assertFourPhases(
                    recorded,
                    phases,
                    Operation.CONVERT_TO_LINE_CONTROLLER,
                    ScopeKind.MODEL,
                    MODEL_ID,
                    List.of("start-1", "end-1"),
                    List.of("line-ctrl-1"),
                    Optional.empty(),
                    Optional.empty(),
                    Optional.empty());

            // 7. SPLIT_LINE_CONTROLLER
            reset(recorded, phases, afterLatch);
            final List<String> splitGuids =
                    support.splitLineController((id, m) -> {}, authoring, MODEL_ID, modelSource, model, "line-ctrl-1");
            assertEquals(List.of("split-left", "split-right"), splitGuids);
            awaitAfter(afterLatch);
            assertFourPhases(
                    recorded,
                    phases,
                    Operation.SPLIT_LINE_CONTROLLER,
                    ScopeKind.MODEL,
                    MODEL_ID,
                    List.of("line-ctrl-1"),
                    List.of("split-left", "split-right"),
                    Optional.empty(),
                    Optional.empty(),
                    Optional.empty());

            // 8. REVERSE_LINE_CONTROLLER_DIRECTION
            reset(recorded, phases, afterLatch);
            final String reversedGuid = support.reverseLineControllerDirection(
                    (id, m) -> {}, authoring, MODEL_ID, modelSource, model, "line-ctrl-1");
            assertEquals("reversed-line-1", reversedGuid);
            awaitAfter(afterLatch);
            assertFourPhases(
                    recorded,
                    phases,
                    Operation.REVERSE_LINE_CONTROLLER_DIRECTION,
                    ScopeKind.MODEL,
                    MODEL_ID,
                    List.of("line-ctrl-1"),
                    List.of("reversed-line-1"),
                    Optional.empty(),
                    Optional.empty(),
                    Optional.empty());

            // 9. SET_CALCULATION_ORDER
            reset(recorded, phases, afterLatch);
            final List<ParameterControllers.CalculationOrderUpdate> orderUpdates = List.of(
                    new ParameterControllers.CalculationOrderUpdate("head-1", true),
                    new ParameterControllers.CalculationOrderUpdate("head-2", false));
            support.setCalculationOrder((id, m) -> {}, authoring, MODEL_ID, modelSource, model, orderUpdates);
            awaitAfter(afterLatch);
            assertFourPhases(
                    recorded,
                    phases,
                    Operation.SET_CALCULATION_ORDER,
                    ScopeKind.MODEL,
                    MODEL_ID,
                    List.of("head-1", "head-2"),
                    List.of("head-1", "head-2"),
                    Optional.empty(),
                    Optional.empty(),
                    Optional.of(2));

            // 10. IMPORT_JSON
            reset(recorded, phases, afterLatch);
            support.importJson((id, m) -> {}, authoring, MODEL_ID, modelSource, model, "{\"points\":[]}");
            awaitAfter(afterLatch);
            assertFourPhases(
                    recorded,
                    phases,
                    Operation.IMPORT_JSON,
                    ScopeKind.MODEL,
                    MODEL_ID,
                    List.of(),
                    List.of(),
                    Optional.empty(),
                    Optional.empty(),
                    Optional.empty());

            assertEquals(10, support.hostMutationCount.get());
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void animationTrackAndAnimationSceneScopesReportScopedSubjectIds() throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler, 128, ignored -> {}, ignored -> {});
            final var owner = broker.admit("test.pc.lifecycle.scopes");
            owner.activate();

            final ParameterControllerLifecycleEvents events = new ParameterControllerLifecycleEvents();
            events.attachEventBroker(broker);

            final RecordingDispatchSupport support = new RecordingDispatchSupport(events);
            final PhysicsAuthoringRuntime authoring =
                    new PhysicsAuthoringRuntime(write -> {}, support.resolver, (src, desc) -> {});
            final Object scene = new Object();
            final Object track = new Object();
            final Object model = new Object();

            final List<ParameterControllerLifecycleEvent> recorded = new CopyOnWriteArrayList<>();
            final List<String> phases = new CopyOnWriteArrayList<>();
            final AtomicReference<CountDownLatch> afterLatch = new AtomicReference<>(new CountDownLatch(1));
            subscribeRecorder(broker, owner.key(), recorded, phases, afterLatch, null);

            // ANIMATION_TRACK scope
            support.upsertControllerForTrack(
                    (id, m) -> {}, authoring, MODEL_ID, TRACK_GUID, scene, track, model, controllerSpec("ctrl-track"));
            awaitAfter(afterLatch);
            assertFourPhases(
                    recorded,
                    phases,
                    Operation.UPSERT_CONTROLLER,
                    ScopeKind.ANIMATION_TRACK,
                    TRACK_GUID,
                    List.of("ctrl-track"),
                    List.of("ctrl-track"),
                    Optional.empty(),
                    Optional.empty(),
                    Optional.empty());

            // ANIMATION_SCENE scope
            reset(recorded, phases, afterLatch);
            support.setCalculationOrderForScene(
                    (id, m) -> {},
                    authoring,
                    MODEL_ID,
                    ScopeKind.ANIMATION_SCENE,
                    SCENE_GUID,
                    scene,
                    model,
                    List.of(new ParameterControllers.CalculationOrderUpdate("head-1", true)));
            awaitAfter(afterLatch);
            assertFourPhases(
                    recorded,
                    phases,
                    Operation.SET_CALCULATION_ORDER,
                    ScopeKind.ANIMATION_SCENE,
                    SCENE_GUID,
                    List.of("head-1"),
                    List.of("head-1"),
                    Optional.empty(),
                    Optional.empty(),
                    Optional.of(1));
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void beforeVetoShortCircuitsHostMutationLifecyclePhasesAndDeferredSemanticScope() throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler, 128, ignored -> {}, ignored -> {});
            final var owner = broker.admit("test.pc.lifecycle.veto");
            owner.activate();

            final ParameterControllerLifecycleEvents events = new ParameterControllerLifecycleEvents();
            events.attachEventBroker(broker);

            final RecordingDispatchSupport support = new RecordingDispatchSupport(events);
            final PhysicsAuthoringRuntime authoring =
                    new PhysicsAuthoringRuntime(write -> {}, support.resolver, (src, desc) -> {});
            final Object modelSource = new Object();
            final Object scene = new Object();
            final Object track = new Object();
            final Object model = new Object();

            final List<ParameterControllerLifecycleEvent> recorded = new CopyOnWriteArrayList<>();
            final List<String> phases = new CopyOnWriteArrayList<>();
            final AtomicReference<CountDownLatch> afterLatch = new AtomicReference<>(new CountDownLatch(1));
            subscribeRecorder(broker, owner.key(), recorded, phases, afterLatch, "blocked-by-policy");

            final List<String> semanticPhases = new ArrayList<>();
            final List<Runnable> allWrites = List.of(
                    () -> support.upsertPoint(
                            (id, m) -> {}, authoring, MODEL_ID, modelSource, model, pointSpec("pt-1")),
                    () -> support.removePoint((id, m) -> {}, authoring, MODEL_ID, modelSource, model, "pt-1"),
                    () -> support.upsertController(
                            (id, m) -> {}, authoring, MODEL_ID, modelSource, model, controllerSpec("c-1")),
                    () -> support.removeController((id, m) -> {}, authoring, MODEL_ID, modelSource, model, "c-1"),
                    () -> support.movePoint(
                            (id, m) -> {},
                            authoring,
                            MODEL_ID,
                            modelSource,
                            model,
                            "pt-1",
                            new ParameterControllers.PointPosition(null, null, new Point2(0.0F, 0.0F))),
                    () -> support.convertToLineController(
                            (id, m) -> {}, authoring, MODEL_ID, modelSource, model, "s-1", "e-1"),
                    () -> support.splitLineController((id, m) -> {}, authoring, MODEL_ID, modelSource, model, "l-1"),
                    () -> support.reverseLineControllerDirection(
                            (id, m) -> {}, authoring, MODEL_ID, modelSource, model, "l-1"),
                    () -> support.setCalculationOrder(
                            (id, m) -> {},
                            authoring,
                            MODEL_ID,
                            modelSource,
                            model,
                            List.of(new ParameterControllers.CalculationOrderUpdate("h-1", true))),
                    () -> support.importJson((id, m) -> {}, authoring, MODEL_ID, modelSource, model, "{}"),
                    () -> support.removeControllerForTrack(
                            (id, m) -> {}, authoring, MODEL_ID, TRACK_GUID, scene, track, model, "c-1"),
                    () -> support.setCalculationOrderForScene(
                            (id, m) -> {},
                            authoring,
                            MODEL_ID,
                            ScopeKind.ANIMATION_SCENE,
                            SCENE_GUID,
                            scene,
                            model,
                            List.of(new ParameterControllers.CalculationOrderUpdate("h-1", true))));

            for (final Runnable write : allWrites) {
                recorded.clear();
                phases.clear();
                semanticPhases.clear();
                final ParameterControllerVetoedException thrown = assertThrows(
                        ParameterControllerVetoedException.class,
                        () -> DeferredSemanticLifecycleScope.withDeferredSemantic(
                                admitted -> {
                                    semanticPhases.add("SEMANTIC_BEFORE");
                                    final boolean confirmed = admitted.getAsBoolean();
                                    semanticPhases.add(confirmed ? "SEMANTIC_AFTER_OK" : "SEMANTIC_AFTER_FAIL");
                                },
                                () -> {
                                    write.run();
                                    return null;
                                }));
                assertTrue(thrown.getMessage().contains("blocked-by-policy"));
                assertEquals(List.of("BeforeVeto"), phases);
                assertTrue(semanticPhases.isEmpty(), "Deferred semantic lifecycle must not start when vetoed");
            }
            assertEquals(0, support.hostMutationCount.get(), "Vetoed writes must never mutate host state");
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void deferredSemanticLifecycleStartsOnlyAfterBeforeVetoAdmitsAndValidationRunsBeforeVeto() throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler, 128, ignored -> {}, ignored -> {});
            final var owner = broker.admit("test.pc.lifecycle.order");
            owner.activate();

            final ParameterControllerLifecycleEvents events = new ParameterControllerLifecycleEvents();
            events.attachEventBroker(broker);

            final RecordingDispatchSupport support = new RecordingDispatchSupport(events);
            final PhysicsAuthoringRuntime authoring =
                    new PhysicsAuthoringRuntime(write -> {}, support.resolver, (src, desc) -> {});
            final Object modelSource = new Object();
            final Object model = new Object();

            final List<String> timeline = new CopyOnWriteArrayList<>();
            broker.subscribe(
                    owner.key(),
                    ParameterControllerLifecycleEvent.BeforeVeto.class,
                    e -> timeline.add("PC_BEFORE_VETO"));
            broker.subscribe(
                    owner.key(), ParameterControllerLifecycleEvent.Before.class, e -> timeline.add("PC_BEFORE"));

            // Validation failure must throw before BeforeVeto is published.
            assertThrows(
                    IllegalArgumentException.class,
                    () -> support.removePoint((id, m) -> {}, authoring, MODEL_ID, modelSource, model, "   "));
            assertTrue(timeline.isEmpty(), "Invalid arguments must fail before BeforeVeto");

            // Allowed write: PC_BEFORE_VETO -> SEMANTIC_BEFORE -> PC_BEFORE -> HOST -> SEMANTIC_AFTER_OK.
            DeferredSemanticLifecycleScope.withDeferredSemantic(
                    admitted -> {
                        timeline.add("SEMANTIC_BEFORE");
                        final boolean confirmed = admitted.getAsBoolean();
                        timeline.add(confirmed ? "SEMANTIC_AFTER_OK" : "SEMANTIC_AFTER_FAIL");
                    },
                    () -> {
                        support.removePoint((id, m) -> {}, authoring, MODEL_ID, modelSource, model, "pt-1");
                        return null;
                    });

            assertEquals(List.of("PC_BEFORE_VETO", "SEMANTIC_BEFORE", "PC_BEFORE", "SEMANTIC_AFTER_OK"), timeline);
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void hostFailureAfterBeforePublishesAfterWithSucceededFalseAndNoOnPhase() throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler, 128, ignored -> {}, ignored -> {});
            final var owner = broker.admit("test.pc.lifecycle.failure");
            owner.activate();

            final ParameterControllerLifecycleEvents events = new ParameterControllerLifecycleEvents();
            events.attachEventBroker(broker);

            final RecordingDispatchSupport support = new RecordingDispatchSupport(events);
            support.failNextHostMutation = true;
            final PhysicsAuthoringRuntime authoring =
                    new PhysicsAuthoringRuntime(write -> {}, support.resolver, (src, desc) -> {});

            final List<ParameterControllerLifecycleEvent> recorded = new CopyOnWriteArrayList<>();
            final List<String> phases = new CopyOnWriteArrayList<>();
            final AtomicReference<CountDownLatch> afterLatch = new AtomicReference<>(new CountDownLatch(1));
            subscribeRecorder(broker, owner.key(), recorded, phases, afterLatch, null);

            assertThrows(
                    IllegalStateException.class,
                    () -> support.removeController(
                            (id, m) -> {}, authoring, MODEL_ID, new Object(), new Object(), "ctrl-fail"));
            awaitAfter(afterLatch);

            assertEquals(List.of("BeforeVeto", "Before", "After"), phases);
            final ParameterControllerLifecycleEvent.After after =
                    (ParameterControllerLifecycleEvent.After) recorded.get(recorded.size() - 1);
            assertFalse(after.succeeded());
            assertEquals(Operation.REMOVE_CONTROLLER, after.operation());
            assertEquals(List.of("ctrl-fail"), after.controllerGuids());
        } finally {
            scheduler.shutdown();
        }
    }

    private static void subscribeRecorder(
            final RuntimeEventBroker broker,
            final PluginEventOwnerKey owner,
            final List<ParameterControllerLifecycleEvent> recorded,
            final List<String> phases,
            final AtomicReference<CountDownLatch> afterLatch,
            final String vetoReason) {
        broker.subscribe(owner, ParameterControllerLifecycleEvent.BeforeVeto.class, e -> {
            recorded.add(e);
            phases.add("BeforeVeto");
            if (vetoReason != null) {
                e.cancel(vetoReason);
            }
        });
        broker.subscribe(owner, ParameterControllerLifecycleEvent.Before.class, e -> {
            recorded.add(e);
            phases.add("Before");
        });
        broker.subscribe(owner, ParameterControllerLifecycleEvent.On.class, e -> {
            recorded.add(e);
            phases.add("On");
        });
        broker.subscribe(owner, ParameterControllerLifecycleEvent.After.class, e -> {
            recorded.add(e);
            phases.add("After");
            afterLatch.get().countDown();
        });
    }

    private static void reset(
            final List<ParameterControllerLifecycleEvent> recorded,
            final List<String> phases,
            final AtomicReference<CountDownLatch> afterLatch) {
        recorded.clear();
        phases.clear();
        afterLatch.set(new CountDownLatch(1));
    }

    private static void awaitAfter(final AtomicReference<CountDownLatch> afterLatch) throws InterruptedException {
        assertTrue(afterLatch.get().await(5, TimeUnit.SECONDS), "Timed out waiting for After phase");
    }

    private static void assertFourPhases(
            final List<ParameterControllerLifecycleEvent> recorded,
            final List<String> phases,
            final Operation operation,
            final ScopeKind scopeKind,
            final String subjectId,
            final List<String> expectedBeforeGuids,
            final List<String> expectedAfterGuids,
            final Optional<String> expectedBeforePointGuid,
            final Optional<String> expectedAfterPointGuid,
            final Optional<Integer> expectedCalcOrderCount) {
        assertEquals(List.of("BeforeVeto", "Before", "On", "After"), phases);
        assertEquals(4, recorded.size());

        final var veto = (ParameterControllerLifecycleEvent.BeforeVeto) recorded.get(0);
        final var before = (ParameterControllerLifecycleEvent.Before) recorded.get(1);
        final var on = (ParameterControllerLifecycleEvent.On) recorded.get(2);
        final var after = (ParameterControllerLifecycleEvent.After) recorded.get(3);

        for (final ParameterControllerLifecycleEvent event : recorded) {
            assertEquals(operation, event.operation());
            assertEquals(MODEL_ID, event.modelIdentity());
            assertEquals(scopeKind, event.scopeKind());
            assertEquals(subjectId, event.subjectId());
            assertEquals(expectedCalcOrderCount, event.calculationOrderCount());
        }
        assertEquals(expectedBeforeGuids, veto.controllerGuids());
        assertEquals(expectedBeforeGuids, before.controllerGuids());
        assertEquals(expectedAfterGuids, on.controllerGuids());
        assertEquals(expectedAfterGuids, after.controllerGuids());
        assertEquals(expectedBeforePointGuid, veto.pointGuid());
        assertEquals(expectedBeforePointGuid, before.pointGuid());
        assertEquals(expectedAfterPointGuid, on.pointGuid());
        assertEquals(expectedAfterPointGuid, after.pointGuid());
        assertTrue(after.succeeded());
    }

    private static ParameterControllers.PointSpec pointSpec(final String guid) {
        return new ParameterControllers.PointSpec(
                guid, ParameterControllerPointKind.INSTANT_DRAG, null, null, new Point2(0.0F, 0.0F));
    }

    private static ParameterControllers.ControllerSpec controllerSpec(final String guid) {
        return new ParameterControllers.ControllerSpec(
                guid, "CtrlA", ParameterControllerKind.SINGLE_POINT, true, List.of(), null);
    }

    private static final class RecordingDispatchSupport {
        final VerifiedMemberResolver resolver = minimalResolver();
        final AtomicInteger hostMutationCount = new AtomicInteger();
        final ParameterControllerWriteDispatchSupport delegate;
        boolean failNextHostMutation;

        RecordingDispatchSupport(final ParameterControllerLifecycleEvents lifecycleEvents) {
            final ParameterControllerHostSupport hostSupport =
                    new ParameterControllerHostSupport(new ParameterControllerContext(resolver));
            final ParameterControllerAuthoringOps authoringOps = new ParameterControllerAuthoringOps(hostSupport);
            this.delegate = new ParameterControllerWriteDispatchSupport(
                    hostSupport,
                    authoringOps,
                    new RecordingWriteExecutor(),
                    modelSource -> new ParameterControllerHostSupport.SceneAndTrack(new Object(), new Object()));
            this.delegate.bindLifecycleEvents(lifecycleEvents);
        }

        private static VerifiedMemberResolver minimalResolver() {
            return TestVerifiedResolvers.create(
                    "5.3.05",
                    "fixture",
                    Set.of("cubism.editor-model.objects.read"),
                    Map.of("cubism.editor-model.objects.read", List.of("cubism.editor-model.objects.read.dummy")),
                    List.of(EditorTestFixtures.method(
                            "cubism.editor-model.objects.read.dummy",
                            Object.class,
                            "toString",
                            "()Ljava/lang/String;")),
                    ParameterControllerLifecycleEventsTest.class.getClassLoader());
        }

        String upsertPoint(
                final dev.turboism.adapter.cubism.editor.host.EditorModelGuard modelGuard,
                final PhysicsAuthoringRuntime authoringRuntime,
                final String identity,
                final Object modelSource,
                final Object model,
                final ParameterControllers.PointSpec spec) {
            return delegate.upsertPoint(modelGuard, authoringRuntime, identity, modelSource, model, spec);
        }

        void movePoint(
                final dev.turboism.adapter.cubism.editor.host.EditorModelGuard modelGuard,
                final PhysicsAuthoringRuntime authoringRuntime,
                final String identity,
                final Object modelSource,
                final Object model,
                final String pointGuid,
                final ParameterControllers.PointPosition position) {
            delegate.movePoint(modelGuard, authoringRuntime, identity, modelSource, model, pointGuid, position);
        }

        void removePoint(
                final dev.turboism.adapter.cubism.editor.host.EditorModelGuard modelGuard,
                final PhysicsAuthoringRuntime authoringRuntime,
                final String identity,
                final Object modelSource,
                final Object model,
                final String pointGuid) {
            delegate.removePoint(modelGuard, authoringRuntime, identity, modelSource, model, pointGuid);
        }

        void upsertController(
                final dev.turboism.adapter.cubism.editor.host.EditorModelGuard modelGuard,
                final PhysicsAuthoringRuntime authoringRuntime,
                final String identity,
                final Object modelSource,
                final Object model,
                final ParameterControllers.ControllerSpec spec) {
            delegate.upsertController(modelGuard, authoringRuntime, identity, modelSource, model, spec);
        }

        void upsertControllerForTrack(
                final dev.turboism.adapter.cubism.editor.host.EditorModelGuard modelGuard,
                final PhysicsAuthoringRuntime authoringRuntime,
                final String identity,
                final String trackGuid,
                final Object scene,
                final Object track,
                final Object model,
                final ParameterControllers.ControllerSpec spec) {
            delegate.upsertControllerForTrack(
                    modelGuard, authoringRuntime, identity, trackGuid, scene, track, model, spec);
        }

        void removeController(
                final dev.turboism.adapter.cubism.editor.host.EditorModelGuard modelGuard,
                final PhysicsAuthoringRuntime authoringRuntime,
                final String identity,
                final Object modelSource,
                final Object model,
                final String markerId) {
            delegate.removeController(modelGuard, authoringRuntime, identity, modelSource, model, markerId);
        }

        void removeControllerForTrack(
                final dev.turboism.adapter.cubism.editor.host.EditorModelGuard modelGuard,
                final PhysicsAuthoringRuntime authoringRuntime,
                final String identity,
                final String trackGuid,
                final Object scene,
                final Object track,
                final Object model,
                final String markerId) {
            delegate.removeControllerForTrack(
                    modelGuard, authoringRuntime, identity, trackGuid, scene, track, model, markerId);
        }

        void importJson(
                final dev.turboism.adapter.cubism.editor.host.EditorModelGuard modelGuard,
                final PhysicsAuthoringRuntime authoringRuntime,
                final String identity,
                final Object modelSource,
                final Object model,
                final String json) {
            delegate.importJson(modelGuard, authoringRuntime, identity, modelSource, model, json);
        }

        String convertToLineController(
                final dev.turboism.adapter.cubism.editor.host.EditorModelGuard modelGuard,
                final PhysicsAuthoringRuntime authoringRuntime,
                final String identity,
                final Object modelSource,
                final Object model,
                final String startControllerGuid,
                final String endControllerGuid) {
            return delegate.convertToLineController(
                    modelGuard, authoringRuntime, identity, modelSource, model, startControllerGuid, endControllerGuid);
        }

        List<String> splitLineController(
                final dev.turboism.adapter.cubism.editor.host.EditorModelGuard modelGuard,
                final PhysicsAuthoringRuntime authoringRuntime,
                final String identity,
                final Object modelSource,
                final Object model,
                final String lineControllerGuid) {
            return delegate.splitLineController(
                    modelGuard, authoringRuntime, identity, modelSource, model, lineControllerGuid);
        }

        String reverseLineControllerDirection(
                final dev.turboism.adapter.cubism.editor.host.EditorModelGuard modelGuard,
                final PhysicsAuthoringRuntime authoringRuntime,
                final String identity,
                final Object modelSource,
                final Object model,
                final String lineControllerGuid) {
            return delegate.reverseLineControllerDirection(
                    modelGuard, authoringRuntime, identity, modelSource, model, lineControllerGuid);
        }

        void setCalculationOrder(
                final dev.turboism.adapter.cubism.editor.host.EditorModelGuard modelGuard,
                final PhysicsAuthoringRuntime authoringRuntime,
                final String identity,
                final Object modelSource,
                final Object model,
                final List<ParameterControllers.CalculationOrderUpdate> order) {
            delegate.setCalculationOrder(modelGuard, authoringRuntime, identity, modelSource, model, order);
        }

        void setCalculationOrderForScene(
                final dev.turboism.adapter.cubism.editor.host.EditorModelGuard modelGuard,
                final PhysicsAuthoringRuntime authoringRuntime,
                final String identity,
                final ScopeKind scopeKind,
                final String subjectId,
                final Object scene,
                final Object model,
                final List<ParameterControllers.CalculationOrderUpdate> order) {
            delegate.setCalculationOrderForScene(
                    modelGuard, authoringRuntime, identity, scopeKind, subjectId, scene, model, order);
        }

        private void recordOrFail() {
            if (failNextHostMutation) {
                failNextHostMutation = false;
                throw new IllegalStateException("Simulated host write failure");
            }
            hostMutationCount.incrementAndGet();
        }

        private final class RecordingWriteExecutor implements ParameterControllerWriteDispatchSupport.WriteExecutor {
            @Override
            public String upsertPointOnEdt(
                    final dev.turboism.adapter.cubism.editor.host.EditorModelGuard modelGuard,
                    final PhysicsAuthoringRuntime authoringRuntime,
                    final String identity,
                    final Object track,
                    final Object model,
                    final ParameterControllers.PointSpec spec) {
                recordOrFail();
                return spec.pointGuid() != null ? spec.pointGuid() : "generated-point-1";
            }

            @Override
            public void movePointOnEdt(
                    final dev.turboism.adapter.cubism.editor.host.EditorModelGuard modelGuard,
                    final PhysicsAuthoringRuntime authoringRuntime,
                    final String identity,
                    final Object track,
                    final Object model,
                    final String pointGuid,
                    final ParameterControllers.PointPosition position) {
                recordOrFail();
            }

            @Override
            public void removePointOnEdt(
                    final dev.turboism.adapter.cubism.editor.host.EditorModelGuard modelGuard,
                    final PhysicsAuthoringRuntime authoringRuntime,
                    final String identity,
                    final Object track,
                    final Object model,
                    final String pointGuid) {
                recordOrFail();
            }

            @Override
            public String upsertControllerOnEdt(
                    final dev.turboism.adapter.cubism.editor.host.EditorModelGuard modelGuard,
                    final PhysicsAuthoringRuntime authoringRuntime,
                    final String identity,
                    final Object scene,
                    final Object track,
                    final Object model,
                    final ParameterControllers.ControllerSpec spec) {
                recordOrFail();
                return spec.controllerGuid() != null ? spec.controllerGuid() : "generated-ctrl-1";
            }

            @Override
            public void removeControllerOnEdt(
                    final dev.turboism.adapter.cubism.editor.host.EditorModelGuard modelGuard,
                    final PhysicsAuthoringRuntime authoringRuntime,
                    final String identity,
                    final Object scene,
                    final Object track,
                    final Object model,
                    final String markerId) {
                recordOrFail();
            }

            @Override
            public void importJsonOnEdt(
                    final dev.turboism.adapter.cubism.editor.host.EditorModelGuard modelGuard,
                    final PhysicsAuthoringRuntime authoringRuntime,
                    final String identity,
                    final Object track,
                    final Object model,
                    final String json) {
                recordOrFail();
            }

            @Override
            public String convertToLineControllerOnEdt(
                    final dev.turboism.adapter.cubism.editor.host.EditorModelGuard modelGuard,
                    final PhysicsAuthoringRuntime authoringRuntime,
                    final String identity,
                    final Object scene,
                    final Object track,
                    final Object model,
                    final String startControllerGuid,
                    final String endControllerGuid) {
                recordOrFail();
                return "line-ctrl-1";
            }

            @Override
            public List<String> splitLineControllerOnEdt(
                    final dev.turboism.adapter.cubism.editor.host.EditorModelGuard modelGuard,
                    final PhysicsAuthoringRuntime authoringRuntime,
                    final String identity,
                    final Object scene,
                    final Object track,
                    final Object model,
                    final String lineControllerGuid) {
                recordOrFail();
                return List.of("split-left", "split-right");
            }

            @Override
            public String reverseLineControllerDirectionOnEdt(
                    final dev.turboism.adapter.cubism.editor.host.EditorModelGuard modelGuard,
                    final PhysicsAuthoringRuntime authoringRuntime,
                    final String identity,
                    final Object scene,
                    final Object track,
                    final Object model,
                    final String lineControllerGuid) {
                recordOrFail();
                return "reversed-line-1";
            }

            @Override
            public void setCalculationOrderOnEdt(
                    final dev.turboism.adapter.cubism.editor.host.EditorModelGuard modelGuard,
                    final PhysicsAuthoringRuntime authoringRuntime,
                    final String identity,
                    final Object scene,
                    final Object model,
                    final List<ParameterControllers.CalculationOrderUpdate> order) {
                recordOrFail();
            }
        }
    }
}
