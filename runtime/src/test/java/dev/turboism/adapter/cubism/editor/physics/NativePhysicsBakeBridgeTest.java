package dev.turboism.adapter.cubism.editor.physics;

import static dev.turboism.adapter.cubism.editor.EditorTestFixtures.internal;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.editor.host.EditorModelGuard;
import dev.turboism.adapter.cubism.optimization.baking.AnimationBakingBridge;
import dev.turboism.core.event.PluginEventBus;
import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.runtime.RuntimeScheduler;
import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.contract.StaticSelector;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.mapping.verification.resolver.VerifiedMethodCallSite;
import dev.turboism.mapping.verification.selector.EditorPhysicsBakeSelectorContract;
import dev.turboism.permissions.PermissionChecker;
import dev.turboism.sdk.cubism.event.PhysicsBakeLifecycleEvent;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.PhysicsSettings;
import dev.turboism.testkit.RuntimeTestKit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;

final class NativePhysicsBakeBridgeTest {

    @Test
    void failsClosedWhenPhysicsBakeCapabilityIsUnverified() {
        final FakeHost host = new FakeHost();
        final VerifiedMemberResolver unverified = host.resolver(Set.of("cubism.editor-model.physics.read"));
        final var request = defaultRequest(false, PhysicsSettings.CurveMode.OPTIMAL_CURVE, false);

        assertThrows(
                UnsupportedOperationException.class,
                () -> NativePhysicsBakeBridge.bake(
                        unverified, (id, m) -> {}, null, "model-1", host.modelSource, host.model, request));
        assertFalse(AnimationBakingBridge.isBakingActive());
        assertEquals(0, host.editMode.beginCount);
    }

    @Test
    void publishesPhysicsBakeLifecycleEventsForSyncAsyncVetoSuccessAndSubmitFailure() throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        final ExecutorService worker = Executors.newSingleThreadExecutor();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            final RuntimeEventBroker.Owner owner = broker.admit("test.physics-bake.lifecycle");
            owner.activate();
            final PluginEventBus bus = new PluginEventBus(broker, owner.key(), PermissionChecker.allowAll());
            final List<PhysicsBakeLifecycleEvent> recorded = new CopyOnWriteArrayList<>();
            final AtomicBoolean vetoNext = new AtomicBoolean(true);
            final AtomicReference<CountDownLatch> afterLatch = new AtomicReference<>(new CountDownLatch(1));

            bus.subscribe(PhysicsBakeLifecycleEvent.BeforeVeto.class, event -> {
                recorded.add(event);
                if (vetoNext.get()) {
                    event.cancel("bake-blocked");
                }
            });
            bus.subscribe(PhysicsBakeLifecycleEvent.Before.class, recorded::add);
            bus.subscribe(PhysicsBakeLifecycleEvent.On.class, recorded::add);
            bus.subscribe(PhysicsBakeLifecycleEvent.After.class, event -> {
                recorded.add(event);
                afterLatch.get().countDown();
            });

            final PhysicsBakeLifecycleEvents events = new PhysicsBakeLifecycleEvents();
            events.attachEventBroker(broker);
            final FakeHost host = new FakeHost();
            final VerifiedMemberResolver resolver =
                    host.resolver(Set.of(EditorPhysicsBakeSelectorContract.CAPABILITY_ID));
            final var request = defaultRequest(false, PhysicsSettings.CurveMode.OPTIMAL_CURVE, false);

            // 1. Sync veto short-circuits with zero host mutation and zero Before/On/After.
            final IllegalStateException syncVeto = assertThrows(
                    IllegalStateException.class,
                    () -> NativePhysicsBakeBridge.bake(
                            resolver, (id, m) -> {}, null, "model-1", host.modelSource, host.model, request, events));
            assertTrue(syncVeto.getMessage().contains("bake-blocked"));
            assertEquals(0, host.editMode.beginCount);
            assertEquals(1, recorded.size());
            assertTrue(recorded.get(0) instanceof PhysicsBakeLifecycleEvent.BeforeVeto);
            recorded.clear();

            // 2. Async veto returns failed future with zero Before/On/After.
            final CompletableFuture<PhysicsSettings.PhysicsBakeResult> vetoedAsync = NativePhysicsBakeBridge.bakeAsync(
                    resolver, (id, m) -> {}, null, "model-1", host.modelSource, host.model, request, worker, events);
            assertTrue(vetoedAsync.isCompletedExceptionally());
            assertEquals(1, recorded.size());
            assertTrue(recorded.get(0) instanceof PhysicsBakeLifecycleEvent.BeforeVeto);
            recorded.clear();

            // 3. Sync success emits Before -> On -> After(succeeded=true) with parameter/keyframe counts.
            vetoNext.set(false);
            afterLatch.set(new CountDownLatch(1));
            final PhysicsSettings.PhysicsBakeResult syncResult = NativePhysicsBakeBridge.bake(
                    resolver, (id, m) -> {}, null, "model-1", host.modelSource, host.model, request, events);
            assertTrue(afterLatch.get().await(5, TimeUnit.SECONDS), "Expected sync After event");
            final PhysicsBakeLifecycleEvent.After syncAfter = recorded.stream()
                    .filter(PhysicsBakeLifecycleEvent.After.class::isInstance)
                    .map(PhysicsBakeLifecycleEvent.After.class::cast)
                    .findFirst()
                    .orElseThrow();
            assertEquals(PhysicsBakeLifecycleEvent.Mode.SYNC, syncAfter.mode());
            assertTrue(syncAfter.succeeded());
            assertEquals(syncResult.keyframeCountsByParameter().size(), syncAfter.bakedParameterCount());
            assertEquals(syncResult.totalKeyframesWritten(), syncAfter.totalKeyframesWritten());
            assertEquals(
                    1,
                    recorded.stream()
                            .filter(PhysicsBakeLifecycleEvent.On.class::isInstance)
                            .count());
            recorded.clear();

            // 4. Async success emits Before -> On -> After(succeeded=true).
            afterLatch.set(new CountDownLatch(1));
            final PhysicsSettings.PhysicsBakeResult asyncResult = NativePhysicsBakeBridge.bakeAsync(
                            resolver,
                            (id, m) -> {},
                            null,
                            "model-1",
                            host.modelSource,
                            host.model,
                            request,
                            worker,
                            events)
                    .get(10, TimeUnit.SECONDS);
            assertTrue(afterLatch.get().await(5, TimeUnit.SECONDS), "Expected async After event");
            final PhysicsBakeLifecycleEvent.After asyncAfter = recorded.stream()
                    .filter(PhysicsBakeLifecycleEvent.After.class::isInstance)
                    .map(PhysicsBakeLifecycleEvent.After.class::cast)
                    .findFirst()
                    .orElseThrow();
            assertEquals(PhysicsBakeLifecycleEvent.Mode.ASYNC, asyncAfter.mode());
            assertTrue(asyncAfter.succeeded());
            assertEquals(asyncResult.totalKeyframesWritten(), asyncAfter.totalKeyframesWritten());
            recorded.clear();

