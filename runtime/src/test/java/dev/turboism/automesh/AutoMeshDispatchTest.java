package dev.turboism.automesh;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.automesh.host.AutoMeshFunnel;
import dev.turboism.automesh.host.AutoMeshResolvedTarget;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.ModelId;
import dev.turboism.sdk.cubism.id.ModelImageId;
import dev.turboism.sdk.cubism.mesh.automesh.AlgorithmParameterDescriptor;
import dev.turboism.sdk.cubism.mesh.automesh.AlgorithmPreset;
import dev.turboism.sdk.cubism.mesh.automesh.AutoMeshAlgorithm;
import dev.turboism.sdk.cubism.mesh.automesh.AutoMeshCompute;
import dev.turboism.sdk.cubism.mesh.automesh.AutoMeshComputeException;
import dev.turboism.sdk.cubism.mesh.automesh.AutoMeshRequest;
import dev.turboism.sdk.cubism.mesh.automesh.AutoMeshResult;
import dev.turboism.sdk.cubism.model.ArtMeshAuthoringSnapshot;
import dev.turboism.sdk.cubism.model.ArtMeshGeometry;
import dev.turboism.sdk.cubism.model.ArtMeshTextureInput;
import dev.turboism.sdk.cubism.model.Point2;
import dev.turboism.sdk.cubism.model.TexturePixels;
import dev.turboism.test.fake.FakeDrawable;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Contracts of the custom auto-mesh dispatch: one native-shaped write, all-or-nothing, isolation.
 *
 * <p>The write port is the Editor contract, so every case asserts what the dispatcher asked the
 * Editor to replace instead of how the Editor replaces it. The adapter's own suite proves the
 * editable-mesh sequence.</p>
 */
class AutoMeshDispatchTest {

    private static final String COMPUTE_THREAD = "automesh-test-compute";
    private static final String UI_THREAD = "automesh-test-ui";
    private static final String PLUGIN_ID = "plugin.test";
    private static final long PLUGIN_GENERATION = 1L;
    private static final long AWAIT_SECONDS = 5L;

    /** Algorithm sleep that outlasts the over-budget timeout of the matching test. */
    private static final Duration OVER_BUDGET_SLEEP = Duration.ofSeconds(5);

    /** Deadline that stops a cancellation-observing test compute after the timeout settles. */
    private static final Duration TOKEN_OBSERVE_BUDGET = Duration.ofSeconds(2);

    private static final AlgorithmParameterDescriptor.DoubleParameter SCALE =
            new AlgorithmParameterDescriptor.DoubleParameter("scale", "Scale", "", 0.0d, 2.0d, 0.1d, 2, 1.0d);
    private static final AlgorithmPreset FINE = new AlgorithmPreset("Fine", Map.of("scale", "1.2"));

    private final AutoMeshAlgorithmCatalog catalog = new AutoMeshAlgorithmCatalog();
    private final FakeAutoMeshWrite write = new FakeAutoMeshWrite();
    private final ExecutorService computeLane =
            Executors.newSingleThreadExecutor(runnable -> thread(runnable, COMPUTE_THREAD));
    private final ExecutorService uiThread = Executors.newSingleThreadExecutor(runnable -> thread(runnable, UI_THREAD));

    private AutoMeshSelectionState selection;

    @BeforeEach
    void setUp() {
        selection = new AutoMeshSelectionState(catalog);
    }

    @AfterEach
    void tearDown() {
        computeLane.shutdownNow();
        uiThread.shutdownNow();
    }

    @Test
    void customRunWritesEveryTargetAsOneEditorOperation() throws Exception {
        final List<AutoMeshRequest> received = new CopyOnWriteArrayList<>();
        select(algorithm((request, cancellation) -> {
            received.add(request);
            return new AutoMeshResult.Success(triangle().withVertexPosition(0, 2.0f, 0.0f), "one");
        }));
        selection.selectPreset(catalog.find("mesh").orElseThrow(), FINE.name());
        final StubDrawable first = new StubDrawable("ArtMesh1");
        final StubDrawable second = new StubDrawable("ArtMesh2");

        final DispatchResult result = await(dispatch().dispatch(selection, targetsOf(first, second)));

        assertEquals(DispatchResult.Status.APPLIED, result.status());
        assertEquals(List.of(new ArtMeshId("ArtMesh1"), new ArtMeshId("ArtMesh2")), result.writtenTargets());
        assertEquals(1, write.calls(), "one selection is one Editor operation");
        assertEquals(2, received.size());
        assertEquals(Map.of("scale", "1.2"), received.get(0).parameterValues());
    }

    @Test
    void twoTargetsOfOneTextureReadThatRasterOnce() throws Exception {
        final List<AutoMeshRequest> received = new CopyOnWriteArrayList<>();
        select(algorithm((request, cancellation) -> {
            received.add(request);
            return new AutoMeshResult.Success(triangle(), "one");
        }));
        final StubDrawable first = new StubDrawable("ArtMesh1");
        final StubDrawable second = new StubDrawable("ArtMesh2");

        final DispatchResult result = await(dispatch()
                .dispatch(
                        selection,
                        List.of(
                                FakeAutoMeshWrite.target(
                                        AutoMeshFunnel.MESH_EDITOR_MODE, first, textureInput("ArtMesh1")),
                                FakeAutoMeshWrite.target(
                                        AutoMeshFunnel.MESH_EDITOR_MODE, second, textureInput("ArtMesh2")))));

        assertEquals(DispatchResult.Status.APPLIED, result.status());
        assertEquals(2, received.size());
        assertEquals(
                1,
                first.textureReads() + second.textureReads(),
                "one texture of one selection is copied once per dispatch");
        assertSame(
                received.get(0).texture().orElseThrow(),
                received.get(1).texture().orElseThrow(),
                "both requests carry the one raster of their shared texture");
    }

    @Test
    void theWriteReceivesTheResolvedTargetsAndEveryLayoutInOrder() throws Exception {
        select(algorithm((request, cancellation) ->
                new AutoMeshResult.Success(request.geometry().withVertexPosition(0, 3.0f, 4.0f), "one")));
        final StubDrawable first = new StubDrawable("ArtMesh1");
        final StubDrawable second = new StubDrawable("ArtMesh2");
        final List<AutoMeshResolvedTarget> targets = targetsOf(first, second);

        await(dispatch().dispatch(selection, targets));

        final AutoMeshWrite<AutoMeshResolvedTarget> requested = write.writes().get(0);
        assertEquals(AutoMeshDispatch.UNDO_LABEL, requested.undoLabel());
        assertEquals(2, requested.targets().size());
        assertSame(targets.get(0), requested.targets().get(0), "the resolved handles reach the write unchanged");
        assertSame(targets.get(1), requested.targets().get(1));
        assertEquals(
                new Point2(3.0f, 4.0f),
                requested.layouts().get(0).geometry().positions().get(0));
        assertEquals(
                new Point2(3.0f, 4.0f),
                requested.layouts().get(1).geometry().positions().get(0));
    }

    @Test
    void requestAndWriteUseSourceBasePositionsInsteadOfCurrentKeyform() throws Exception {
        final ArtMeshGeometry base = new ArtMeshGeometry(
                List.of(new Point2(0.0f, 0.0f), new Point2(4.0f, 0.0f), new Point2(0.0f, 4.0f)),
                triangle().uvs(),
                List.of(0, 1, 2));
        final List<AutoMeshRequest> received = new CopyOnWriteArrayList<>();
        select(algorithm((request, cancellation) -> {
            received.add(request);
            return new AutoMeshResult.Success(request.geometry(), "one");
        }));
        final StubDrawable target = new StubDrawable("ArtMesh1");
        target.currentGeometry = triangle();
        target.sourceGeometry = base;

        final DispatchResult result = await(dispatch().dispatch(selection, targetsOf(target)));

        assertEquals(DispatchResult.Status.APPLIED, result.status());
        assertEquals(base.positions(), received.get(0).geometry().positions());
        assertEquals(
                base.positions(),
                write.writes().get(0).layouts().get(0).geometry().positions());
    }

    @Test
    void batchComputeReceivesEveryTargetInSelectionOrder() throws Exception {
        final List<String> batchTargets = new CopyOnWriteArrayList<>();
        select(algorithm(new AutoMeshCompute() {
            @Override
            public AutoMeshResult compute(
                    final AutoMeshRequest request, final dev.turboism.sdk.plugin.CancellationToken cancellation) {
                throw new AssertionError("the batch override must own this run");
            }

            @Override
            public List<AutoMeshResult> computeBatch(
                    final List<AutoMeshRequest> requests,
                    final dev.turboism.sdk.plugin.CancellationToken cancellation) {
                requests.forEach(request -> batchTargets.add(request.targetId()));
                return requests.stream()
                        .map(request -> (AutoMeshResult) new AutoMeshResult.Success(
                                request.geometry().withVertexPosition(0, 3.0f, 4.0f), "batch"))
                        .toList();
            }
        }));
        final StubDrawable first = new StubDrawable("ArtMesh1");
        final StubDrawable second = new StubDrawable("ArtMesh2");

        final DispatchResult result = await(dispatch().dispatch(selection, targetsOf(first, second)));

        assertEquals(DispatchResult.Status.APPLIED, result.status());
        assertEquals(List.of("ArtMesh1", "ArtMesh2"), batchTargets);
        assertEquals(
                new Point2(3.0f, 4.0f),
                write.writes().get(0).layouts().get(1).geometry().positions().get(0));
    }