            // 5. Async submit failure still publishes paired After(succeeded=false) and no On.
            afterLatch.set(new CountDownLatch(1));
            assertThrows(
                    IllegalStateException.class,
                    () -> NativePhysicsBakeBridge.bakeAsync(
                            resolver,
                            (id, m) -> {},
                            null,
                            "model-1",
                            host.modelSource,
                            host.model,
                            request,
                            command -> {
                                throw new IllegalStateException("executor-rejected");
                            },
                            events));
            assertTrue(afterLatch.get().await(5, TimeUnit.SECONDS), "Expected async submit-failure After event");
            assertEquals(
                    0,
                    recorded.stream()
                            .filter(PhysicsBakeLifecycleEvent.On.class::isInstance)
                            .count());
            final PhysicsBakeLifecycleEvent.After failedAfter = recorded.stream()
                    .filter(PhysicsBakeLifecycleEvent.After.class::isInstance)
                    .map(PhysicsBakeLifecycleEvent.After.class::cast)
                    .findFirst()
                    .orElseThrow();
            assertFalse(failedAfter.succeeded());
        } finally {
            worker.shutdownNow();
            scheduler.shutdown();
        }
    }

    @Test
    void bakesTwoLoopOptimalCurveWithBreathExclusionSceneBackupAndSingleUndo() {
        final FakeHost host = new FakeHost();
        host.movieInfo.loopMotion = false;
        host.sceneTime.frame = 17;
        final VerifiedMemberResolver resolver = host.resolver(Set.of(EditorPhysicsBakeSelectorContract.CAPABILITY_ID));

        final var request = new PhysicsSettings.PhysicsBakeRequest(
                new PhysicsSettings.PhysicsBakeTarget("Anim1", "scene-1", "track-1"),
                Optional.of(0),
                Optional.of(5),
                Set.of(),
                Set.of(),
                Optional.of(30.0),
                false,
                PhysicsSettings.CurveMode.OPTIMAL_CURVE,
                true);

        final PhysicsSettings.PhysicsBakeResult result = NativePhysicsBakeBridge.bake(
                resolver, (id, m) -> {}, null, "model-1", host.modelSource, host.model, request);

        // Two-loop settle pass: Pass 1 = (5 - 0 + 1) + 100 = 106 frames, Pass 2 = 6 frames -> 112 steps.
        assertEquals(112, FakePhysicsControllerCompanion.stepCalls);
        // ParamBreath was excluded (only ParamHairFront and ParamRibbon should be baked).
        assertEquals(
                Set.of(new ParameterId("ParamHairFront"), new ParameterId("ParamRibbon")),
                result.keyframeCountsByParameter().keySet());
        // Optimal curve optimizer invoked once per baked output attribute.
        assertEquals(1, host.hairAttr.sequence.optimizeCount);
        assertEquals(1, host.ribbonAttr.sequence.optimizeCount);
        assertEquals(0, host.breathAttr.sequence.optimizeCount);
        // Optimal curve reduced 6 frames -> 3 points each (simulated by FakeMutableSequenceCompanion).
        assertEquals(3, result.keyframeCountsByParameter().get(new ParameterId("ParamHairFront")));
        assertEquals(6, result.totalKeyframesWritten());

        // Single native Undo step wrapping backup + both output attributes.
        assertEquals(1, host.editMode.beginCount);
        assertEquals(1, host.editMode.endCount);
        assertFalse(host.editMode.lastCanceled);
        // 1 LambdaUndo for _COPY backup + 2 SimpleUndo entries for the 2 baked attributes.
        assertEquals(3, host.editMode.lastEdit.undos.size());
        assertTrue(result.backupSceneGuid().isPresent());
        assertEquals(2, host.animation.scenes.size());
        assertEquals("Scene1_COPY", host.animation.scenes.get(1).sceneName);

        // Playhead & AnimationBakingBridge session restored in finally.
        assertEquals(17, host.sceneTime.frame);
        assertEquals(1, host.sceneTime.setFrameCalls);
        assertFalse(AnimationBakingBridge.isBakingActive());
        assertEquals(1, host.simModel.loadParamsCalls);
    }

    @Test
    void respectsGroupFilterEveryFrameModeAndIncludeBreathToggle() {
        final FakeHost host = new FakeHost();
        host.movieInfo.loopMotion = true;
        final VerifiedMemberResolver resolver = host.resolver(Set.of(EditorPhysicsBakeSelectorContract.CAPABILITY_ID));

        final var request = new PhysicsSettings.PhysicsBakeRequest(
                new PhysicsSettings.PhysicsBakeTarget("Anim1", "scene-1", "track-1"),
                Optional.of(0),
                Optional.of(4),
                Set.of("GroupBreath"),
                Set.of(),
                Optional.of(30.0),
                true,
                PhysicsSettings.CurveMode.EVERY_FRAME,
                false);

        final PhysicsSettings.PhysicsBakeResult result = NativePhysicsBakeBridge.bake(
                resolver, (id, m) -> {}, null, "model-1", host.modelSource, host.model, request);

        // Loop motion: Pass 1 = 5 frames, Pass 2 = 5 frames -> 10 steps.
        assertEquals(10, FakePhysicsControllerCompanion.stepCalls);
        assertEquals(
                Set.of(new ParameterId("ParamBreath")),
                result.keyframeCountsByParameter().keySet());
        assertEquals(0, host.breathAttr.sequence.optimizeCount);
        assertEquals(5, result.totalKeyframesWritten());
        assertTrue(result.backupSceneGuid().isEmpty());
        assertEquals(1, host.editMode.beginCount);
        assertEquals(1, host.editMode.lastEdit.undos.size());
    }

    @Test
    void partialRangeBakePreservesOutOfRangeKeyframesAndOptimizesInDetachedSequence() {
        final FakeHost host = new FakeHost();
        host.movieInfo.startFrame = 0;
        host.movieInfo.duration = 31;
        host.movieInfo.loopMotion = true;
        host.hairAttr.sequence.points.put(2, 0.25);
        host.hairAttr.sequence.handles.put(2, "handle-in-2:handle-out-2");
        host.hairAttr.sequence.curveTypes.put(2, "BEZIER_CUSTOM");
        host.hairAttr.sequence.points.put(12, 9.5);
        host.hairAttr.sequence.points.put(25, -0.75);
        host.hairAttr.sequence.handles.put(25, "handle-in-25:handle-out-25");
        host.hairAttr.sequence.curveTypes.put(25, "STEP");
        final VerifiedMemberResolver resolver = host.resolver(Set.of(EditorPhysicsBakeSelectorContract.CAPABILITY_ID));

        final var request = new PhysicsSettings.PhysicsBakeRequest(
                new PhysicsSettings.PhysicsBakeTarget("Anim1", "scene-1", "track-1"),
                Optional.of(10),
                Optional.of(15),
                Set.of(),
                Set.of(new ParameterId("ParamHairFront")),
                Optional.of(30.0),
                false,
                PhysicsSettings.CurveMode.OPTIMAL_CURVE,
                false);

        final PhysicsSettings.PhysicsBakeResult result = NativePhysicsBakeBridge.bake(
                resolver, (id, m) -> {}, null, "model-1", host.modelSource, host.model, request);

        // Target sequence was neither cleared nor optimized in place; optimization ran on a detached sequence.
        assertEquals(0, host.hairAttr.sequence.clearCount);
        assertEquals(0, host.hairAttr.sequence.optimizeCount);
        assertEquals(1, FakeMutableSequence.detachedInstances.size());
        assertEquals(1, FakeMutableSequence.detachedInstances.get(0).optimizeCount);

        // Out-of-range keyframes, curve types, and Bezier handles remain byte-for-byte identical.
        assertEquals(0.25, host.hairAttr.sequence.points.get(2));
        assertEquals("handle-in-2:handle-out-2", host.hairAttr.sequence.handles.get(2));
        assertEquals("BEZIER_CUSTOM", host.hairAttr.sequence.curveTypes.get(2));
        assertEquals(-0.75, host.hairAttr.sequence.points.get(25));
        assertEquals("handle-in-25:handle-out-25", host.hairAttr.sequence.handles.get(25));
        assertEquals("STEP", host.hairAttr.sequence.curveTypes.get(25));

        // In-range segment [10..15] was reduced from 6 dense frames to 3 optimized keyframes.
        assertTrue(host.hairAttr.sequence.points.containsKey(10));
        assertTrue(host.hairAttr.sequence.points.containsKey(15));
        assertFalse(Double.valueOf(9.5).equals(host.hairAttr.sequence.points.get(12)));
        assertEquals(3, result.keyframeCountsByParameter().get(new ParameterId("ParamHairFront")));
        assertEquals(3, result.totalKeyframesWritten());
        // Total points in target sequence: 2 out-of-range + 3 optimized in-range = 5.
        assertEquals(5, host.hairAttr.sequence.points.size());
        assertEquals(1, host.editMode.beginCount);
        assertEquals(1, host.editMode.endCount);

        // Verify fitted Bezier handles were copied from detached sequence for interior keys
        // while boundary outward-facing handles remain untouched when out-of-range neighbors exist.
        final FakeMutableSequence detached = FakeMutableSequence.detachedInstances.get(0);
        final FakeBezierPt detachedStart = detached.getPoint(10);
        final FakeBezierPt detachedMid = detached.getPoint(13);
        final FakeBezierPt detachedEnd = detached.getPoint(15);
        final FakeBezierPt targetStart = host.hairAttr.sequence.getPoint(10);
        final FakeBezierPt targetMid = host.hairAttr.sequence.getPoint(13);
        final FakeBezierPt targetEnd = host.hairAttr.sequence.getPoint(15);

        // Interior keyframe (13): both prev and next handles match fitted handles byte-for-byte.
        assertCtrlPtEquals(detachedMid.getPrev(), targetMid.getPrev());
        assertCtrlPtEquals(detachedMid.getNext(), targetMid.getNext());

        // Start boundary (10) has out-of-range keyframe at 2: outward prev stays default auto-tangent, inward next
        // copied.
        assertEquals(9.5f, targetStart.getPrev().getPosF());
        assertFalse(targetStart.getPrev().isCorner());
        assertCtrlPtEquals(detachedStart.getNext(), targetStart.getNext());

        // End boundary (15) has out-of-range keyframe at 25: inward prev copied, outward next stays default
        // auto-tangent.
        assertCtrlPtEquals(detachedEnd.getPrev(), targetEnd.getPrev());
        assertEquals(15.5f, targetEnd.getNext().getPosF());
        assertFalse(targetEnd.getNext().isCorner());
    }

    @Test
    void partialRangeBakeCopiesOutwardBoundaryHandleWhenNoOutOfRangeKeyExistsOnThatSide() {
        final FakeHost host = new FakeHost();
        host.movieInfo.startFrame = 0;
        host.movieInfo.duration = 31;
        host.movieInfo.loopMotion = true;
        // Out-of-range keyframe exists ONLY after toFrame (at frame 25), not before fromFrame (10).
        host.hairAttr.sequence.points.put(25, -0.75);
        final VerifiedMemberResolver resolver = host.resolver(Set.of(EditorPhysicsBakeSelectorContract.CAPABILITY_ID));

        final var request = new PhysicsSettings.PhysicsBakeRequest(
                new PhysicsSettings.PhysicsBakeTarget("Anim1", "scene-1", "track-1"),
                Optional.of(10),
                Optional.of(15),
                Set.of(),
                Set.of(new ParameterId("ParamHairFront")),
                Optional.of(30.0),
                false,
                PhysicsSettings.CurveMode.OPTIMAL_CURVE,
                false);

        NativePhysicsBakeBridge.bake(resolver, (id, m) -> {}, null, "model-1", host.modelSource, host.model, request);

        final FakeMutableSequence detached = FakeMutableSequence.detachedInstances.get(0);
        // Start boundary (10) has no out-of-range neighbor before it: BOTH prev and next handles copied.
        assertCtrlPtEquals(
                detached.getPoint(10).getPrev(),
                host.hairAttr.sequence.getPoint(10).getPrev());
        assertCtrlPtEquals(
                detached.getPoint(10).getNext(),
                host.hairAttr.sequence.getPoint(10).getNext());
        // End boundary (15) has out-of-range neighbor at 25: inward prev copied, outward next preserved.
        assertCtrlPtEquals(
                detached.getPoint(15).getPrev(),
                host.hairAttr.sequence.getPoint(15).getPrev());
        assertEquals(15.5f, host.hairAttr.sequence.getPoint(15).getNext().getPosF());
    }

    @Test
    void synchronousBakeRejectsSwingEdtInvocation() throws Exception {
        final FakeHost host = new FakeHost();
        host.movieInfo.loopMotion = true;
        final VerifiedMemberResolver resolver = host.resolver(Set.of(EditorPhysicsBakeSelectorContract.CAPABILITY_ID));
        final var request = defaultRequest(false, PhysicsSettings.CurveMode.OPTIMAL_CURVE, false);

        final AtomicReference<Throwable> thrown = new AtomicReference<>();
        SwingUtilities.invokeAndWait(() -> {
            try {
                NativePhysicsBakeBridge.bake(
                        resolver, (id, m) -> {}, null, "model-1", host.modelSource, host.model, request);
            } catch (final Throwable t) {
                thrown.set(t);
            }
        });

        assertTrue(thrown.get() instanceof IllegalStateException, "Expected IllegalStateException on EDT");
        assertTrue(
                thrown.get().getMessage().contains("bakePhysicsAsync"),
                "Exception message should direct caller to bakePhysicsAsync");
        assertFalse(AnimationBakingBridge.isBakingActive());
        assertEquals(0, host.editMode.beginCount);
        assertEquals(0, FakePhysicsControllerCompanion.stepCalls);
    }

    private static void assertCtrlPtEquals(final FakeBezierCtrlPt expected, final FakeBezierCtrlPt actual) {
        assertEquals(expected.getPosF(), actual.getPosF());
        assertEquals(expected.getDoubleValue(), actual.getDoubleValue());
        assertEquals(expected.isCorner(), actual.isCorner());
    }

    @Test
    void simulationNeverRunsOnSwingEdtWhenCalledFromBackgroundOrEdt() throws Exception {
        final FakeHost host = new FakeHost();
        host.movieInfo.loopMotion = true;
        final VerifiedMemberResolver resolver = host.resolver(Set.of(EditorPhysicsBakeSelectorContract.CAPABILITY_ID));
        final var request = defaultRequest(false, PhysicsSettings.CurveMode.OPTIMAL_CURVE, false);

        // 1. Background caller: Stage 2 runs on the calling background thread, never on EDT.
        NativePhysicsBakeBridge.bake(resolver, (id, m) -> {}, null, "model-1", host.modelSource, host.model, request);
        assertFalse(FakePhysicsControllerCompanion.steppedOnEdt.get());
        assertTrue(FakePhysicsControllerCompanion.stepCalls > 0);

        // 2. Async caller from EDT: Stage 2 runs on worker thread, Stage 3 commits on EDT via invokeLater.
        final FakeHost asyncHost = new FakeHost();
        asyncHost.movieInfo.loopMotion = true;
        final VerifiedMemberResolver asyncResolver =
                asyncHost.resolver(Set.of(EditorPhysicsBakeSelectorContract.CAPABILITY_ID));
        final AtomicReference<CompletableFuture<PhysicsSettings.PhysicsBakeResult>> futureRef = new AtomicReference<>();
        SwingUtilities.invokeAndWait(() -> futureRef.set(NativePhysicsBakeBridge.bakeAsync(
                asyncResolver, (id, m) -> {}, null, "model-1", asyncHost.modelSource, asyncHost.model, request)));
        final PhysicsSettings.PhysicsBakeResult asyncResult = futureRef.get().get(10, TimeUnit.SECONDS);

        assertFalse(FakePhysicsControllerCompanion.steppedOnEdt.get());
        assertTrue(asyncResult.totalKeyframesWritten() > 0);
        assertEquals(1, asyncHost.editMode.beginCount);
        assertEquals(1, asyncHost.editMode.endCount);
        assertFalse(AnimationBakingBridge.isBakingActive());
        assertEquals(1, asyncHost.sceneTime.setFrameCalls);
        assertEquals(1, asyncHost.simModel.loadParamsCalls);
    }

    @Test
    void stage3RevalidatesModelGuardAndRestoresStateWhenModelBecomesStaleDuringSimulation() {
        final FakeHost host = new FakeHost();
        host.movieInfo.loopMotion = true;
        host.sceneTime.frame = 19;
        final VerifiedMemberResolver resolver = host.resolver(Set.of(EditorPhysicsBakeSelectorContract.CAPABILITY_ID));
        final AtomicInteger guardChecks = new AtomicInteger();
        final EditorModelGuard staleAfterSnapshotGuard = (id, m) -> {
            if (guardChecks.incrementAndGet() > 1) {
                throw new IllegalStateException("model closed during simulation");
            }
        };

        assertThrows(
                IllegalStateException.class,
                () -> NativePhysicsBakeBridge.bake(
                        resolver,
                        staleAfterSnapshotGuard,
                        null,
                        "model-1",
                        host.modelSource,
                        host.model,
                        defaultRequest(false, PhysicsSettings.CurveMode.OPTIMAL_CURVE, false)));

        assertEquals(2, guardChecks.get());
        assertEquals(0, host.editMode.beginCount);
        assertEquals(19, host.sceneTime.frame);
        assertEquals(1, host.sceneTime.setFrameCalls);
        assertFalse(AnimationBakingBridge.isBakingActive());
        assertEquals(1, host.simModel.loadParamsCalls);
    }

    @Test
    void asyncCancellationRestoresPlayheadAndBakingSessionWithoutCommitting() throws Exception {
        final FakeHost host = new FakeHost();
        host.movieInfo.loopMotion = true;
        host.sceneTime.frame = 33;
        final VerifiedMemberResolver resolver = host.resolver(Set.of(EditorPhysicsBakeSelectorContract.CAPABILITY_ID));
        final CountDownLatch simulationStarted = new CountDownLatch(1);
        final CountDownLatch allowSimulationFinish = new CountDownLatch(1);
        FakePhysicsControllerCompanion.onStep = () -> {
            simulationStarted.countDown();
            try {
                allowSimulationFinish.await(5, TimeUnit.SECONDS);
            } catch (final InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        };

        final ExecutorService worker = Executors.newSingleThreadExecutor();
        try {
            final CompletableFuture<PhysicsSettings.PhysicsBakeResult> future = NativePhysicsBakeBridge.bakeAsync(
                    resolver,
                    (id, m) -> {},
                    null,
                    "model-1",
                    host.modelSource,
                    host.model,
                    defaultRequest(false, PhysicsSettings.CurveMode.OPTIMAL_CURVE, false),
                    worker);
            assertTrue(simulationStarted.await(5, TimeUnit.SECONDS));
            assertTrue(future.cancel(false));
            allowSimulationFinish.countDown();

            assertThrows(CancellationException.class, () -> future.get(5, TimeUnit.SECONDS));
            // Flush EDT queue so invokeLater cleanup completes deterministically.
            SwingUtilities.invokeAndWait(() -> {});
        } finally {
            FakePhysicsControllerCompanion.onStep = null;
            worker.shutdownNow();
        }

        assertEquals(0, host.editMode.beginCount);
        assertEquals(33, host.sceneTime.frame);
        assertEquals(1, host.sceneTime.setFrameCalls);
        assertFalse(AnimationBakingBridge.isBakingActive());
        assertEquals(1, host.simModel.loadParamsCalls);
    }

    @Test
    void bakeAsyncDoesNotBlockSwingEdtWhileStage2SimulationRuns() throws Exception {
        final FakeHost host = new FakeHost();
        host.movieInfo.loopMotion = true;
        final VerifiedMemberResolver resolver = host.resolver(Set.of(EditorPhysicsBakeSelectorContract.CAPABILITY_ID));
        final CountDownLatch simulationStarted = new CountDownLatch(1);
        final CountDownLatch allowSimulationFinish = new CountDownLatch(1);
        FakePhysicsControllerCompanion.onStep = () -> {
            simulationStarted.countDown();
            try {
                allowSimulationFinish.await(5, TimeUnit.SECONDS);
            } catch (final InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        };

        final ExecutorService worker = Executors.newSingleThreadExecutor();
        try {
            final AtomicReference<CompletableFuture<PhysicsSettings.PhysicsBakeResult>> futureRef =
                    new AtomicReference<>();
            SwingUtilities.invokeAndWait(() -> futureRef.set(NativePhysicsBakeBridge.bakeAsync(
                    resolver,
                    (id, m) -> {},
                    null,
                    "model-1",
                    host.modelSource,
                    host.model,
                    defaultRequest(false, PhysicsSettings.CurveMode.OPTIMAL_CURVE, false),
                    worker)));

            assertTrue(simulationStarted.await(5, TimeUnit.SECONDS));
            assertFalse(futureRef.get().isDone());

            // Prove Swing EDT stays responsive while Stage 2 simulation is paused off-EDT.
            final AtomicBoolean edtResponsive = new AtomicBoolean(false);
            SwingUtilities.invokeAndWait(() -> edtResponsive.set(SwingUtilities.isEventDispatchThread()));
            assertTrue(edtResponsive.get());
            assertFalse(FakePhysicsControllerCompanion.steppedOnEdt.get());

            allowSimulationFinish.countDown();
            final PhysicsSettings.PhysicsBakeResult result = futureRef.get().get(5, TimeUnit.SECONDS);
            assertTrue(result.totalKeyframesWritten() > 0);
            assertEquals(1, host.editMode.beginCount);
            assertEquals(1, host.editMode.endCount);
            assertFalse(AnimationBakingBridge.isBakingActive());
        } finally {
            FakePhysicsControllerCompanion.onStep = null;
            worker.shutdownNow();
        }
    }

    @Test
    void asyncSimulationFailurePropagatesCauseAndRestoresState() throws Exception {
        final FakeHost host = new FakeHost();
        host.movieInfo.loopMotion = true;
        host.sceneTime.frame = 27;
        FakePhysicsControllerCompanion.failOnStep = true;
        final VerifiedMemberResolver resolver = host.resolver(Set.of(EditorPhysicsBakeSelectorContract.CAPABILITY_ID));

        try {
            final CompletableFuture<PhysicsSettings.PhysicsBakeResult> future = NativePhysicsBakeBridge.bakeAsync(
                    resolver,
                    (id, m) -> {},
                    null,
                    "model-1",
                    host.modelSource,
                    host.model,
                    defaultRequest(false, PhysicsSettings.CurveMode.OPTIMAL_CURVE, false));
            final ExecutionException ex = assertThrows(ExecutionException.class, () -> future.get(5, TimeUnit.SECONDS));
            assertTrue(ex.getCause() instanceof RuntimeException);
            assertEquals(0, FakePhysicsControllerCompanion.stepCalls);
            SwingUtilities.invokeAndWait(() -> {});
        } finally {
            FakePhysicsControllerCompanion.failOnStep = false;
        }

        assertEquals(0, host.editMode.beginCount);
        assertEquals(27, host.sceneTime.frame);
        assertEquals(1, host.sceneTime.setFrameCalls);
        assertFalse(AnimationBakingBridge.isBakingActive());
        assertEquals(1, host.simModel.loadParamsCalls);
    }

    @Test
    void restoresPlayheadAndBakingSessionOnSimulationFailure() {
        final FakeHost host = new FakeHost();
        host.sceneTime.frame = 42;
        FakePhysicsControllerCompanion.failOnStep = true;
        final VerifiedMemberResolver resolver = host.resolver(Set.of(EditorPhysicsBakeSelectorContract.CAPABILITY_ID));

        try {
            assertThrows(
                    RuntimeException.class,
                    () -> NativePhysicsBakeBridge.bake(
                            resolver,
                            (id, m) -> {},
                            null,
                            "model-1",
                            host.modelSource,
                            host.model,
                            defaultRequest(false, PhysicsSettings.CurveMode.OPTIMAL_CURVE, false)));
        } finally {
            FakePhysicsControllerCompanion.failOnStep = false;
        }

        // Playhead, model parameters, and AnimationBakingBridge state MUST be restored even on failure.
        assertEquals(42, host.sceneTime.frame);
        assertEquals(1, host.sceneTime.setFrameCalls);
        assertFalse(AnimationBakingBridge.isBakingActive());
        assertEquals(1, host.simModel.loadParamsCalls);
        assertEquals(0, host.editMode.beginCount);
    }

    @Test
    void backupSceneMissingFromSceneDocsAbortsEditGroup() {
        final FakeHost host = new FakeHost();
        host.movieInfo.loopMotion = true;
        host.fileContent.dropAddedSceneDoc = true;
        final VerifiedMemberResolver resolver = host.resolver(Set.of(EditorPhysicsBakeSelectorContract.CAPABILITY_ID));

        assertThrows(
                IllegalStateException.class,
                () -> NativePhysicsBakeBridge.bake(
                        resolver,
                        (id, m) -> {},
                        null,
                        "model-1",
                        host.modelSource,
                        host.model,
                        defaultRequest(false, PhysicsSettings.CurveMode.OPTIMAL_CURVE, true)));

        assertEquals(1, host.editMode.beginCount);
        assertEquals(1, host.editMode.endCount);
        assertTrue(host.editMode.lastCanceled, "failed backup readback must abort native edit group");
        assertFalse(AnimationBakingBridge.isBakingActive());
    }

    @Test
    void droppedKeyframeWriteInEveryFrameModeAbortsEditGroup() {
        final FakeHost host = new FakeHost();
        host.movieInfo.loopMotion = true;
        host.hairAttr.sequence.dropSetDoubleValue = true;
        final VerifiedMemberResolver resolver = host.resolver(Set.of(EditorPhysicsBakeSelectorContract.CAPABILITY_ID));

        assertThrows(
                IllegalStateException.class,
                () -> NativePhysicsBakeBridge.bake(
                        resolver,
                        (id, m) -> {},
                        null,
                        "model-1",
                        host.modelSource,
                        host.model,
                        defaultRequest(false, PhysicsSettings.CurveMode.EVERY_FRAME, false)));

        assertEquals(1, host.editMode.beginCount);
        assertEquals(1, host.editMode.endCount);
        assertTrue(host.editMode.lastCanceled, "dropped keyframe write must abort native edit group");
        assertFalse(AnimationBakingBridge.isBakingActive());
    }

    @Test
    void nullSequencePointsReadbackAbortsWithoutSilentFallback() {
        final FakeHost host = new FakeHost();
        host.movieInfo.loopMotion = true;
        host.hairAttr.sequence.returnNullPoints = true;
        final VerifiedMemberResolver resolver = host.resolver(Set.of(EditorPhysicsBakeSelectorContract.CAPABILITY_ID));

        assertThrows(
                IllegalStateException.class,
                () -> NativePhysicsBakeBridge.bake(
                        resolver,
                        (id, m) -> {},
                        null,
                        "model-1",
                        host.modelSource,
                        host.model,
                        defaultRequest(false, PhysicsSettings.CurveMode.OPTIMAL_CURVE, false)));

        assertEquals(1, host.editMode.beginCount);
        assertEquals(1, host.editMode.endCount);
        assertTrue(host.editMode.lastCanceled, "null ALIAS_SEQ_POINTS must abort instead of falling back");
        assertFalse(AnimationBakingBridge.isBakingActive());
    }

    @Test
    void partialRangeBakeDroppingOutOfRangeKeyframeAbortsEditGroup() {
        final FakeHost host = new FakeHost();
        host.movieInfo.startFrame = 0;
        host.movieInfo.duration = 31;
        host.movieInfo.loopMotion = true;
        host.hairAttr.sequence.points.put(2, 0.25);
        host.hairAttr.sequence.points.put(25, -0.75);
        host.hairAttr.sequence.dropFrameOnForceUpdate = 2;
        final VerifiedMemberResolver resolver = host.resolver(Set.of(EditorPhysicsBakeSelectorContract.CAPABILITY_ID));

        final var request = new PhysicsSettings.PhysicsBakeRequest(
                new PhysicsSettings.PhysicsBakeTarget("Anim1", "scene-1", "track-1"),
                Optional.of(10),
                Optional.of(15),
                Set.of(),
                Set.of(new ParameterId("ParamHairFront")),
                Optional.of(30.0),
                false,
                PhysicsSettings.CurveMode.OPTIMAL_CURVE,
                false);

        final IllegalStateException error = assertThrows(
                IllegalStateException.class,
                () -> NativePhysicsBakeBridge.bake(
                        resolver, (id, m) -> {}, null, "model-1", host.modelSource, host.model, request));

        assertTrue(error.getMessage().contains("out-of-range keyframe"));
        assertEquals(1, host.editMode.beginCount);
        assertEquals(1, host.editMode.endCount);
        assertTrue(host.editMode.lastCanceled, "lost out-of-range keyframe must abort native edit group");
        assertFalse(AnimationBakingBridge.isBakingActive());
    }

    @Test
    void rollbackFailureDuringAbortIsAttachedAsSuppressedToPrimaryReadbackFailure() {
        final FakeHost host = new FakeHost();
        host.movieInfo.loopMotion = true;
        host.hairAttr.sequence.returnNullPoints = true;
        final IllegalStateException rollbackError = new IllegalStateException("edit-end rollback failure");
        host.editMode.endFailure = rollbackError;
        final VerifiedMemberResolver resolver = host.resolver(Set.of(EditorPhysicsBakeSelectorContract.CAPABILITY_ID));

        final IllegalStateException primary = assertThrows(
                IllegalStateException.class,
                () -> NativePhysicsBakeBridge.bake(
                        resolver,
                        (id, m) -> {},
                        null,
                        "model-1",
                        host.modelSource,
                        host.model,
                        defaultRequest(false, PhysicsSettings.CurveMode.OPTIMAL_CURVE, false)));

        assertTrue(primary.getMessage().contains("Physics bake readback failed"));
        assertEquals(1, host.editMode.endCount);
        assertTrue(host.editMode.lastCanceled);
        assertTrue(primary.getSuppressed().length >= 1, "rollback failure must be attached via addSuppressed");
        assertFalse(AnimationBakingBridge.isBakingActive());
    }

    @Test
    void multiParameterMultiFrameEveryFrameBakeWritesExactSimulatedValuesInSingleUndo() {
        final FakeHost host = new FakeHost();
        host.movieInfo.startFrame = 0;
        host.movieInfo.duration = 40;
        host.movieInfo.loopMotion = true;
        for (int frame = 0; frame < 40; frame++) {
            host.angleAttr.sequence.points.put(frame, frame * 0.25);
        }
        final VerifiedMemberResolver resolver = host.resolver(Set.of(EditorPhysicsBakeSelectorContract.CAPABILITY_ID));

        final var request = new PhysicsSettings.PhysicsBakeRequest(
                new PhysicsSettings.PhysicsBakeTarget("Anim1", "scene-1", "track-1"),
                Optional.of(0),
                Optional.of(39),
                Set.of(),
                Set.of(),
                Optional.of(30.0),
                false,
                PhysicsSettings.CurveMode.EVERY_FRAME,
                false);

        final PhysicsSettings.PhysicsBakeResult result = NativePhysicsBakeBridge.bake(
                resolver, (id, m) -> {}, null, "model-1", host.modelSource, host.model, request);

        assertEquals(80, FakePhysicsControllerCompanion.stepCalls);
        assertEquals(40, result.keyframeCountsByParameter().get(new ParameterId("ParamHairFront")));
        assertEquals(40, result.keyframeCountsByParameter().get(new ParameterId("ParamRibbon")));
        assertEquals(80, result.totalKeyframesWritten());
        assertEquals(1, host.editMode.beginCount);
        assertEquals(1, host.editMode.endCount);
        assertFalse(host.editMode.lastCanceled);
        assertEquals(2, host.editMode.lastEdit.undos.size());

        // Pass 1 ran 40 ticks; Pass 2 frame i runs at tick (40 + i + 1) with drive = i * 0.25f.
        for (int frame = 0; frame < 40; frame++) {
            final float expected = (frame * 0.25f) * 0.5f + (40 + frame + 1) * 0.01f;
            assertEquals(expected, host.hairAttr.sequence.points.get(frame), 1e-6);
            assertEquals(expected, host.ribbonAttr.sequence.points.get(frame), 1e-6);
        }
    }

    @Test
    void partialRangeEveryFrameBakePreservesOutOfRangeKeysAndReplacesInRangeKeys() {
        final FakeHost host = new FakeHost();
        host.movieInfo.startFrame = 0;
        host.movieInfo.duration = 25;
        host.movieInfo.loopMotion = true;
        host.hairAttr.sequence.points.put(2, 0.25);
        host.hairAttr.sequence.points.put(12, 9.5);
        host.hairAttr.sequence.points.put(20, -0.75);
        final VerifiedMemberResolver resolver = host.resolver(Set.of(EditorPhysicsBakeSelectorContract.CAPABILITY_ID));

        final var request = new PhysicsSettings.PhysicsBakeRequest(
                new PhysicsSettings.PhysicsBakeTarget("Anim1", "scene-1", "track-1"),
                Optional.of(10),
                Optional.of(14),
                Set.of(),
                Set.of(new ParameterId("ParamHairFront")),
                Optional.of(30.0),
                false,
                PhysicsSettings.CurveMode.EVERY_FRAME,
                false);

        final PhysicsSettings.PhysicsBakeResult result = NativePhysicsBakeBridge.bake(
                resolver, (id, m) -> {}, null, "model-1", host.modelSource, host.model, request);

        assertEquals(0, host.hairAttr.sequence.clearCount);
        assertEquals(0, host.hairAttr.sequence.optimizeCount);
        assertEquals(5, result.totalKeyframesWritten());
        assertEquals(7, host.hairAttr.sequence.points.size());
        assertEquals(0.25, host.hairAttr.sequence.points.get(2));
        assertEquals(-0.75, host.hairAttr.sequence.points.get(20));
        assertFalse(Double.valueOf(9.5).equals(host.hairAttr.sequence.points.get(12)));
        for (int frame = 10; frame <= 14; frame++) {
            assertTrue(host.hairAttr.sequence.points.containsKey(frame));
        }
        assertEquals(1, host.editMode.beginCount);
        assertEquals(1, host.editMode.endCount);
        assertFalse(host.editMode.lastCanceled);
    }

    @Test
    void partialRangeOptimalCurveWithoutOutOfRangeKeysAndEmptyOptimizedPointsFallback() {
        // Case 1: partialRange == true, OPTIMAL_CURVE, but track has no out-of-range keys -> full clear + optimize.
        final FakeHost noOutOfRangeHost = new FakeHost();
        noOutOfRangeHost.movieInfo.startFrame = 0;
        noOutOfRangeHost.movieInfo.duration = 31;
        noOutOfRangeHost.movieInfo.loopMotion = true;
        noOutOfRangeHost.hairAttr.sequence.points.put(12, 4.0);
        final VerifiedMemberResolver resolver1 =
                noOutOfRangeHost.resolver(Set.of(EditorPhysicsBakeSelectorContract.CAPABILITY_ID));
        final var request = new PhysicsSettings.PhysicsBakeRequest(
                new PhysicsSettings.PhysicsBakeTarget("Anim1", "scene-1", "track-1"),
                Optional.of(10),
                Optional.of(15),
                Set.of(),
                Set.of(new ParameterId("ParamHairFront")),
                Optional.of(30.0),
                false,
                PhysicsSettings.CurveMode.OPTIMAL_CURVE,
                false);

        final PhysicsSettings.PhysicsBakeResult result1 = NativePhysicsBakeBridge.bake(
                resolver1,
                (id, m) -> {},
                null,
                "model-1",
                noOutOfRangeHost.modelSource,
                noOutOfRangeHost.model,
                request);

        assertEquals(1, noOutOfRangeHost.hairAttr.sequence.clearCount);
        assertEquals(1, noOutOfRangeHost.hairAttr.sequence.optimizeCount);
        assertEquals(0, FakeMutableSequence.detachedInstances.size());
        assertEquals(3, result1.totalKeyframesWritten());

        // Case 2: partialRange == true, OPTIMAL_CURVE, out-of-range keys exist, but detached optimizer yields empty
        // points -> falls back to every-frame write while preserving out-of-range keys.
        final FakeHost emptyPointsHost = new FakeHost();
        emptyPointsHost.movieInfo.startFrame = 0;
        emptyPointsHost.movieInfo.duration = 31;
        emptyPointsHost.movieInfo.loopMotion = true;
        emptyPointsHost.hairAttr.returnEmptyDetachedPoints = true;
        emptyPointsHost.hairAttr.sequence.points.put(2, 0.25);
        emptyPointsHost.hairAttr.sequence.points.put(25, -0.75);
        final VerifiedMemberResolver resolver2 =
                emptyPointsHost.resolver(Set.of(EditorPhysicsBakeSelectorContract.CAPABILITY_ID));

        final PhysicsSettings.PhysicsBakeResult result2 = NativePhysicsBakeBridge.bake(
                resolver2, (id, m) -> {}, null, "model-1", emptyPointsHost.modelSource, emptyPointsHost.model, request);

        assertEquals(0, emptyPointsHost.hairAttr.sequence.clearCount);
        assertEquals(1, FakeMutableSequence.detachedInstances.size());
        assertEquals(6, result2.totalKeyframesWritten());
        assertEquals(0.25, emptyPointsHost.hairAttr.sequence.points.get(2));
        assertEquals(-0.75, emptyPointsHost.hairAttr.sequence.points.get(25));
        for (int frame = 10; frame <= 15; frame++) {
            assertTrue(emptyPointsHost.hairAttr.sequence.points.containsKey(frame));
        }
    }

    @Test
    void stage3WriteFailureCancelsUndoAndRestoresPlayheadAndSession() {
        final FakeHost host = new FakeHost();
        host.movieInfo.loopMotion = true;
        host.sceneTime.frame = 11;
        host.hairAttr.sequence.failOnSetDouble = true;
        final VerifiedMemberResolver resolver = host.resolver(Set.of(EditorPhysicsBakeSelectorContract.CAPABILITY_ID));

        assertThrows(
                RuntimeException.class,
                () -> NativePhysicsBakeBridge.bake(
                        resolver,
                        (id, m) -> {},
                        null,
                        "model-1",
                        host.modelSource,
                        host.model,
                        defaultRequest(false, PhysicsSettings.CurveMode.EVERY_FRAME, false)));

        assertEquals(1, host.editMode.beginCount);
        assertEquals(1, host.editMode.endCount);
        assertTrue(host.editMode.lastCanceled);
        assertEquals(11, host.sceneTime.frame);
        assertEquals(1, host.sceneTime.setFrameCalls);
        assertFalse(AnimationBakingBridge.isBakingActive());
        assertEquals(1, host.simModel.loadParamsCalls);
    }

    @Test
    void commitCallSitesBindsOnDemandAndClosesAllBoundSitesNormallyAndOnBindFailure() {
        final FakeHost host = new FakeHost();
        final VerifiedMemberResolver resolver = host.resolver(Set.of(EditorPhysicsBakeSelectorContract.CAPABILITY_ID));

        // 1. Full-range EVERY_FRAME binds only seqSetDoubleAuto (1 site) and closes it.
        final List<VerifiedMethodCallSite> fullEveryFrameSites = new ArrayList<>();
        try (NativePhysicsBakeBridge.CommitCallSites sites = new NativePhysicsBakeBridge.CommitCallSites(
                alias -> {
                    final VerifiedMethodCallSite site = resolver.bind(alias);
                    fullEveryFrameSites.add(site);
                    return site;
                },
                false,
                PhysicsSettings.CurveMode.EVERY_FRAME)) {
            assertEquals(1, fullEveryFrameSites.size());
            assertFalse(sites.seqSetDoubleAuto.isClosed());
        }
        assertTrue(fullEveryFrameSites.stream().allMatch(VerifiedMethodCallSite::isClosed));

        // 2. Partial-range EVERY_FRAME binds 2 sites and closes all.
        final List<VerifiedMethodCallSite> partialEveryFrameSites = new ArrayList<>();
        try (NativePhysicsBakeBridge.CommitCallSites sites = new NativePhysicsBakeBridge.CommitCallSites(
                alias -> {
                    final VerifiedMethodCallSite site = resolver.bind(alias);
                    partialEveryFrameSites.add(site);
                    return site;
                },
                true,
                PhysicsSettings.CurveMode.EVERY_FRAME)) {
            assertEquals(2, partialEveryFrameSites.size());
            assertFalse(sites.attrRemoveValueAuto.isClosed());
        }
        assertTrue(partialEveryFrameSites.stream().allMatch(VerifiedMethodCallSite::isClosed));

        // 3. Partial-range OPTIMAL_CURVE binds all 15 sites and closes all.
        final List<VerifiedMethodCallSite> partialOptimalSites = new ArrayList<>();
        try (NativePhysicsBakeBridge.CommitCallSites sites = new NativePhysicsBakeBridge.CommitCallSites(
                alias -> {
                    final VerifiedMethodCallSite site = resolver.bind(alias);
                    partialOptimalSites.add(site);
                    return site;
                },
                true,
                PhysicsSettings.CurveMode.OPTIMAL_CURVE)) {
            assertEquals(15, partialOptimalSites.size());
            assertFalse(sites.bezierCtrlSetCorner.isClosed());
        }
        assertTrue(partialOptimalSites.stream().allMatch(VerifiedMethodCallSite::isClosed));

        // 4. Failure mid-construction closes every already-bound site and rethrows the original failure.
        final List<VerifiedMethodCallSite> partialFailureSites = new ArrayList<>();
        final IllegalStateException boom = new IllegalStateException("bind failure on handle setter");
        final IllegalStateException thrown = assertThrows(
                IllegalStateException.class,
                () -> new NativePhysicsBakeBridge.CommitCallSites(
                        alias -> {
                            if ("cubism.editor-model.bezier-ctrl-point.set-pos".equals(alias)) {
                                throw boom;
                            }
                            final VerifiedMethodCallSite site = resolver.bind(alias);
                            partialFailureSites.add(site);
                            return site;
                        },
                        true,
                        PhysicsSettings.CurveMode.OPTIMAL_CURVE));
        assertEquals(boom, thrown);
        assertEquals(12, partialFailureSites.size());
        assertTrue(partialFailureSites.stream().allMatch(VerifiedMethodCallSite::isClosed));
    }

    @Test
    void highFpsSceneWith30FpsPhysicsEveryFrameEliminatesSawtoothAndWritesOnlySteppedFrames() {
        final FakeHost host = new FakeHost();
        host.movieInfo.startFrame = 0;
        host.movieInfo.duration = 20;
        host.movieInfo.fps = 60.0;
        host.movieInfo.loopMotion = true;
        host.physicsSet.settingFps = 30.0f;
        for (int frame = 0; frame < 20; frame++) {
            host.angleAttr.sequence.points.put(frame, frame * 0.2);
            // Pre-existing large non-zero stale output curve that previously caused frame-to-frame sawtooth.
            host.hairAttr.sequence.points.put(frame, 100.0);
        }
        // Also seed non-default initial parameter value on simModel to verify pre-Pass-1 default reset.
        host.simModel.paramSet.parameters.stream()
                .filter(p -> "ParamHairFront".equals(p.id.value))
                .findFirst()
                .orElseThrow()
                .setValue(77.0f);

        final VerifiedMemberResolver resolver = host.resolver(Set.of(EditorPhysicsBakeSelectorContract.CAPABILITY_ID));
        final var request = new PhysicsSettings.PhysicsBakeRequest(
                new PhysicsSettings.PhysicsBakeTarget("Anim1", "scene-1", "track-1"),
                Optional.of(0),
                Optional.of(19),
                Set.of(),
                Set.of(new ParameterId("ParamHairFront")),
                Optional.empty(),
                false,
                PhysicsSettings.CurveMode.EVERY_FRAME,
                false);

        final PhysicsSettings.PhysicsBakeResult result = NativePhysicsBakeBridge.bake(
                resolver, (id, m) -> {}, null, "model-1", host.modelSource, host.model, request);

        // 20 frames at 60fps with 30fps physics -> 10 steps per pass -> 20 total steps.
        assertEquals(20, FakePhysicsControllerCompanion.stepCalls);
        assertEquals(30.0, result.framesPerSecond(), 1e-6);
        assertEquals(10, result.keyframeCountsByParameter().get(new ParameterId("ParamHairFront")));
        assertEquals(10, result.totalKeyframesWritten());

        // Only stepped odd frames [1, 3, 5, ..., 19] are persisted; non-stepped frames are absent.
        final List<Integer> expectedSteppedFrames = List.of(1, 3, 5, 7, 9, 11, 13, 15, 17, 19);
        assertEquals(expectedSteppedFrames, new ArrayList<>(host.hairAttr.sequence.points.keySet()));

        double previous = Double.NEGATIVE_INFINITY;
        for (int i = 0; i < expectedSteppedFrames.size(); i++) {
            final int frame = expectedSteppedFrames.get(i);
            final double actual = host.hairAttr.sequence.points.get(frame);
            final float expected = (frame * 0.2f) * 0.5f + (10 + i + 1) * 0.01f;
            assertEquals(expected, actual, 1e-5);
            assertTrue(actual > previous, "Stepped physics output must be smooth and monotonic without sawtooth");
            assertTrue(actual < 10.0, "Stale pre-bake value (100.0) must never leak into baked output");
            previous = actual;
        }
    }

    @Test
    void highFpsSceneWith30FpsPhysicsOptimalCurveFullAndPartialRange() {
        // 1. Full-range 60fps/30fps OPTIMAL_CURVE with pre-existing stale output keys.
        final FakeHost fullHost = new FakeHost();
        fullHost.movieInfo.startFrame = 0;
        fullHost.movieInfo.duration = 20;
        fullHost.movieInfo.fps = 60.0;
        fullHost.movieInfo.loopMotion = true;
        fullHost.physicsSet.settingFps = 30.0f;
        for (int frame = 0; frame < 20; frame++) {
            fullHost.angleAttr.sequence.points.put(frame, frame * 0.2);
            fullHost.hairAttr.sequence.points.put(frame, 88.0);
        }
        final VerifiedMemberResolver fullResolver =
                fullHost.resolver(Set.of(EditorPhysicsBakeSelectorContract.CAPABILITY_ID));
        final var fullRequest = new PhysicsSettings.PhysicsBakeRequest(
                new PhysicsSettings.PhysicsBakeTarget("Anim1", "scene-1", "track-1"),
                Optional.of(0),
                Optional.of(19),
                Set.of(),
                Set.of(new ParameterId("ParamHairFront")),
                Optional.empty(),
                false,
                PhysicsSettings.CurveMode.OPTIMAL_CURVE,
                false);

        final PhysicsSettings.PhysicsBakeResult fullResult = NativePhysicsBakeBridge.bake(
                fullResolver, (id, m) -> {}, null, "model-1", fullHost.modelSource, fullHost.model, fullRequest);

        assertEquals(1, fullHost.hairAttr.sequence.optimizeCount);
        assertEquals(3, fullResult.totalKeyframesWritten());
        // FakeMutableSequenceCompanion reduces 10 stepped frames [1, 3, ..., 19] -> [1, 11, 19].
        assertEquals(List.of(1, 11, 19), new ArrayList<>(fullHost.hairAttr.sequence.points.keySet()));
        assertTrue(fullHost.hairAttr.sequence.points.get(1) < fullHost.hairAttr.sequence.points.get(11));
        assertTrue(fullHost.hairAttr.sequence.points.get(11) < fullHost.hairAttr.sequence.points.get(19));

        // 2. Partial-range 60fps/30fps OPTIMAL_CURVE preserves out-of-range keys and optimizes sparse stepped keys.
        final FakeHost partialHost = new FakeHost();
        partialHost.movieInfo.startFrame = 0;
        partialHost.movieInfo.duration = 40;
        partialHost.movieInfo.fps = 60.0;
        partialHost.movieInfo.loopMotion = true;
        partialHost.physicsSet.settingFps = 30.0f;
        for (int frame = 0; frame < 40; frame++) {
            partialHost.angleAttr.sequence.points.put(frame, frame * 0.1);
        }
        partialHost.hairAttr.sequence.points.put(2, 0.25);
        for (int frame = 10; frame <= 19; frame++) {
            partialHost.hairAttr.sequence.points.put(frame, 99.0);
        }
        partialHost.hairAttr.sequence.points.put(35, -0.75);

        final VerifiedMemberResolver partialResolver =
                partialHost.resolver(Set.of(EditorPhysicsBakeSelectorContract.CAPABILITY_ID));
        final var partialRequest = new PhysicsSettings.PhysicsBakeRequest(
                new PhysicsSettings.PhysicsBakeTarget("Anim1", "scene-1", "track-1"),
                Optional.of(10),
                Optional.of(19),
                Set.of(),
                Set.of(new ParameterId("ParamHairFront")),
                Optional.of(30.0),
                false,
                PhysicsSettings.CurveMode.OPTIMAL_CURVE,
                false);

        final PhysicsSettings.PhysicsBakeResult partialResult = NativePhysicsBakeBridge.bake(
                partialResolver,
                (id, m) -> {},
                null,
                "model-1",
                partialHost.modelSource,
                partialHost.model,
                partialRequest);

        assertEquals(0, partialHost.hairAttr.sequence.clearCount);
        assertEquals(1, FakeMutableSequence.detachedInstances.size());
        assertEquals(1, FakeMutableSequence.detachedInstances.get(0).optimizeCount);
        assertEquals(3, partialResult.totalKeyframesWritten());
        assertEquals(0.25, partialHost.hairAttr.sequence.points.get(2));
        assertEquals(-0.75, partialHost.hairAttr.sequence.points.get(35));
        // Detached sequence had 5 stepped frames [11, 13, 15, 17, 19], reduced to [11, 15, 19].
        assertEquals(
                List.of(11, 15, 19),
                new ArrayList<>(
                        FakeMutableSequence.detachedInstances.get(0).points.keySet()));
        assertTrue(partialHost.hairAttr.sequence.points.containsKey(11));
        assertTrue(partialHost.hairAttr.sequence.points.containsKey(15));
        assertTrue(partialHost.hairAttr.sequence.points.containsKey(19));
        assertFalse(partialHost.hairAttr.sequence.points.containsKey(10));
        assertFalse(partialHost.hairAttr.sequence.points.containsKey(12));
        // Boundary outward handles remain untouched at first/last spliced keys when out-of-range neighbors exist.
        assertEquals(10.5f, partialHost.hairAttr.sequence.getPoint(11).getPrev().getPosF());
        assertEquals(19.5f, partialHost.hairAttr.sequence.getPoint(19).getNext().getPosF());
    }

    @Test
    void veryHighFps120SceneWith30FpsPhysicsEveryFrameFullAndPartialRange() {
        final FakeHost host = new FakeHost();
        host.movieInfo.startFrame = 0;
        host.movieInfo.duration = 16;
        host.movieInfo.fps = 120.0;
        host.movieInfo.loopMotion = true;
        for (int frame = 0; frame < 16; frame++) {
            host.angleAttr.sequence.points.put(frame, frame * 0.15);
            host.hairAttr.sequence.points.put(frame, 50.0);
        }
        final VerifiedMemberResolver resolver = host.resolver(Set.of(EditorPhysicsBakeSelectorContract.CAPABILITY_ID));
        final var fullRequest = new PhysicsSettings.PhysicsBakeRequest(
                new PhysicsSettings.PhysicsBakeTarget("Anim1", "scene-1", "track-1"),
                Optional.of(0),
                Optional.of(15),
                Set.of(),
                Set.of(new ParameterId("ParamHairFront")),
                Optional.of(30.0),
                false,
                PhysicsSettings.CurveMode.EVERY_FRAME,
                false);

        final PhysicsSettings.PhysicsBakeResult fullResult = NativePhysicsBakeBridge.bake(
                resolver, (id, m) -> {}, null, "model-1", host.modelSource, host.model, fullRequest);

        // 16 frames at 120fps / 30fps physics -> stepped every 4th frame: [3, 7, 11, 15].
        assertEquals(8, FakePhysicsControllerCompanion.stepCalls);
        assertEquals(4, fullResult.totalKeyframesWritten());
        assertEquals(List.of(3, 7, 11, 15), new ArrayList<>(host.hairAttr.sequence.points.keySet()));
        assertTrue(host.hairAttr.sequence.points.get(3) < host.hairAttr.sequence.points.get(7));
        assertTrue(host.hairAttr.sequence.points.get(7) < host.hairAttr.sequence.points.get(11));
        assertTrue(host.hairAttr.sequence.points.get(11) < host.hairAttr.sequence.points.get(15));

        // Partial range [4..11] preserves out-of-range keys 3 and 15 and writes only stepped frames [7, 11].
        final var partialRequest = new PhysicsSettings.PhysicsBakeRequest(
                new PhysicsSettings.PhysicsBakeTarget("Anim1", "scene-1", "track-1"),
                Optional.of(4),
                Optional.of(11),
                Set.of(),
                Set.of(new ParameterId("ParamHairFront")),
                Optional.of(30.0),
                false,
                PhysicsSettings.CurveMode.EVERY_FRAME,
                false);
        final double preserved3 = host.hairAttr.sequence.points.get(3);
        final double preserved15 = host.hairAttr.sequence.points.get(15);

        final PhysicsSettings.PhysicsBakeResult partialResult = NativePhysicsBakeBridge.bake(
                resolver, (id, m) -> {}, null, "model-1", host.modelSource, host.model, partialRequest);

        assertEquals(2, partialResult.totalKeyframesWritten());
        assertEquals(preserved3, host.hairAttr.sequence.points.get(3));
        assertEquals(preserved15, host.hairAttr.sequence.points.get(15));
        assertTrue(host.hairAttr.sequence.points.containsKey(7));
        assertTrue(host.hairAttr.sequence.points.containsKey(11));
        assertEquals(4, host.hairAttr.sequence.points.size());
    }

    @Test
    void higherPhysicsFps30SceneWith60PhysicsSubstepsEveryFrame() {
        final FakeHost host = new FakeHost();
        host.movieInfo.startFrame = 0;
        host.movieInfo.duration = 10;
        host.movieInfo.fps = 30.0;
        host.movieInfo.loopMotion = true;
        host.physicsSet.settingFps = 60.0f;
        for (int frame = 0; frame < 10; frame++) {
            host.angleAttr.sequence.points.put(frame, frame * 0.5);
            host.hairAttr.sequence.points.put(frame, 42.0);
        }
        final VerifiedMemberResolver resolver = host.resolver(Set.of(EditorPhysicsBakeSelectorContract.CAPABILITY_ID));
        final var request = new PhysicsSettings.PhysicsBakeRequest(
                new PhysicsSettings.PhysicsBakeTarget("Anim1", "scene-1", "track-1"),
                Optional.of(0),
                Optional.of(9),
                Set.of(),
                Set.of(new ParameterId("ParamHairFront")),
                Optional.empty(),
                false,
                PhysicsSettings.CurveMode.EVERY_FRAME,
                false);

        final PhysicsSettings.PhysicsBakeResult result = NativePhysicsBakeBridge.bake(
                resolver, (id, m) -> {}, null, "model-1", host.modelSource, host.model, request);

        // 10 scene frames * 2 physics substeps per frame * 2 passes = 40 steps.
        assertEquals(40, FakePhysicsControllerCompanion.stepCalls);
        assertEquals(60.0, result.framesPerSecond(), 1e-6);
        assertEquals(10, result.totalKeyframesWritten());
        // Pass 1 ran 20 ticks; Pass 2 frame i runs 2 substeps ending at tick (20 + (i + 1) * 2).
        for (int frame = 0; frame < 10; frame++) {
            final float expected = (frame * 0.5f) * 0.5f + (20 + (frame + 1) * 2) * 0.01f;
            assertEquals(expected, host.hairAttr.sequence.points.get(frame), 1e-5);
        }
    }

    @Test
    void singleFrameHighFpsPartialBakeWithoutPhysicsStepFallsBackSafely() {
        // Case 1: Looping 1-frame partial bake at 60fps/30fps -> 0 steps in both Pass 1 and Pass 2.
        // Falls back to default value at fromFrame (10) in both EVERY_FRAME and OPTIMAL_CURVE.
        for (final PhysicsSettings.CurveMode mode : PhysicsSettings.CurveMode.values()) {
            final FakeHost host = new FakeHost();
            host.movieInfo.startFrame = 0;
            host.movieInfo.duration = 30;
            host.movieInfo.fps = 60.0;
            host.movieInfo.loopMotion = true;
            host.hairAttr.sequence.points.put(2, 0.25);
            host.hairAttr.sequence.points.put(10, 88.0);
            host.hairAttr.sequence.points.put(25, -0.75);
            final VerifiedMemberResolver resolver =
                    host.resolver(Set.of(EditorPhysicsBakeSelectorContract.CAPABILITY_ID));
            final var request = new PhysicsSettings.PhysicsBakeRequest(
                    new PhysicsSettings.PhysicsBakeTarget("Anim1", "scene-1", "track-1"),
                    Optional.of(10),
                    Optional.of(10),
                    Set.of(),
                    Set.of(new ParameterId("ParamHairFront")),
                    Optional.of(30.0),
                    false,
                    mode,
                    false);

            final PhysicsSettings.PhysicsBakeResult result = NativePhysicsBakeBridge.bake(
                    resolver, (id, m) -> {}, null, "model-1", host.modelSource, host.model, request);

            assertEquals(0, FakePhysicsControllerCompanion.stepCalls);
            assertEquals(1, result.totalKeyframesWritten());
            assertEquals(0.25, host.hairAttr.sequence.points.get(2));
            assertEquals(-0.75, host.hairAttr.sequence.points.get(25));
            assertEquals(0.0, host.hairAttr.sequence.points.get(10), 1e-6);
            assertEquals(3, host.hairAttr.sequence.points.size());
        }

        // Case 2: Non-looping 1-frame partial bake at 60fps/30fps -> Pass 1 settles 50 steps, Pass 2 has 0 steps.
        // Falls back to settled Pass 1 value at fromFrame (10) even when step only writes outputMap.
        final FakeHost settledHost = new FakeHost();
        FakePhysicsControllerCompanion.writeToParameterValue = false;
        settledHost.movieInfo.startFrame = 0;
        settledHost.movieInfo.duration = 30;
        settledHost.movieInfo.fps = 60.0;
        settledHost.movieInfo.loopMotion = false;
        settledHost.angleAttr.sequence.points.put(10, 2.0);
        settledHost.hairAttr.sequence.points.put(2, 0.25);
        settledHost.hairAttr.sequence.points.put(10, 88.0);
        settledHost.hairAttr.sequence.points.put(25, -0.75);
        final VerifiedMemberResolver settledResolver =
                settledHost.resolver(Set.of(EditorPhysicsBakeSelectorContract.CAPABILITY_ID));
        final var settledRequest = new PhysicsSettings.PhysicsBakeRequest(
                new PhysicsSettings.PhysicsBakeTarget("Anim1", "scene-1", "track-1"),
                Optional.of(10),
                Optional.of(10),
                Set.of(),
                Set.of(new ParameterId("ParamHairFront")),
                Optional.of(30.0),
                false,
                PhysicsSettings.CurveMode.EVERY_FRAME,
                false);

        final PhysicsSettings.PhysicsBakeResult settledResult = NativePhysicsBakeBridge.bake(
                settledResolver,
                (id, m) -> {},
                null,
                "model-1",
                settledHost.modelSource,
                settledHost.model,
                settledRequest);

        // Pass 1 = 101 frames at 60fps -> 50 steps; Pass 2 = 1 frame -> 0 steps.
        assertEquals(50, FakePhysicsControllerCompanion.stepCalls);
        assertEquals(1, settledResult.totalKeyframesWritten());
        final float expectedSettled = 2.0f * 0.5f + 50 * 0.01f;
        assertEquals(expectedSettled, settledHost.hairAttr.sequence.points.get(10), 1e-5);
        assertEquals(0.25, settledHost.hairAttr.sequence.points.get(2));
        assertEquals(-0.75, settledHost.hairAttr.sequence.points.get(25));
    }

    @Test
    void readsPhysicsOutputsFromOutputMapWithoutParameterValueWritebackAndFallsBackWhenUnmapped() {
        // 1. step() writes ONLY to outputMap (never to CParameter.value).
        final FakeHost outputMapOnlyHost = new FakeHost();
        FakePhysicsControllerCompanion.writeToParameterValue = false;
        outputMapOnlyHost.movieInfo.startFrame = 0;
        outputMapOnlyHost.movieInfo.duration = 12;
        outputMapOnlyHost.movieInfo.fps = 60.0;
        outputMapOnlyHost.movieInfo.loopMotion = true;
        for (int frame = 0; frame < 12; frame++) {
            outputMapOnlyHost.angleAttr.sequence.points.put(frame, frame * 0.25);
            outputMapOnlyHost.hairAttr.sequence.points.put(frame, 66.0);
        }
        final VerifiedMemberResolver resolver1 =
                outputMapOnlyHost.resolver(Set.of(EditorPhysicsBakeSelectorContract.CAPABILITY_ID));
        final var request = new PhysicsSettings.PhysicsBakeRequest(
                new PhysicsSettings.PhysicsBakeTarget("Anim1", "scene-1", "track-1"),
                Optional.of(0),
                Optional.of(11),
                Set.of(),
                Set.of(new ParameterId("ParamHairFront")),
                Optional.of(30.0),
                false,
                PhysicsSettings.CurveMode.EVERY_FRAME,
                false);

        final PhysicsSettings.PhysicsBakeResult result1 = NativePhysicsBakeBridge.bake(
                resolver1,
                (id, m) -> {},
                null,
                "model-1",
                outputMapOnlyHost.modelSource,
                outputMapOnlyHost.model,
                request);

        assertEquals(6, result1.totalKeyframesWritten());
        final List<Integer> stepped = List.of(1, 3, 5, 7, 9, 11);
        assertEquals(stepped, new ArrayList<>(outputMapOnlyHost.hairAttr.sequence.points.keySet()));
        for (int i = 0; i < stepped.size(); i++) {
            final int frame = stepped.get(i);
            final float expected = (frame * 0.25f) * 0.5f + (6 + i + 1) * 0.01f;
            assertEquals(expected, outputMapOnlyHost.hairAttr.sequence.points.get(frame), 1e-5);
        }

        // 2. Defensive fallback: step() omits outputMap entry and only updates CParameter.value.
        final FakeHost fallbackHost = new FakeHost();
        FakePhysicsControllerCompanion.writeToOutputMap = false;
        fallbackHost.movieInfo.startFrame = 0;
        fallbackHost.movieInfo.duration = 12;
        fallbackHost.movieInfo.fps = 60.0;
        fallbackHost.movieInfo.loopMotion = true;
        for (int frame = 0; frame < 12; frame++) {
            fallbackHost.angleAttr.sequence.points.put(frame, frame * 0.25);
        }
        final VerifiedMemberResolver resolver2 =
                fallbackHost.resolver(Set.of(EditorPhysicsBakeSelectorContract.CAPABILITY_ID));

        final PhysicsSettings.PhysicsBakeResult result2 = NativePhysicsBakeBridge.bake(
                resolver2, (id, m) -> {}, null, "model-1", fallbackHost.modelSource, fallbackHost.model, request);

        assertEquals(6, result2.totalKeyframesWritten());
        assertEquals(stepped, new ArrayList<>(fallbackHost.hairAttr.sequence.points.keySet()));
        for (int i = 0; i < stepped.size(); i++) {
            final int frame = stepped.get(i);
            final float expected = (frame * 0.25f) * 0.5f + (6 + i + 1) * 0.01f;
            assertEquals(expected, fallbackHost.hairAttr.sequence.points.get(frame), 1e-5);
        }
    }

    private static PhysicsSettings.PhysicsBakeRequest defaultRequest(
            final boolean includeBreath, final PhysicsSettings.CurveMode mode, final boolean backup) {
        return new PhysicsSettings.PhysicsBakeRequest(
                new PhysicsSettings.PhysicsBakeTarget("Anim1", "scene-1", "track-1"),
                Optional.of(0),
                Optional.of(3),
                Set.of(),
                Set.of(),
                Optional.of(30.0),
                includeBreath,
                mode,
                backup);
    }

    // ------------------------------------------------------------------
    // Minimal typed fake host matching EditorPhysicsBakeSelectorContract
    // ------------------------------------------------------------------

    public static final class FakeGuid {
        static final AtomicInteger SEQ = new AtomicInteger(1);
        final String value;

        public FakeGuid() {
            this("generated-guid-" + SEQ.getAndIncrement());
        }

        FakeGuid(final String value) {
            this.value = value;
        }

        public String getGuid() {
            return value;
        }
    }

    public static final class FakeId {
        final String value;

        FakeId(final String value) {
            this.value = value;
        }

        public String getId() {
            return value;
        }
    }

    public enum FakeRenderType {
        NORMAL
    }

    public static final class FakeNoopCallback {
        public static final FakeNoopCallback INSTANCE = new FakeNoopCallback();
    }

    public static final class FakePhysicsEngine {
        int ticks;

        public FakePhysicsEngine() {}
    }

    public static final class FakePhysicsControllerCompanion {
        public static final FakePhysicsControllerCompanion INSTANCE = new FakePhysicsControllerCompanion();
        static int stepCalls;
        static boolean failOnStep;
        static boolean writeToOutputMap = true;
        static boolean writeToParameterValue = true;
        static final AtomicBoolean steppedOnEdt = new AtomicBoolean(false);
        static volatile Runnable onStep;

        @SuppressWarnings("unchecked")
        public void step(
                final FakePhysicsEngine engine,
                final FakePhysicsSettingsSet settingsSet,
                final FakeParameterSet paramSet,
                final Object gravity,
                final Object wind,
                final float dt,
                final Object callback,
                final boolean flag,
                final HashMap<?, ?> outputMap,
                final Object viewer) {
            if (SwingUtilities.isEventDispatchThread()) {
                steppedOnEdt.set(true);
            }
            final Runnable hook = onStep;
            if (hook != null) {
                hook.run();
            }
            if (failOnStep) {
                throw new IllegalStateException("simulated physics failure");
            }
            stepCalls++;
            engine.ticks++;
            final float drive = paramSet.valueOf("ParamAngleX");
            final Map<Object, Object> outputs = (Map<Object, Object>) outputMap;
            for (final FakeParameter param : paramSet.parameters) {
                final String id = param.id.value;
                if ("ParamHairFront".equals(id) || "ParamRibbon".equals(id) || "ParamBreath".equals(id)) {
                    final float value = drive * 0.5f + engine.ticks * 0.01f;
                    if (writeToOutputMap && outputs != null) {
                        outputs.put(param.id, value);
                    }
                    if (writeToParameterValue) {
                        param.setValue(value);
                    }
                }
            }
        }
    }

    public static final class FakeBezierCtrlPt {
        float pos;
        double value;
        boolean corner;

        FakeBezierCtrlPt(final float pos, final double value, final boolean corner) {
            this.pos = pos;
            this.value = value;
            this.corner = corner;
        }

        public float getPosF() {
            return pos;
        }

        public double getDoubleValue() {
            return value;
        }

        public boolean isCorner() {
            return corner;
        }

        public void setPosF(final float pos) {
            this.pos = pos;
        }

        public void setDoubleValue(final double value) {
            this.value = value;
        }

        public void setCorner(final boolean corner) {
            this.corner = corner;
        }
    }

    public static final class FakeBezierPt {
        final int pos;
        final double value;
        final FakeBezierCtrlPt prev;
        final FakeBezierCtrlPt next;

        FakeBezierPt(final int pos, final double value) {
            this(
                    pos,
                    value,
                    new FakeBezierCtrlPt(pos - 0.5f, value, false),
                    new FakeBezierCtrlPt(pos + 0.5f, value, false));
        }

        FakeBezierPt(final int pos, final double value, final FakeBezierCtrlPt prev, final FakeBezierCtrlPt next) {
            this.pos = pos;
            this.value = value;
            this.prev = prev;
            this.next = next;
        }

        public int getPos() {
            return pos;
        }

        public Object getValue() {
            return value;
        }

        public FakeBezierCtrlPt getPrev() {
            return prev;
        }

        public FakeBezierCtrlPt getNext() {
            return next;
        }
    }

    public static final class FakeMutableSequenceCompanion {
        public static final FakeMutableSequenceCompanion INSTANCE = new FakeMutableSequenceCompanion();

        public void optimize(final FakeMutableSequence sequence, final Object progress) {
            sequence.optimizeCount++;
            if (sequence.points.size() > 3) {
                final var entries = new ArrayList<>(sequence.points.entrySet());
                final var reduced = new LinkedHashMap<Integer, Double>();
                final var first = entries.get(0);
                final var middle = entries.get(entries.size() / 2);
                final var last = entries.get(entries.size() - 1);
                reduced.put(first.getKey(), first.getValue());
                reduced.put(middle.getKey(), middle.getValue());
                reduced.put(last.getKey(), last.getValue());
                sequence.points.clear();
                sequence.bezierPoints.clear();
                sequence.points.putAll(reduced);
                for (final var entry : reduced.entrySet()) {
                    final int frame = entry.getKey();
                    final double val = entry.getValue();
                    sequence.curveTypes.put(frame, "SMOOTH");
                    sequence.bezierPoints.put(
                            frame,
                            new FakeBezierPt(
                                    frame,
                                    val,
                                    new FakeBezierCtrlPt(frame - 0.33f, val + 0.125, true),
                                    new FakeBezierCtrlPt(frame + 0.37f, val - 0.25, true)));
                }
            }
        }
    }

    public static final class FakeMutableSequence {
        static final List<FakeMutableSequence> detachedInstances = new CopyOnWriteArrayList<>();

        final Map<Integer, Double> points = new LinkedHashMap<>();
        final Map<Integer, FakeBezierPt> bezierPoints = new LinkedHashMap<>();
        final Map<Integer, String> curveTypes = new LinkedHashMap<>();
        final Map<Integer, String> handles = new LinkedHashMap<>();
        final FakeAttrF ownerAttr;
        final double baseValue;
        int clearCount;
        int optimizeCount;
        int forceUpdateCount;
        boolean dropSetDoubleValue;
        boolean returnNullPoints;
        Integer dropFrameOnForceUpdate;
        boolean failOnSetDouble;

        FakeMutableSequence() {
            this.ownerAttr = null;
            this.baseValue = 0.0;
        }

        public FakeMutableSequence(final FakeAttrF attr, final double baseValue) {
            this.ownerAttr = attr;
            this.baseValue = baseValue;
            detachedInstances.add(this);
        }

        public void clear() {
            clearCount++;
            points.clear();
            bezierPoints.clear();
            curveTypes.clear();
            handles.clear();
        }

        public double getDoubleValue(final int frame) {
            return points.getOrDefault(frame, (double) frame);
        }

        public void setDoubleValueAuto(final int frame, final double value) {
            if (failOnSetDouble) {
                throw new IllegalStateException("simulated stage 3 write failure");
            }
            if (dropSetDoubleValue) {
                return;
            }
            points.put(frame, value);
            bezierPoints.put(frame, new FakeBezierPt(frame, value));
        }

        public String getCurveType(final int frame) {
            return curveTypes.getOrDefault(frame, "LINEAR");
        }

        public void setCurveType(final int frame, final String curveType) {
            curveTypes.put(frame, curveType);
        }

        public FakeBezierPt getPoint(final int frame) {
            final FakeBezierPt existing = bezierPoints.get(frame);
            if (existing != null) {
                return existing;
            }
            final Double val = points.get(frame);
            if (val == null) {
                return null;
            }
            final FakeBezierPt created = new FakeBezierPt(frame, val);
            bezierPoints.put(frame, created);
            return created;
        }

        public Object[] getPoints() {
            if (returnNullPoints) {
                return null;
            }
            if (ownerAttr != null && ownerAttr.returnEmptyDetachedPoints) {
                return new Object[0];
            }
            final FakeBezierPt[] result = new FakeBezierPt[points.size()];
            int i = 0;
            for (final var entry : points.entrySet()) {
                result[i++] = getPoint(entry.getKey());
            }
            return result;
        }

        public void forceUpdate() {
            forceUpdateCount++;
            if (dropFrameOnForceUpdate != null) {
                points.remove(dropFrameOnForceUpdate);
                bezierPoints.remove(dropFrameOnForceUpdate);
            }
        }
    }

    public static final class FakeAttrF {
        final FakeId id;
        final FakeMutableSequence sequence = new FakeMutableSequence();
        boolean returnEmptyDetachedPoints;

        FakeAttrF(final String id) {
            this.id = new FakeId(id);
        }

        public FakeId getId() {
            return id;
        }

        public FakeMutableSequence getValueData() {
            return sequence;
        }

        public int[] getKeyFrames() {
            return sequence.points.keySet().stream().mapToInt(Integer::intValue).toArray();
        }

        public void removeValueAuto(final int frame) {
            sequence.points.remove(frame);
            sequence.bezierPoints.remove(frame);
        }
    }

    public static final class FakeEffectParameter {
        final Object[] attrs;

        FakeEffectParameter(final Object... attrs) {
            this.attrs = attrs;
        }

        public Object[] getAttrs() {
            return attrs;
        }
    }

    public static final class FakeEffectManager {
        final Object[] effects;

        FakeEffectManager(final Object... effects) {
            this.effects = effects;
        }

        public Object[] getEffects() {
            return effects;
        }
    }

    public static final class FakeTrack {
        final FakeGuid guid;
        final FakeEffectManager effectManager;
        final List<FakeTrack> children;

        FakeTrack(final String guid, final FakeEffectManager effectManager, final List<FakeTrack> children) {
            this.guid = new FakeGuid(guid);
            this.effectManager = effectManager;
            this.children = children;
        }

        public FakeGuid getGuid() {
            return guid;
        }

        public List<FakeTrack> getChildren() {
            return children;
        }

        public FakeEffectManager getEffectManager() {
            return effectManager;
        }
    }

    public static final class FakeMovieInfo {
        int startFrame = 0;
        int duration = 10;
        double fps = 30.0;
        boolean loopMotion = false;

        public int getStartFrame() {
            return startFrame;
        }

        public int getDuration() {
            return duration;
        }

        public double getFps() {
            return fps;
        }

        public boolean isLoopMotion() {
            return loopMotion;
        }
    }

    public static final class FakeSceneTime {
        int frame;
        int setFrameCalls;

        public int getFrame() {
            return frame;
        }

        public void setFrame(final int frame) {
            this.frame = frame;
            this.setFrameCalls++;
        }
    }

    public static final class FakeSceneInstance {
        final FakeSceneTime time;

        FakeSceneInstance(final FakeSceneTime time) {
            this.time = time;
        }

        public FakeSceneTime getCurrentTime() {
            return time;
        }
    }

    public static final class FakeSceneSource {
        FakeGuid guid;
        String sceneName;
        final FakeMovieInfo movieInfo;
        final FakeTrack rootTrack;
        final List<FakeSceneInstance> instances;

        FakeSceneSource(
                final String guid,
                final String sceneName,
                final FakeMovieInfo movieInfo,
                final FakeTrack rootTrack,
                final List<FakeSceneInstance> instances) {
            this.guid = new FakeGuid(guid);
            this.sceneName = sceneName;
            this.movieInfo = movieInfo;
            this.rootTrack = rootTrack;
            this.instances = instances;
        }

        public FakeGuid getGuid() {
            return guid;
        }

        public void setGuid(final FakeGuid guid) {
            this.guid = guid;
        }

        public String getSceneName() {
            return sceneName;
        }

        public void setSceneName(final String name) {
            this.sceneName = name;
        }

        public FakeMovieInfo getMovieInfo() {
            return movieInfo;
        }

        public FakeTrack getRootTrack() {
            return rootTrack;
        }

        public List<FakeSceneInstance> getSceneInstances() {
            return instances;
        }

        public FakeSceneSource deepCopy(final Object[] ignored) {
            return new FakeSceneSource(guid.value, sceneName, movieInfo, rootTrack, List.of());
        }
    }

    public interface FakeUndoListener {
        void onUndo(Object event);
    }

    @FunctionalInterface
    public interface FakeAction {
        void run();
    }

    public static final class FakeUndo {
        final String label;
        final List<FakeUndoListener> listeners = new ArrayList<>();

        public FakeUndo(final String label, final Object target, final Object extra) {
            this.label = label;
        }

        public FakeUndo(
                final String label,
                final Object target,
                final FakeAction undoFn,
                final FakeAction redoFn,
                final Object extra) {
            this.label = label;
        }

        public void addListener(final FakeUndoListener listener) {
            listeners.add(listener);
        }
    }

    public static final class FakeGroupUndo {
        final List<Object> undos = new ArrayList<>();

        public boolean addEdit(final Object undo, final boolean flag) {
            undos.add(undo);
            return true;
        }
    }

    public static final class FakeEditMode {
        int beginCount;
        int endCount;
        boolean lastCanceled;
        FakeGroupUndo lastEdit;
        RuntimeException endFailure;

        public FakeGroupUndo beginEdit(final String label) {
            beginCount++;
            lastEdit = new FakeGroupUndo();
            return lastEdit;
        }

        public void endEdit(final boolean cancel, final Object extra) {
            endCount++;
            lastCanceled = cancel;
            if (endFailure != null) {
                throw endFailure;
            }
        }
    }

    public static final class FakeCompletePack {
        int updateProjectCalls;
        int repaintCalls;

        public void updateProject() {
            updateProjectCalls++;
        }

        public void repaintCanvas(final boolean immediate) {
            repaintCalls++;
        }
    }

    public static final class FakeSceneDoc {
        final FakeSceneSource source;
        final FakeEditMode editMode;
        final FakeCompletePack completePack;
        int updateModifiedCalls;

        FakeSceneDoc(final FakeSceneSource source, final FakeEditMode editMode, final FakeCompletePack completePack) {
            this.source = source;
            this.editMode = editMode;
            this.completePack = completePack;
        }

        public FakeSceneSource getSceneSource() {
            return source;
        }

        public FakeEditMode getCurrentEditMode() {
            return editMode;
        }

        public FakeCompletePack getCompletePack() {
            return completePack;
        }

        public void updateModified() {
            updateModifiedCalls++;
        }
    }

    public static final class FakeAnimation {
        final String name;
        final List<FakeSceneSource> scenes = new ArrayList<>();

        FakeAnimation(final String name, final FakeSceneSource scene) {
            this.name = name;
            this.scenes.add(scene);
        }

        public String getName() {
            return name;
        }

        public List<FakeSceneSource> getScenes() {
            return scenes;
        }
    }

    public static final class FakeAnimationFileContent {
        final FakeAnimation animation;
        final List<FakeSceneDoc> sceneDocs = new ArrayList<>();
        boolean dropAddedSceneDoc;

        FakeAnimationFileContent(final FakeAnimation animation, final FakeSceneDoc doc) {
            this.animation = animation;
            this.sceneDocs.add(doc);
        }

        public FakeAnimation getAnimation() {
            return animation;
        }

        public List<FakeSceneDoc> getSceneDocs() {
            return sceneDocs;
        }

        public void addScene(final FakeSceneSource scene, final boolean activate) {
            animation.scenes.add(scene);
            if (!dropAddedSceneDoc) {
                final FakeSceneDoc template = sceneDocs.isEmpty() ? null : sceneDocs.get(0);
                sceneDocs.add(new FakeSceneDoc(
                        scene,
                        template != null ? template.editMode : new FakeEditMode(),
                        template != null ? template.completePack : new FakeCompletePack()));
            }
        }

        public void deleteScene(final FakeSceneDoc doc) {
            sceneDocs.remove(doc);
            animation.scenes.remove(doc.source);
        }
    }

    public static final class FakeProject {
        final List<Object> children;

        FakeProject(final List<Object> children) {
            this.children = children;
        }

        public List<Object> getChildren() {
            return children;
        }
    }

    public static final class FakeModelingDocument {
        final FakeProject project;

        FakeModelingDocument(final FakeProject project) {
            this.project = project;
        }

        public FakeProject getProject() {
            return project;
        }
    }

    public static final class FakeAppCtrl {
        static FakeAppCtrl CURRENT;
        final FakeModelingDocument currentDoc;

        FakeAppCtrl(final FakeModelingDocument currentDoc) {
            this.currentDoc = currentDoc;
        }

        public static FakeAppCtrl getInstance() {
            return CURRENT;
        }

        public FakeModelingDocument getCurrentDocument() {
            return currentDoc;
        }

        public FakeProject getCurrentProject() {
            return currentDoc.getProject();
        }
    }

    public static final class FakeParamSource {
        final FakeGuid guid;
        final float defaultValue;

        FakeParamSource(final String guid, final float defaultValue) {
            this.guid = new FakeGuid(guid);
            this.defaultValue = defaultValue;
        }

        public FakeGuid getGuid() {
            return guid;
        }

        public float getDefaultValue() {
            return defaultValue;
        }
    }

    public static final class FakeParameter {
        final FakeId id;
        final FakeParamSource source;
        float value;

        FakeParameter(final String id, final String guid, final float defaultValue) {
            this.id = new FakeId(id);
            this.source = new FakeParamSource(guid, defaultValue);
            this.value = defaultValue;
        }

        public FakeId getId() {
            return id;
        }

        public FakeParamSource getSource() {
            return source;
        }

        public float getValue() {
            return value;
        }

        public void setValue(final float value) {
            this.value = value;
        }
    }

    public static final class FakeParameterSet {
        final List<FakeParameter> parameters;

        FakeParameterSet(final List<FakeParameter> parameters) {
            this.parameters = parameters;
        }

        public List<FakeParameter> getParameters() {
            return parameters;
        }

        float valueOf(final String id) {
            for (final FakeParameter p : parameters) {
                if (id.equals(p.id.value)) {
                    return p.value;
                }
            }
            return 0f;
        }
    }

    public static final class FakeModel {
        final FakeParameterSet paramSet;
        int loadParamsCalls;

        FakeModel(final FakeParameterSet paramSet) {
            this.paramSet = paramSet;
        }

        public FakeParameterSet getParameterSet() {
            return paramSet;
        }

        public HashMap<Object, Object> saveParameters(final HashMap<Object, Object> target) {
            return target;
        }

        public void loadParameters(final HashMap<Object, Object> saved) {
            loadParamsCalls++;
        }
    }

    public static final class FakePhysicsOutput {
        final FakeGuid dest;

        FakePhysicsOutput(final String destGuid) {
            this.dest = new FakeGuid(destGuid);
        }

        public FakeGuid getDestination() {
            return dest;
        }
    }

    public static final class FakePhysicsGroup {
        final FakeId id;
        final String name;
        final boolean enabled;
        final List<FakePhysicsOutput> outputs;

        FakePhysicsGroup(
                final String id, final String name, final boolean enabled, final List<FakePhysicsOutput> outputs) {
            this.id = new FakeId(id);
            this.name = name;
            this.enabled = enabled;
            this.outputs = outputs;
        }

        public FakeId getId() {
            return id;
        }

        public String getName() {
            return name;
        }

        public boolean getEnable() {
            return enabled;
        }

        public List<FakePhysicsOutput> getOutputs() {
            return outputs;
        }
    }

    public static final class FakePhysicsSettingsSet {
        final List<FakePhysicsGroup> sources;
        float settingFps = 30.0f;

        FakePhysicsSettingsSet(final List<FakePhysicsGroup> sources) {
            this.sources = sources;
        }

        public List<FakePhysicsGroup> getSources() {
            return sources;
        }

        public Object getGravity() {
            return new Object();
        }

        public Object getWind() {
            return new Object();
        }

        public float getSettingFps() {
            return settingFps;
        }
    }

    public static final class FakeModelSource {
        final FakePhysicsSettingsSet physicsSet;
        final FakeModel simModel;

        FakeModelSource(final FakePhysicsSettingsSet physicsSet, final FakeModel simModel) {
            this.physicsSet = physicsSet;
            this.simModel = simModel;
        }

        public FakePhysicsSettingsSet getPhysicsSettingsSourceSet() {
            return physicsSet;
        }

        public FakeModel createModelInstance(final FakeRenderType renderType) {
            return simModel;
        }
    }

    private static final class FakeHost {
        final FakeAttrF angleAttr = new FakeAttrF("live2dParam_ParamAngleX");
        final FakeAttrF hairAttr = new FakeAttrF("live2dParam_ParamHairFront");
        final FakeAttrF ribbonAttr = new FakeAttrF("live2dParam_ParamRibbon");
        final FakeAttrF breathAttr = new FakeAttrF("live2dParam_ParamBreath");
        final FakeMovieInfo movieInfo = new FakeMovieInfo();
        final FakeSceneTime sceneTime = new FakeSceneTime();
        final FakeEditMode editMode = new FakeEditMode();
        final FakeCompletePack completePack = new FakeCompletePack();
        final FakeAnimation animation;
        final FakeAnimationFileContent fileContent;
        final FakeModel simModel;
        final FakePhysicsSettingsSet physicsSet;
        final FakeModelSource modelSource;
        final Object model = new Object();

        FakeHost() {
            FakePhysicsControllerCompanion.stepCalls = 0;
            FakePhysicsControllerCompanion.failOnStep = false;
            FakePhysicsControllerCompanion.writeToOutputMap = true;
            FakePhysicsControllerCompanion.writeToParameterValue = true;
            FakePhysicsControllerCompanion.steppedOnEdt.set(false);
            FakePhysicsControllerCompanion.onStep = null;
            FakeMutableSequence.detachedInstances.clear();
            final FakeTrack modelTrack = new FakeTrack(
                    "track-1",
                    new FakeEffectManager(new FakeEffectParameter(angleAttr, hairAttr, ribbonAttr, breathAttr)),
                    List.of());
            final FakeTrack rootTrack = new FakeTrack("root-1", null, List.of(modelTrack));
            final FakeSceneSource scene = new FakeSceneSource(
                    "scene-1", "Scene1", movieInfo, rootTrack, List.of(new FakeSceneInstance(sceneTime)));
            final FakeSceneDoc sceneDoc = new FakeSceneDoc(scene, editMode, completePack);
            this.animation = new FakeAnimation("Anim1", scene);
            this.fileContent = new FakeAnimationFileContent(animation, sceneDoc);
            final FakeModelingDocument modelingDoc = new FakeModelingDocument(new FakeProject(List.of(fileContent)));
            FakeAppCtrl.CURRENT = new FakeAppCtrl(modelingDoc);

            final FakeParameterSet paramSet = new FakeParameterSet(List.of(
                    new FakeParameter("ParamAngleX", "pg-angle", 0f),
                    new FakeParameter("ParamHairFront", "pg-hair", 0f),
                    new FakeParameter("ParamRibbon", "pg-ribbon", 0f),
                    new FakeParameter("ParamBreath", "pg-breath", 0.5f)));
            this.simModel = new FakeModel(paramSet);
            this.physicsSet = new FakePhysicsSettingsSet(List.of(
                    new FakePhysicsGroup(
                            "GroupHair",
                            "Hair",
                            true,
                            List.of(new FakePhysicsOutput("pg-hair"), new FakePhysicsOutput("pg-ribbon"))),
                    new FakePhysicsGroup("GroupBreath", "Breath", true, List.of(new FakePhysicsOutput("pg-breath"))),
                    new FakePhysicsGroup(
                            "GroupDisabled", "Disabled", false, List.of(new FakePhysicsOutput("pg-hair")))));
            this.modelSource = new FakeModelSource(physicsSet, simModel);
        }

        VerifiedMemberResolver resolver(final Set<String> capabilities) {
            final Map<String, StaticSelector> selectors = new LinkedHashMap<>();
            // Populate every alias in REQUIRED_ALIASES so authorizesFeature passes cleanly.
            for (final String alias : EditorPhysicsBakeSelectorContract.REQUIRED_ALIASES) {
                selectors.put(alias, clazz("t." + alias, alias, internal(Object.class), 1, 0));
            }
            selectors.put(
                    "cubism.editor-model.app-controller.instance",
                    method(
                            "cubism.editor-model.app-controller.instance",
                            FakeAppCtrl.class,
                            "getInstance",
                            "()L" + internal(FakeAppCtrl.class) + ";",
                            9,
                            0));
            selectors.put(
                    "cubism.editor-model.app-controller.current-document",
                    method(
                            "cubism.editor-model.app-controller.current-document",
                            FakeAppCtrl.class,
                            "getCurrentDocument",
                            "()L" + internal(FakeModelingDocument.class) + ";",
                            1,
                            8));
            selectors.put(
                    "cubism.editor-model.app-controller.current-project",
                    method(
                            "cubism.editor-model.app-controller.current-project",
                            FakeAppCtrl.class,
                            "getCurrentProject",
                            "()L" + internal(FakeProject.class) + ";",
                            1,
                            8));
            selectors.put(
                    "cubism.editor-model.project.children",
                    method(
                            "cubism.editor-model.project.children",
                            FakeProject.class,
                            "getChildren",
                            "()Ljava/util/List;",
                            1,
                            8));
            selectors.put(
                    "cubism.editor-model.animation-file-content.class",
                    clazz(
                            "t.afc",
                            "cubism.editor-model.animation-file-content.class",
                            internal(FakeAnimationFileContent.class),
                            1,
                            0));
            selectors.put(
                    "cubism.editor-model.animation-file-content.animation",
                    method(
                            "cubism.editor-model.animation-file-content.animation",
                            FakeAnimationFileContent.class,
                            "getAnimation",
                            "()L" + internal(FakeAnimation.class) + ";",
                            1,
                            8));
            selectors.put(
                    "cubism.editor-model.animation-file-content.scene-docs",
                    method(
                            "cubism.editor-model.animation-file-content.scene-docs",
                            FakeAnimationFileContent.class,
                            "getSceneDocs",
                            "()Ljava/util/List;",
                            1,
                            8));
            selectors.put(
                    "cubism.editor-model.animation-file-content.add-scene",
                    method(
                            "cubism.editor-model.animation-file-content.add-scene",
                            FakeAnimationFileContent.class,
                            "addScene",
                            "(L" + internal(FakeSceneSource.class) + ";Z)V",
                            1,
                            8));
            selectors.put(
                    "cubism.editor-model.animation-file-content.delete-scene",
                    method(
                            "cubism.editor-model.animation-file-content.delete-scene",
                            FakeAnimationFileContent.class,
                            "deleteScene",
                            "(L" + internal(FakeSceneDoc.class) + ";)V",
                            1,
                            8));
            selectors.put(
                    "cubism.editor-model.animation.class",
                    clazz("t.anim", "cubism.editor-model.animation.class", internal(FakeAnimation.class), 1, 0));
            selectors.put(
                    "cubism.editor-model.animation.name",
                    method(
                            "cubism.editor-model.animation.name",
                            FakeAnimation.class,
                            "getName",
                            "()Ljava/lang/String;",
                            1,
                            8));
            selectors.put(
                    "cubism.editor-model.animation.scenes",
                    method(
                            "cubism.editor-model.animation.scenes",
                            FakeAnimation.class,
                            "getScenes",
                            "()Ljava/util/List;",
                            1,
                            8));
            selectors.put(
                    "cubism.editor-model.scene-source.class",
                    clazz("t.scene", "cubism.editor-model.scene-source.class", internal(FakeSceneSource.class), 1, 0));
            selectors.put(
                    "cubism.editor-model.scene-source.guid",
                    method(
                            "cubism.editor-model.scene-source.guid",
                            FakeSceneSource.class,
                            "getGuid",
                            "()L" + internal(FakeGuid.class) + ";",
                            1,
                            8));
            selectors.put(
                    "cubism.editor-model.scene-source.set-guid",
                    method(
                            "cubism.editor-model.scene-source.set-guid",
                            FakeSceneSource.class,
                            "setGuid",
                            "(L" + internal(FakeGuid.class) + ";)V",
                            1,
                            8));
            selectors.put(
                    "cubism.editor-model.scene-source.scene-name",
                    method(
                            "cubism.editor-model.scene-source.scene-name",
                            FakeSceneSource.class,
                            "getSceneName",
                            "()Ljava/lang/String;",
                            1,
                            8));
            selectors.put(
                    "cubism.editor-model.scene-source.set-scene-name",
                    method(
                            "cubism.editor-model.scene-source.set-scene-name",
                            FakeSceneSource.class,
                            "setSceneName",
                            "(Ljava/lang/String;)V",
                            1,
                            8));
            selectors.put(
                    "cubism.editor-model.scene-source.movie-info",
                    method(
                            "cubism.editor-model.scene-source.movie-info",
                            FakeSceneSource.class,
                            "getMovieInfo",
                            "()L" + internal(FakeMovieInfo.class) + ";",
                            1,
                            8));
            selectors.put(
                    "cubism.editor-model.scene-source.root-track",
                    method(
                            "cubism.editor-model.scene-source.root-track",
                            FakeSceneSource.class,
                            "getRootTrack",
                            "()L" + internal(FakeTrack.class) + ";",
                            1,
                            8));
            selectors.put(
                    "cubism.editor-model.scene-source.scene-instances",
                    method(
                            "cubism.editor-model.scene-source.scene-instances",
                            FakeSceneSource.class,
                            "getSceneInstances",
                            "()Ljava/util/List;",
                            1,
                            8));
            selectors.put(
                    "cubism.editor-model.scene-source.deep-copy",
                    method(
                            "cubism.editor-model.scene-source.deep-copy",
                            FakeSceneSource.class,
                            "deepCopy",
                            "([Ljava/lang/Object;)L" + internal(FakeSceneSource.class) + ";",
                            1,
                            8));
            selectors.put(
                    "cubism.editor-model.scene-guid.create",
                    constructor("cubism.editor-model.scene-guid.create", FakeGuid.class, "()V", 1, 0));
            selectors.put(
                    "cubism.editor-model.scene-document.class",
                    clazz("t.sdoc", "cubism.editor-model.scene-document.class", internal(FakeSceneDoc.class), 1, 0));
            selectors.put(
                    "cubism.editor-model.scene-document.scene-source",
                    method(
                            "cubism.editor-model.scene-document.scene-source",
                            FakeSceneDoc.class,
                            "getSceneSource",
                            "()L" + internal(FakeSceneSource.class) + ";",
                            1,
                            8));
            selectors.put(
                    "cubism.editor-model.scene-document.current-edit-mode",
                    method(
                            "cubism.editor-model.scene-document.current-edit-mode",
                            FakeSceneDoc.class,
                            "getCurrentEditMode",
                            "()L" + internal(FakeEditMode.class) + ";",
                            1,
                            8));
            selectors.put(
                    "cubism.editor-model.scene-document.complete-pack",
                    method(
                            "cubism.editor-model.scene-document.complete-pack",
                            FakeSceneDoc.class,
                            "getCompletePack",
                            "()L" + internal(FakeCompletePack.class) + ";",
                            1,
                            8));
            selectors.put(
                    "cubism.editor-model.scene-document.update-modified",
                    method(
                            "cubism.editor-model.scene-document.update-modified",
                            FakeSceneDoc.class,
                            "updateModified",
                            "()V",
                            1,
                            8));
            selectors.put(
                    "cubism.editor-model.scene-instance.class",
                    clazz("t.si", "cubism.editor-model.scene-instance.class", internal(FakeSceneInstance.class), 1, 0));
            selectors.put(
                    "cubism.editor-model.scene-instance.current-time",
                    method(
                            "cubism.editor-model.scene-instance.current-time",
                            FakeSceneInstance.class,
                            "getCurrentTime",
                            "()L" + internal(FakeSceneTime.class) + ";",
                            1,
                            8));
            selectors.put(
                    "cubism.editor-model.scene-time.frame",
                    method("cubism.editor-model.scene-time.frame", FakeSceneTime.class, "getFrame", "()I", 1, 8));
            selectors.put(
                    "cubism.editor-model.scene-time.set-frame",
                    method("cubism.editor-model.scene-time.set-frame", FakeSceneTime.class, "setFrame", "(I)V", 1, 8));
            selectors.put(
                    "cubism.editor-model.movie-info.start-frame",
                    method(
                            "cubism.editor-model.movie-info.start-frame",
                            FakeMovieInfo.class,
                            "getStartFrame",
                            "()I",
                            1,
                            8));
            selectors.put(
                    "cubism.editor-model.movie-info.duration",
                    method("cubism.editor-model.movie-info.duration", FakeMovieInfo.class, "getDuration", "()I", 1, 8));
            selectors.put(
                    "cubism.editor-model.movie-info.fps",
                    method("cubism.editor-model.movie-info.fps", FakeMovieInfo.class, "getFps", "()D", 1, 8));
            selectors.put(
                    "cubism.editor-model.movie-info.loop-motion",
                    method(
                            "cubism.editor-model.movie-info.loop-motion",
                            FakeMovieInfo.class,
                            "isLoopMotion",
                            "()Z",
                            1,
                            8));
            selectors.put(
                    "cubism.editor-model.track-group.class",
                    clazz("t.tg", "cubism.editor-model.track-group.class", internal(FakeTrack.class), 1, 0));
            selectors.put(
                    "cubism.editor-model.track-group.children",
                    method(
                            "cubism.editor-model.track-group.children",
                            FakeTrack.class,
                            "getChildren",
                            "()Ljava/util/List;",
                            1,
                            8));
            selectors.put(
                    "cubism.editor-model.track-source.guid",
                    method(
                            "cubism.editor-model.track-source.guid",
                            FakeTrack.class,
                            "getGuid",
                            "()L" + internal(FakeGuid.class) + ";",
                            1,
                            8));
            selectors.put(
                    "cubism.editor-model.track-source.effect-manager",
                    method(
                            "cubism.editor-model.track-source.effect-manager",
                            FakeTrack.class,
                            "getEffectManager",
                            "()L" + internal(FakeEffectManager.class) + ";",
                            1,
                            8));
            selectors.put(
                    "cubism.editor-model.effect-manager.effects",
                    method(
                            "cubism.editor-model.effect-manager.effects",
                            FakeEffectManager.class,
                            "getEffects",
                            "()[Ljava/lang/Object;",
                            1,
                            8));
            selectors.put(
                    "cubism.editor-model.effect-parameter.class",
                    clazz(
                            "t.ep",
                            "cubism.editor-model.effect-parameter.class",
                            internal(FakeEffectParameter.class),
                            1,
                            0));
            selectors.put(
                    "cubism.editor-model.effect.attrs",
                    method(
                            "cubism.editor-model.effect.attrs",
                            FakeEffectParameter.class,
                            "getAttrs",
                            "()[Ljava/lang/Object;",
                            1,
                            8));
            selectors.put(
                    "cubism.editor-model.attr-f.class",
                    clazz("t.af", "cubism.editor-model.attr-f.class", internal(FakeAttrF.class), 1, 0));
            selectors.put(
                    "cubism.editor-model.attr.id",
                    method(
                            "cubism.editor-model.attr.id",
                            FakeAttrF.class,
                            "getId",
                            "()L" + internal(FakeId.class) + ";",
                            1,
                            8));
            selectors.put(
                    "cubism.editor-model.attr-f.value-data",
                    method(
                            "cubism.editor-model.attr-f.value-data",
                            FakeAttrF.class,
                            "getValueData",
                            "()L" + internal(FakeMutableSequence.class) + ";",
                            1,
                            8));
            selectors.put(
                    "cubism.editor-model.attr.key-frames",
                    method("cubism.editor-model.attr.key-frames", FakeAttrF.class, "getKeyFrames", "()[I", 1, 8));
            selectors.put(
                    "cubism.editor-model.attr.remove-value-auto",
                    method(
                            "cubism.editor-model.attr.remove-value-auto",
                            FakeAttrF.class,
                            "removeValueAuto",
                            "(I)V",
                            1,
                            8));
            selectors.put(
                    "cubism.editor-model.mutable-sequence.class",
                    clazz(
                            "t.ms",
                            "cubism.editor-model.mutable-sequence.class",
                            internal(FakeMutableSequence.class),
                            1,
                            0));
            selectors.put(
                    "cubism.editor-model.mutable-sequence.create",
                    constructor(
                            "cubism.editor-model.mutable-sequence.create",
                            FakeMutableSequence.class,
                            "(L" + internal(FakeAttrF.class) + ";D)V",
                            1,
                            0));
            selectors.put(
                    "cubism.editor-model.mutable-sequence.curve-type",
                    method(
                            "cubism.editor-model.mutable-sequence.curve-type",
                            FakeMutableSequence.class,
                            "getCurveType",
                            "(I)Ljava/lang/String;",
                            1,
                            8));
            selectors.put(
                    "cubism.editor-model.mutable-sequence.set-curve-type",
                    method(
                            "cubism.editor-model.mutable-sequence.set-curve-type",
                            FakeMutableSequence.class,
                            "setCurveType",
                            "(ILjava/lang/String;)V",
                            1,
                            8));
            selectors.put(
                    "cubism.editor-model.mutable-sequence.point",
                    method(
                            "cubism.editor-model.mutable-sequence.point",
                            FakeMutableSequence.class,
                            "getPoint",
                            "(I)L" + internal(FakeBezierPt.class) + ";",
                            1,
                            8));
            selectors.put(
                    "cubism.editor-model.bezier-point.class",
                    clazz("t.bp", "cubism.editor-model.bezier-point.class", internal(FakeBezierPt.class), 1, 0));
            selectors.put(
                    "cubism.editor-model.bezier-point.pos",
                    method("cubism.editor-model.bezier-point.pos", FakeBezierPt.class, "getPos", "()I", 1, 8));
            selectors.put(
                    "cubism.editor-model.bezier-point.value",
                    method(
                            "cubism.editor-model.bezier-point.value",
                            FakeBezierPt.class,
                            "getValue",
                            "()Ljava/lang/Object;",
                            1,
                            8));
            selectors.put(
                    "cubism.editor-model.bezier-point.prev",
                    method(
                            "cubism.editor-model.bezier-point.prev",
                            FakeBezierPt.class,
                            "getPrev",
                            "()L" + internal(FakeBezierCtrlPt.class) + ";",
                            1,
                            8));
            selectors.put(
                    "cubism.editor-model.bezier-point.next",
                    method(
                            "cubism.editor-model.bezier-point.next",
                            FakeBezierPt.class,
                            "getNext",
                            "()L" + internal(FakeBezierCtrlPt.class) + ";",
                            1,
                            8));
            selectors.put(
                    "cubism.editor-model.bezier-ctrl-point.class",
                    clazz(
                            "t.bcp",
                            "cubism.editor-model.bezier-ctrl-point.class",
                            internal(FakeBezierCtrlPt.class),
                            1,
                            0));
            selectors.put(
                    "cubism.editor-model.bezier-ctrl-point.pos",
                    method(
                            "cubism.editor-model.bezier-ctrl-point.pos",
                            FakeBezierCtrlPt.class,
                            "getPosF",
                            "()F",
                            1,
                            8));
            selectors.put(
                    "cubism.editor-model.bezier-ctrl-point.value",
                    method(
                            "cubism.editor-model.bezier-ctrl-point.value",
                            FakeBezierCtrlPt.class,
                            "getDoubleValue",
                            "()D",
                            1,
                            8));
            selectors.put(
                    "cubism.editor-model.bezier-ctrl-point.corner",
                    method(
                            "cubism.editor-model.bezier-ctrl-point.corner",
                            FakeBezierCtrlPt.class,
                            "isCorner",
                            "()Z",
                            1,
                            8));
            selectors.put(
                    "cubism.editor-model.bezier-ctrl-point.set-pos",
                    method(
                            "cubism.editor-model.bezier-ctrl-point.set-pos",
                            FakeBezierCtrlPt.class,
                            "setPosF",
                            "(F)V",
                            1,
                            8));
            selectors.put(
                    "cubism.editor-model.bezier-ctrl-point.set-value",
                    method(
                            "cubism.editor-model.bezier-ctrl-point.set-value",
                            FakeBezierCtrlPt.class,
                            "setDoubleValue",
                            "(D)V",
                            1,
                            8));
            selectors.put(
                    "cubism.editor-model.bezier-ctrl-point.set-corner",
                    method(
                            "cubism.editor-model.bezier-ctrl-point.set-corner",
                            FakeBezierCtrlPt.class,
                            "setCorner",
                            "(Z)V",
                            1,
                            8));
            selectors.put(
                    "cubism.editor-model.mutable-sequence.companion",
                    field(
                            "cubism.editor-model.mutable-sequence.companion",
                            FakeMutableSequenceCompanion.class,
                            "INSTANCE",
                            "L" + internal(FakeMutableSequenceCompanion.class) + ";",
                            25,
                            0));
            selectors.put(
                    "cubism.editor-model.mutable-sequence.optimize-curve",
                    method(
                            "cubism.editor-model.mutable-sequence.optimize-curve",
                            FakeMutableSequenceCompanion.class,
                            "optimize",
                            "(L" + internal(FakeMutableSequence.class) + ";Ljava/lang/Object;)V",
                            1,
                            8));
            selectors.put(
                    "cubism.editor-model.mutable-sequence.clear",
                    method(
                            "cubism.editor-model.mutable-sequence.clear",
                            FakeMutableSequence.class,
                            "clear",
                            "()V",
                            1,
                            8));
            selectors.put(
                    "cubism.editor-model.mutable-sequence.double-value",
                    method(
                            "cubism.editor-model.mutable-sequence.double-value",
                            FakeMutableSequence.class,
                            "getDoubleValue",
                            "(I)D",
                            1,
                            8));
            selectors.put(
                    "cubism.editor-model.mutable-sequence.set-double-value-auto",
                    method(
                            "cubism.editor-model.mutable-sequence.set-double-value-auto",
                            FakeMutableSequence.class,
                            "setDoubleValueAuto",
                            "(ID)V",
                            1,
                            8));
            selectors.put(
                    "cubism.editor-model.mutable-sequence.points",
                    method(
                            "cubism.editor-model.mutable-sequence.points",
                            FakeMutableSequence.class,
                            "getPoints",
                            "()[Ljava/lang/Object;",
                            1,
                            8));
            selectors.put(
                    "cubism.editor-model.mutable-sequence.force-update",
                    method(
                            "cubism.editor-model.mutable-sequence.force-update",
                            FakeMutableSequence.class,
                            "forceUpdate",
                            "()V",
                            1,
                            8));
            selectors.put(
                    "cubism.editor-model.edit-mode-base.begin",
                    method(
                            "cubism.editor-model.edit-mode-base.begin",
                            FakeEditMode.class,
                            "beginEdit",
                            "(Ljava/lang/String;)L" + internal(FakeGroupUndo.class) + ";",
                            1,
                            8));
            selectors.put(
                    "cubism.editor-model.edit-mode-base.end",
                    method(
                            "cubism.editor-model.edit-mode-base.end",
                            FakeEditMode.class,
                            "endEdit",
                            "(ZLjava/lang/Object;)V",
                            1,
                            8));
            selectors.put(
                    "cubism.editor-model.simple-undo.create",
                    constructor(
                            "cubism.editor-model.simple-undo.create",
                            FakeUndo.class,
                            "(Ljava/lang/String;Ljava/lang/Object;Ljava/lang/Object;)V",
                            1,
                            0));
            selectors.put(
                    "cubism.editor-model.lambda-undo.create",
                    constructor(
                            "cubism.editor-model.lambda-undo.create",
                            FakeUndo.class,
                            "(Ljava/lang/String;Ljava/lang/Object;L"
                                    + internal(FakeAction.class)
                                    + ";L"
                                    + internal(FakeAction.class)
                                    + ";Ljava/lang/Object;)V",
                            1,
                            0));
            selectors.put(
                    "cubism.editor-model.undo.add",
                    method(
                            "cubism.editor-model.undo.add",
                            FakeGroupUndo.class,
                            "addEdit",
                            "(Ljava/lang/Object;Z)Z",
                            1,
                            8));
            selectors.put(
                    "cubism.editor-model.undo.add-listener",
                    method(
                            "cubism.editor-model.undo.add-listener",
                            FakeUndo.class,
                            "addListener",
                            "(L" + internal(FakeUndoListener.class) + ";)V",
                            1,
                            8));
            selectors.put(
                    "cubism.editor-model.undo-listener.class",
                    clazz("t.ul", "cubism.editor-model.undo-listener.class", internal(FakeUndoListener.class), 1, 0));
            selectors.put(
                    "cubism.editor-model.complete-pack.update-project",
                    method(
                            "cubism.editor-model.complete-pack.update-project",
                            FakeCompletePack.class,
                            "updateProject",
                            "()V",
                            1,
                            8));
            selectors.put(
                    "cubism.editor-model.complete-pack.repaint-canvas",
                    method(
                            "cubism.editor-model.complete-pack.repaint-canvas",
                            FakeCompletePack.class,
                            "repaintCanvas",
                            "(Z)V",
                            1,
                            8));
            selectors.put(
                    "cubism.editor-model.model-source.create-model-instance",
                    method(
                            "cubism.editor-model.model-source.create-model-instance",
                            FakeModelSource.class,
                            "createModelInstance",
                            "(L" + internal(FakeRenderType.class) + ";)L" + internal(FakeModel.class) + ";",
                            1,
                            8));
            selectors.put(
                    "cubism.editor-model.render-type.normal",
                    field(
                            "cubism.editor-model.render-type.normal",
                            FakeRenderType.class,
                            "NORMAL",
                            "L" + internal(FakeRenderType.class) + ";",
                            25,
                            0));
            selectors.put(
                    "cubism.editor-model.model.save-parameters",
                    method(
                            "cubism.editor-model.model.save-parameters",
                            FakeModel.class,
                            "saveParameters",
                            "(Ljava/util/HashMap;)Ljava/util/HashMap;",
                            1,
                            8));
            selectors.put(
                    "cubism.editor-model.model.load-parameters",
                    method(
                            "cubism.editor-model.model.load-parameters",
                            FakeModel.class,
                            "loadParameters",
                            "(Ljava/util/HashMap;)V",
                            1,
                            8));
            selectors.put(
                    "cubism.editor-model.model.parameter-set",
                    method(
                            "cubism.editor-model.model.parameter-set",
                            FakeModel.class,
                            "getParameterSet",
                            "()L" + internal(FakeParameterSet.class) + ";",
                            1,
                            8));
            selectors.put(
                    "cubism.editor-model.parameter-set.parameters",
                    method(
                            "cubism.editor-model.parameter-set.parameters",
                            FakeParameterSet.class,
                            "getParameters",
                            "()Ljava/util/List;",
                            1,
                            8));
            selectors.put(
                    "cubism.editor-model.parameter.id",
                    method(
                            "cubism.editor-model.parameter.id",
                            FakeParameter.class,
                            "getId",
                            "()L" + internal(FakeId.class) + ";",
                            1,
                            8));
            selectors.put(
                    "cubism.editor-model.parameter.value",
                    method("cubism.editor-model.parameter.value", FakeParameter.class, "getValue", "()F", 1, 8));
            selectors.put(
                    "cubism.editor-model.parameter.set-value",
                    method("cubism.editor-model.parameter.set-value", FakeParameter.class, "setValue", "(F)V", 1, 8));
            selectors.put(
                    "cubism.editor-model.parameter.source",
                    method(
                            "cubism.editor-model.parameter.source",
                            FakeParameter.class,
                            "getSource",
                            "()L" + internal(FakeParamSource.class) + ";",
                            1,
                            8));
            selectors.put(
                    "cubism.editor-model.parameter-source.default",
                    method(
                            "cubism.editor-model.parameter-source.default",
                            FakeParamSource.class,
                            "getDefaultValue",
                            "()F",
                            1,
                            8));
            selectors.put(
                    "cubism.editor-model.parameter-source.guid",
                    method(
                            "cubism.editor-model.parameter-source.guid",
                            FakeParamSource.class,
                            "getGuid",
                            "()L" + internal(FakeGuid.class) + ";",
                            1,
                            8));
            selectors.put(
                    "cubism.editor-model.model-source.physics-settings-source-set",
                    method(
                            "cubism.editor-model.model-source.physics-settings-source-set",
                            FakeModelSource.class,
                            "getPhysicsSettingsSourceSet",
                            "()L" + internal(FakePhysicsSettingsSet.class) + ";",
                            1,
                            8));
            selectors.put(
                    "cubism.editor-model.physics-settings-source-set.sources",
                    method(
                            "cubism.editor-model.physics-settings-source-set.sources",
                            FakePhysicsSettingsSet.class,
                            "getSources",
                            "()Ljava/util/List;",
                            1,
                            8));
            selectors.put(
                    "cubism.editor-model.physics-settings-source-set.gravity",
                    method(
                            "cubism.editor-model.physics-settings-source-set.gravity",
                            FakePhysicsSettingsSet.class,
                            "getGravity",
                            "()Ljava/lang/Object;",
                            1,
                            8));
            selectors.put(
                    "cubism.editor-model.physics-settings-source-set.wind",
                    method(
                            "cubism.editor-model.physics-settings-source-set.wind",
                            FakePhysicsSettingsSet.class,
                            "getWind",
                            "()Ljava/lang/Object;",
                            1,
                            8));
            selectors.put(
                    "cubism.editor-model.physics-settings-source-set.setting-fps",
                    method(
                            "cubism.editor-model.physics-settings-source-set.setting-fps",
                            FakePhysicsSettingsSet.class,
                            "getSettingFps",
                            "()F",
                            1,
                            8));
            selectors.put(
                    "cubism.editor-model.physics-settings-source.id",
                    method(
                            "cubism.editor-model.physics-settings-source.id",
                            FakePhysicsGroup.class,
                            "getId",
                            "()L" + internal(FakeId.class) + ";",
                            1,
                            8));
            selectors.put(
                    "cubism.editor-model.physics-settings-source.name",
                    method(
                            "cubism.editor-model.physics-settings-source.name",
                            FakePhysicsGroup.class,
                            "getName",
                            "()Ljava/lang/String;",
                            1,
                            8));
            selectors.put(
                    "cubism.editor-model.physics-settings-source.enable",
                    method(
                            "cubism.editor-model.physics-settings-source.enable",
                            FakePhysicsGroup.class,
                            "getEnable",
                            "()Z",
                            1,
                            8));
            selectors.put(
                    "cubism.editor-model.physics-settings-source.outputs",
                    method(
                            "cubism.editor-model.physics-settings-source.outputs",
                            FakePhysicsGroup.class,
                            "getOutputs",
                            "()Ljava/util/List;",
                            1,
                            8));
            selectors.put(
                    "cubism.editor-model.physics-output.destination",
                    method(
                            "cubism.editor-model.physics-output.destination",
                            FakePhysicsOutput.class,
                            "getDestination",
                            "()L" + internal(FakeGuid.class) + ";",
                            1,
                            8));
            selectors.put(
                    "cubism.editor-model.physics-controller.companion",
                    field(
                            "cubism.editor-model.physics-controller.companion",
                            FakePhysicsControllerCompanion.class,
                            "INSTANCE",
                            "L" + internal(FakePhysicsControllerCompanion.class) + ";",
                            25,
                            0));
            selectors.put(
                    "cubism.editor-model.physics-controller.step",
                    method(
                            "cubism.editor-model.physics-controller.step",
                            FakePhysicsControllerCompanion.class,
                            "step",
                            "(L"
                                    + internal(FakePhysicsEngine.class)
                                    + ";L"
                                    + internal(FakePhysicsSettingsSet.class)
                                    + ";L"
                                    + internal(FakeParameterSet.class)
                                    + ";Ljava/lang/Object;Ljava/lang/Object;FLjava/lang/Object;ZLjava/util/HashMap;Ljava/lang/Object;)V",
                            1,
                            8));
            selectors.put(
                    "cubism.editor-model.physics-engine.create",
                    constructor("cubism.editor-model.physics-engine.create", FakePhysicsEngine.class, "()V", 1, 0));
            selectors.put(
                    "cubism.editor-model.physics-bake.noop-callback",
                    field(
                            "cubism.editor-model.physics-bake.noop-callback",
                            FakeNoopCallback.class,
                            "INSTANCE",
                            "L" + internal(FakeNoopCallback.class) + ";",
                            25,
                            0));
            selectors.put(
                    "cubism.editor-model.id.value",
                    method("cubism.editor-model.id.value", FakeId.class, "getId", "()Ljava/lang/String;", 1, 8));
            selectors.put(
                    "cubism.editor-model.guid.value",
                    method("cubism.editor-model.guid.value", FakeGuid.class, "getGuid", "()Ljava/lang/String;", 1, 8));

            return TestVerifiedResolvers.create(
                    "5.3.05",
                    EditorPhysicsBakeSelectorContract.ADAPTER_SLICE_ID,
                    capabilities,
                    List.copyOf(selectors.values()),
                    FakeHost.class.getClassLoader());
        }
    }

    private static StaticSelector clazz(
            final String mappingId,
            final String alias,
            final String ownerInternalName,
            final int required,
            final int forbidden) {
        return new StaticSelector(
                mappingId, alias, StaticSelector.Kind.CLASS, ownerInternalName, "", "", required, forbidden);
    }

    private static StaticSelector method(
            final String alias,
            final Class<?> owner,
            final String name,
            final String descriptor,
            final int required,
            final int forbidden) {
        return new StaticSelector(
                "t." + alias,
                alias,
                StaticSelector.Kind.METHOD,
                internal(owner),
                name,
                descriptor,
                required,
                forbidden);
    }

    private static StaticSelector field(
            final String alias,
            final Class<?> owner,
            final String name,
            final String descriptor,
            final int required,
            final int forbidden) {
        return new StaticSelector(
                "t." + alias, alias, StaticSelector.Kind.FIELD, internal(owner), name, descriptor, required, forbidden);
    }

    private static StaticSelector constructor(
            final String alias,
            final Class<?> owner,
            final String descriptor,
            final int required,
            final int forbidden) {
        return new StaticSelector(
                "t." + alias,
                alias,
                StaticSelector.Kind.CONSTRUCTOR,
                internal(owner),
                "<init>",
                descriptor,
                required,
                forbidden);
    }
}