    @Test
    void newerDispatchCancelsInFlightRunAndCommitsOnlyLatestLayout() throws Exception {
        final CountDownLatch firstStarted = new CountDownLatch(1);
        final CountDownLatch releaseFirst = new CountDownLatch(1);
        final AtomicInteger invocation = new AtomicInteger();
        select(algorithm((request, cancellation) -> {
            final int call = invocation.incrementAndGet();
            if (call == 1) {
                firstStarted.countDown();
                try {
                    releaseFirst.await(AWAIT_SECONDS, TimeUnit.SECONDS);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                }
                return new AutoMeshResult.Success(triangle().withVertexPosition(0, 1.0f, 0.0f), "first");
            }
            return new AutoMeshResult.Success(triangle().withVertexPosition(0, 9.0f, 0.0f), "second");
        }));
        final AutoMeshDispatch<AutoMeshResolvedTarget> dispatcher = dispatch();
        final StubDrawable target = new StubDrawable("ArtMesh1");

        final DispatchOutcome firstOutcome = dispatcher.dispatch(selection, targetsOf(target));
        assertTrue(firstStarted.await(AWAIT_SECONDS, TimeUnit.SECONDS));
        final DispatchOutcome secondOutcome = dispatcher.dispatch(selection, targetsOf(target));
        releaseFirst.countDown();

        final DispatchResult firstResult = await(firstOutcome);
        final DispatchResult secondResult = await(secondOutcome);

        assertEquals(DispatchResult.Status.CANCELLED, firstResult.status());
        assertEquals(DispatchResult.Status.APPLIED, secondResult.status());
        assertEquals(1, write.calls(), "only the superseding run should commit");
        assertEquals(
                new Point2(9.0f, 0.0f),
                write.writes().get(0).layouts().get(0).geometry().positions().get(0));
    }

    @Test
    void rejectedResultWritesNothingForAnyTarget() throws Exception {
        select(algorithm(
                (request, cancellation) -> new AutoMeshResult.Rejected("no-fit", "The texture has no free area.")));
        final StubDrawable first = new StubDrawable("ArtMesh1");
        final StubDrawable second = new StubDrawable("ArtMesh2");

        final DispatchResult result = await(dispatch().dispatch(selection, targetsOf(first, second)));

        assertEquals(DispatchResult.Status.REJECTED, result.status());
        assertEquals("The texture has no free area.", result.message());
        assertTrue(result.writtenTargets().isEmpty());
        assertEquals(0, write.calls());
    }

    @Test
    void cancelledResultWritesNothingForAnyTarget() throws Exception {
        select(algorithm((request, cancellation) -> AutoMeshResult.Cancelled.INSTANCE));
        final StubDrawable target = new StubDrawable("ArtMesh1");

        final DispatchResult result = await(dispatch().dispatch(selection, targetsOf(target)));

        assertEquals(DispatchResult.Status.CANCELLED, result.status());
        assertTrue(result.writtenTargets().isEmpty());
        assertEquals(0, write.calls());
    }

    @Test
    void cancelledRunStopsBeforeAnyWrite() throws Exception {
        final CountDownLatch computing = new CountDownLatch(1);
        select(algorithm((request, cancellation) -> {
            computing.countDown();
            while (!cancellation.isCancellationRequested()) {
                Thread.onSpinWait();
            }
            throw new AutoMeshComputeException("stopped");
        }));
        final StubDrawable target = new StubDrawable("ArtMesh1");

        final DispatchOutcome.Started started =
                assertInstanceOf(DispatchOutcome.Started.class, dispatch().dispatch(selection, targetsOf(target)));
        assertTrue(computing.await(AWAIT_SECONDS, TimeUnit.SECONDS));
        started.run().cancel();

        assertEquals(DispatchResult.Status.CANCELLED, awaitOutcome(started).status());
        assertEquals(0, write.calls());
    }

    @Test
    void refusedWriteReportsTheLocalizedReasonAndWritesNothing() throws Exception {
        select(algorithm((request, cancellation) -> new AutoMeshResult.Success(triangle(), "")));
        write.refuse = true;
        final StubDrawable target = new StubDrawable("ArtMesh1");

        final DispatchResult result = await(dispatch().dispatch(selection, targetsOf(target)));

        assertEquals(DispatchResult.Status.REJECTED, result.status());
        assertEquals("The Editor refused the write.", result.message());
        assertTrue(result.writtenTargets().isEmpty());
    }

    @Test
    void failingWriteIsReportedAsAFailedRun() throws Exception {
        select(algorithm((request, cancellation) -> new AutoMeshResult.Success(triangle(), "")));
        write.fail = true;
        final StubDrawable target = new StubDrawable("ArtMesh1");

        final DispatchResult result = await(dispatch().dispatch(selection, targetsOf(target)));

        assertEquals(DispatchResult.Status.FAILED, result.status());
        assertTrue(result.message().contains("The Editor refused the write."), result.message());
        assertTrue(result.writtenTargets().isEmpty());
    }

    @Test
    void unreadableBaseGeometryRefusesTheRunBeforeCompute() {
        final RecordingAlgorithm algorithm = new RecordingAlgorithm();
        select(algorithm(algorithm.compute()));
        final StubDrawable target = new StubDrawable("ArtMesh1");
        target.authoringSnapshotUnavailable = true;

        final DispatchOutcome.Refused refused =
                assertInstanceOf(DispatchOutcome.Refused.class, dispatch().dispatch(selection, targetsOf(target)));

        assertEquals(AutoMeshDispatch.REASON_BASE_GEOMETRY_UNREADABLE, refused.reasonCode());
        assertTrue(refused.message().contains("ArtMesh1"), refused.message());
        assertEquals(0, algorithm.calls.get(), "a refused target must not start compute");
        assertEquals(0, write.calls(), "a refused target must write nothing");
    }

    @Test
    void throwingAlgorithmIsIsolatedAsARejection() throws Exception {
        select(algorithm((request, cancellation) -> {
            throw new IllegalStateException("boom");
        }));
        final StubDrawable target = new StubDrawable("ArtMesh1");

        final DispatchResult result = await(dispatch().dispatch(selection, targetsOf(target)));

        assertEquals(DispatchResult.Status.REJECTED, result.status());
        assertTrue(result.message().contains("boom"));
        assertEquals(0, write.calls());
    }

    @Test
    void computeRunsOffTheUiThreadAndTheWriteRunsOnIt() throws Exception {
        final List<String> computeThreads = new CopyOnWriteArrayList<>();
        select(algorithm((request, cancellation) -> {
            computeThreads.add(Thread.currentThread().getName());
            return new AutoMeshResult.Success(triangle(), "");
        }));
        final StubDrawable target = new StubDrawable("ArtMesh1");

        assertEquals(
                DispatchResult.Status.APPLIED,
                await(dispatch().dispatch(selection, targetsOf(target))).status());

        assertEquals(List.of(COMPUTE_THREAD), computeThreads);
        assertEquals(List.of(UI_THREAD), write.threads(), "the write belongs to the Editor UI thread");
    }

    @Test
    void openNativeUndoGroupRefusesTheRunBeforeCompute() {
        final RecordingAlgorithm algorithm = new RecordingAlgorithm();
        select(algorithm(algorithm.compute()));
        final AtomicInteger probeCalls = new AtomicInteger();
        final AutoMeshDispatch<AutoMeshResolvedTarget> dispatch = dispatch(() -> {
            probeCalls.incrementAndGet();
            return true;
        });
        final StubDrawable target = new StubDrawable("ArtMesh1");

        final DispatchOutcome.Refused refused =
                assertInstanceOf(DispatchOutcome.Refused.class, dispatch.dispatch(selection, targetsOf(target)));

        assertEquals(AutoMeshDispatch.REASON_NATIVE_UNDO_OPEN, refused.reasonCode());
        assertEquals(1, probeCalls.get());
        assertEquals(0, algorithm.calls.get());
        assertEquals(0, write.calls());
    }

    @Test
    void overBudgetAlgorithmIsReportedAsARejectionWithoutWrittenTargets() throws Exception {
        select(algorithm((request, cancellation) -> {
            try {
                Thread.sleep(OVER_BUDGET_SLEEP.toMillis());
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            }
            return new AutoMeshResult.Success(triangle(), "");
        }));
        final StubDrawable target = new StubDrawable("ArtMesh1");

        final DispatchResult result = await(dispatch(Duration.ofMillis(50)).dispatch(selection, targetsOf(target)));

        assertEquals(DispatchResult.Status.REJECTED, result.status());
        assertEquals(0, write.calls());
    }

    @Test
    void overBudgetAlgorithmReceivesCancellationSignal() throws Exception {
        final CountDownLatch finished = new CountDownLatch(1);
        select(algorithm((request, cancellation) -> {
            final long deadline = System.nanoTime() + TOKEN_OBSERVE_BUDGET.toNanos();
            while (!cancellation.isCancellationRequested() && System.nanoTime() < deadline) {
                Thread.onSpinWait();
            }
            finished.countDown();
            return new AutoMeshResult.Success(triangle(), "");
        }));
        final StubDrawable target = new StubDrawable("ArtMesh1");

        final DispatchResult result = await(dispatch(Duration.ofMillis(50)).dispatch(selection, targetsOf(target)));

        assertEquals(DispatchResult.Status.REJECTED, result.status());
        assertTrue(finished.await(AWAIT_SECONDS, TimeUnit.SECONDS), "timeout must cancel the compute token");
        assertEquals(0, write.calls());
    }

    @Test
    void geometryWithoutTrianglesLeavesEveryTargetUntouched() throws Exception {
        select(algorithm((request, cancellation) -> new AutoMeshResult.Success(
                new ArtMeshGeometry(triangle().positions(), triangle().uvs(), List.of()), "")));
        final StubDrawable target = new StubDrawable("ArtMesh1");

        final DispatchResult result = await(dispatch().dispatch(selection, targetsOf(target)));

        assertEquals(DispatchResult.Status.REJECTED, result.status());
        assertTrue(result.message().contains("without triangles"), result.message());
        assertEquals(0, write.calls());
    }

    @Test
    void degenerateTriangleReachesTheWriteUnchanged() throws Exception {
        final ArtMeshGeometry layout = new ArtMeshGeometry(
                List.of(new Point2(0.0f, 0.0f), new Point2(1.0f, 0.0f), new Point2(2.0f, 0.0f)),
                List.of(new Point2(0.0f, 0.0f), new Point2(1.0f, 0.0f), new Point2(0.0f, 1.0f)),
                List.of(0, 1, 2));
        select(algorithm((request, cancellation) -> new AutoMeshResult.Success(layout, "")));
        final StubDrawable target = new StubDrawable("ArtMesh1");

        final DispatchResult result = await(dispatch().dispatch(selection, targetsOf(target)));

        assertEquals(DispatchResult.Status.APPLIED, result.status());
        assertEquals(1, write.calls(), "the algorithm owns the triangle shape");
        assertEquals(layout, write.writes().get(0).layouts().get(0).geometry());
    }

    @Test
    void unreferencedVertexReachesTheWriteUnchanged() throws Exception {
        final ArtMeshGeometry layout = new ArtMeshGeometry(
                List.of(new Point2(0.0f, 0.0f), new Point2(1.0f, 0.0f), new Point2(0.0f, 1.0f), new Point2(1.0f, 1.0f)),
                List.of(new Point2(0.0f, 0.0f), new Point2(1.0f, 0.0f), new Point2(0.0f, 1.0f), new Point2(1.0f, 1.0f)),
                List.of(0, 1, 2));
        select(algorithm((request, cancellation) -> new AutoMeshResult.Success(layout, "")));
        final StubDrawable target = new StubDrawable("ArtMesh1");

        final DispatchResult result = await(dispatch().dispatch(selection, targetsOf(target)));

        assertEquals(DispatchResult.Status.APPLIED, result.status());
        assertEquals(1, write.calls(), "an unreferenced vertex is the algorithm's own decision");
        assertEquals(layout, write.writes().get(0).layouts().get(0).geometry());
    }

    private void select(final AutoMeshAlgorithm algorithm) {
        catalog.register(algorithm, PLUGIN_ID, PLUGIN_GENERATION, () -> true);
        catalog.select(algorithm.id());
    }

    private AutoMeshDispatch<AutoMeshResolvedTarget> dispatch() {
        return dispatch(Duration.ofSeconds(AWAIT_SECONDS));
    }

    private AutoMeshDispatch<AutoMeshResolvedTarget> dispatch(final Duration timeout) {
        return dispatch(AutoMeshUndoGroupProbe.CLOSED, timeout);
    }

    private AutoMeshDispatch<AutoMeshResolvedTarget> dispatch(final AutoMeshUndoGroupProbe probe) {
        return dispatch(probe, Duration.ofSeconds(AWAIT_SECONDS));
    }

    private AutoMeshDispatch<AutoMeshResolvedTarget> dispatch(
            final AutoMeshUndoGroupProbe probe, final Duration timeout) {
        return new AutoMeshDispatch<AutoMeshResolvedTarget>(
                new AutoMeshRequestBuilder(), new AutoMeshExecutor(computeLane, timeout), write, probe, uiThread);
    }

    /** Observation of the one model image two meshes are cut from; the ArtMesh differs, the rest not. */
    private static Optional<ArtMeshTextureInput> textureInput(final String artMeshId) {
        return Optional.of(new ArtMeshTextureInput(
                new ArtMeshId(artMeshId),
                new ModelId("model-1"),
                1L,
                ArtMeshTextureInput.Kind.MODEL_IMAGE,
                Optional.of(new ModelImageId("image-1")),
                Optional.empty()));
    }

    private static List<AutoMeshResolvedTarget> targetsOf(final StubDrawable... drawables) {
        return java.util.Arrays.stream(drawables)
                .map(drawable -> FakeAutoMeshWrite.target(AutoMeshFunnel.MESH_EDITOR_MODE, drawable))
                .toList();
    }

    private static DispatchResult await(final DispatchOutcome outcome) throws Exception {
        return awaitOutcome(assertInstanceOf(DispatchOutcome.Started.class, outcome));
    }

    private static DispatchResult awaitOutcome(final DispatchOutcome.Started started) throws Exception {
        return started.run().completion().toCompletableFuture().get(AWAIT_SECONDS, TimeUnit.SECONDS);
    }

    private static AutoMeshAlgorithm algorithm(final AutoMeshCompute compute) {
        return new AutoMeshAlgorithm("mesh", "Mesh", "", List.of(SCALE), List.of(FINE), compute);
    }

    private static ArtMeshGeometry triangle() {
        return new ArtMeshGeometry(
                List.of(new Point2(0.0f, 0.0f), new Point2(1.0f, 0.0f), new Point2(0.0f, 1.0f)),
                List.of(new Point2(0.0f, 0.0f), new Point2(1.0f, 0.0f), new Point2(0.0f, 1.0f)),
                List.of(0, 1, 2));
    }

    private static Thread thread(final Runnable runnable, final String name) {
        final Thread thread = new Thread(runnable, name);
        thread.setDaemon(true);
        return thread;
    }

    /** Algorithm double that records how often its compute function ran. */
    private static final class RecordingAlgorithm {

        private final AtomicInteger calls = new AtomicInteger();

        private AutoMeshCompute compute() {
            return (request, cancellation) -> {
                calls.incrementAndGet();
                return new AutoMeshResult.Success(triangle(), "");
            };
        }
    }

    /**
     * Drawable double that reports one stored form, so a plain target stays single-form and an
     * unreadable snapshot exercises the refusal.
     */
    private static final class StubDrawable extends FakeDrawable {

        private ArtMeshGeometry currentGeometry = triangle();
        private ArtMeshGeometry sourceGeometry = currentGeometry;
        private boolean authoringSnapshotUnavailable;
        private final AtomicInteger textureReads = new AtomicInteger();

        private StubDrawable(final String id) {
            super(id);
        }

        @Override
        public ArtMeshGeometry geometry() {
            return currentGeometry;
        }

        @Override
        public Optional<TexturePixels> texturePixels() {
            textureReads.incrementAndGet();
            return Optional.of(new TexturePixels(1, 1, new int[] {0}, null));
        }

        private int textureReads() {
            return textureReads.get();
        }

        @Override
        public ArtMeshAuthoringSnapshot authoringSnapshot() {
            if (authoringSnapshotUnavailable) {
                throw new UnsupportedOperationException("stored authoring read unavailable");
            }
            return new ArtMeshAuthoringSnapshot(
                    id(),
                    "source-guid",
                    sourceGeometry,
                    List.of(),
                    List.of(),
                    List.of(new ArtMeshAuthoringSnapshot.Form("form-0", currentGeometry.positions(), 0)),
                    List.of());
        }
    }
}
