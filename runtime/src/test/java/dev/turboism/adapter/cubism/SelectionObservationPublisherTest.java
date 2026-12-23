package dev.turboism.adapter.cubism;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.host.HostSessionSnapshotSource;
import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.runtime.DefaultWorkBudgetPolicy;
import dev.turboism.core.runtime.RuntimeScheduler;
import dev.turboism.core.runtime.work.PluginWorkExecutorRegistry;
import dev.turboism.diagnostics.AdapterResult;
import dev.turboism.diagnostics.SafeModeDiagnostic;
import dev.turboism.hostread.SharedAsyncHostReadLane;
import dev.turboism.sdk.cubism.DocumentKind;
import dev.turboism.sdk.cubism.DocumentSnapshot;
import dev.turboism.sdk.cubism.ModelSnapshot;
import dev.turboism.sdk.cubism.ProjectSnapshot;
import dev.turboism.sdk.cubism.WorkspaceSnapshot;
import dev.turboism.sdk.cubism.event.ProjectDocumentLifecycleEvent;
import dev.turboism.sdk.cubism.event.SelectionChangedEvent;
import dev.turboism.sdk.cubism.id.ModelObjectId;
import dev.turboism.sdk.cubism.service.query.SelectionSummary;
import dev.turboism.sdk.hostread.ProjectWorkspaceSnapshot;
import dev.turboism.test.concurrent.Await;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/**
 * Event-driven session selection observation: subscriber demand establishes one initial baseline
 * and subsequent host reads are triggered exclusively by push invalidation signals on the shared
 * host-read lane with zero periodic timers.
 */
class SelectionObservationPublisherTest {

    private static final Clock FIXED_CLOCK = Clock.fixed(Instant.parse("2026-08-23T00:00:00Z"), ZoneOffset.UTC);

    private RuntimeScheduler scheduler;
    private SharedAsyncHostReadLane lane;
    private RuntimeEventBroker broker;
    private SelectionObservationPublisher publisher;

    @AfterEach
    void teardown() {
        if (publisher != null) {
            publisher.close();
        }
        if (lane != null) {
            lane.close();
        }
        if (scheduler != null) {
            scheduler.shutdown();
        }
    }

    @Test
    void subscribingAloneStartsObservationAndPublishesTransition() throws Exception {
        final MutableHostSource source = new MutableHostSource();
        harness(source);
        final List<SelectionChangedEvent> events = new ArrayList<>();
        final CountDownLatch delivered = new CountDownLatch(1);
        subscribe("plugin.alpha", events, delivered);

        // Wait for the silent initial baseline before mutating — otherwise the
        // first observation may already see the new state and stay silent.
        awaitBaselineCommit();
        source.replaceSelection(List.of("mesh-face"));
        publisher.requestObservation();

        assertTrue(delivered.await(5, TimeUnit.SECONDS));
        assertTrue(events.get(0).currentSelection().selectedModelObjectIds().contains(new ModelObjectId("mesh-face")));
    }

    @Test
    void multiplePluginSubscribersEachObserveTheTransition() throws Exception {
        final MutableHostSource source = new MutableHostSource();
        harness(source);
        final List<SelectionChangedEvent> first = new ArrayList<>();
        final List<SelectionChangedEvent> second = new ArrayList<>();
        final CountDownLatch delivered = new CountDownLatch(2);
        subscribe("plugin.alpha", first, delivered);
        subscribe("plugin.beta", second, delivered);

        awaitBaselineCommit();
        source.replaceSelection(List.of("param-angle-x"));
        publisher.requestObservation();

        assertTrue(delivered.await(5, TimeUnit.SECONDS));
        assertEquals(1, first.size());
        assertEquals(1, second.size());
        assertEquals(first.get(0).currentSelection(), second.get(0).currentSelection());
    }

    @Test
    void noSubscriptionMeansNoHostReads() throws Exception {
        final MutableHostSource source = new MutableHostSource();
        harness(source);
        publisher.requestObservation();

        // Intentionally assert nothing happens: idle observer must not read the host within 60ms.
        Thread.sleep(60);

        assertEquals(0, source.reads.get(), "idle observer must not read the host");
    }

    @Test
    void queryAndSamplerCommitsDeduplicateOnSharedBaseline() {
        // Query and sampler paths both commit through SelectionObservation.commit
        // on the same baseline — identical host state never emits twice.
        final AtomicReference<SelectionObservation> baseline = new AtomicReference<>();
        final List<String> transitions = new ArrayList<>();
        final MutableHostSource source = new MutableHostSource();
        final SelectionSummary stateA = observedIdentity(List.of("a"));
        final SelectionSummary stateB = observedIdentity(List.of("b"));

        // Initial silent baseline (as the first query/observation establishes it).
        assertFalse(SelectionObservation.commit(
                baseline, new SelectionObservation(source, 1, stateA), record(transitions)));
        // Sampler sees the same state at a newer revision: no duplicate event.
        assertFalse(SelectionObservation.commit(
                baseline, new SelectionObservation(source, 2, stateA), record(transitions)));
        // Real transition publishes exactly once.
        assertTrue(SelectionObservation.commit(
                baseline, new SelectionObservation(source, 3, stateB), record(transitions)));
        // Query path observes the identical state: still no duplicate.
        assertFalse(SelectionObservation.commit(
                baseline, new SelectionObservation(source, 4, stateB), record(transitions)));
        assertEquals(List.of("A>B"), transitions);
    }

    @Test
    void equalSummaryCommitAdvancesSameSourceWatermark() {
        // Regression for the reviewed defect: baseline (rev10,A); observe (rev20,A)
        // must raise the watermark; a late (rev15,B) completion must be discarded.
        final AtomicReference<SelectionObservation> baseline = new AtomicReference<>();
        final List<String> transitions = new ArrayList<>();
        final MutableHostSource source = new MutableHostSource();
        final SelectionSummary stateA = observedIdentity(List.of("a"));
        final SelectionSummary stateB = observedIdentity(List.of("b"));

        assertFalse(SelectionObservation.commit(
                baseline, new SelectionObservation(source, 10, stateA), record(transitions)));
        assertFalse(SelectionObservation.commit(
                baseline, new SelectionObservation(source, 20, stateA), record(transitions)));
        assertFalse(
                SelectionObservation.commit(
                        baseline, new SelectionObservation(source, 15, stateB), record(transitions)),
                "stale same-source read must not regress the newer baseline");
        assertEquals(stateA, baseline.get().summary());
        assertEquals(20L, baseline.get().sourceVersion());
        assertTrue(transitions.isEmpty());
    }

    @Test
    void commitsPublishInCommitOrderUnderContention() throws Exception {
        // Regression for reversed transition delivery: serialize commit+enqueue.
        final AtomicReference<SelectionObservation> baseline = new AtomicReference<>();
        final List<String> transitions = new ArrayList<>();
        final MutableHostSource source = new MutableHostSource();
        final SelectionSummary stateA = observedIdentity(List.of("a"));
        final SelectionSummary stateB = observedIdentity(List.of("b"));
        final SelectionSummary stateC = observedIdentity(List.of("c"));

        // Establish the baseline silently.
        SelectionObservation.commit(baseline, new SelectionObservation(source, 1, stateA), record(transitions));

        final CountDownLatch firstPublishEntered = new CountDownLatch(1);
        final CountDownLatch releaseFirstPublish = new CountDownLatch(1);
        final Thread firstCommitter = new Thread(() -> SelectionObservation.commit(
                baseline, new SelectionObservation(source, 2, stateB), (previous, current) -> {
                    firstPublishEntered.countDown();
                    awaitQuietly(releaseFirstPublish);
                    transitions.add("A>B");
                }));
        firstCommitter.start();
        assertTrue(firstPublishEntered.await(5, TimeUnit.SECONDS));

        final Thread secondCommitter = new Thread(() -> SelectionObservation.commit(
                baseline, new SelectionObservation(source, 3, stateC), (previous, current) -> transitions.add("B>C")));
        try {
            secondCommitter.start();
            // The second commit cannot publish while the first commit's
            // publication is still inside the baseline monitor.
            // Intentionally assert nothing happens: concurrent commit must not publish before in-flight transition.
            Thread.sleep(60);
            assertTrue(transitions.isEmpty(), "a concurrent commit must not publish before the in-flight transition");
            releaseFirstPublish.countDown();
            firstCommitter.join(5_000);
            secondCommitter.join(5_000);
        } finally {
            releaseFirstPublish.countDown();
        }

        assertEquals(List.of("A>B", "B>C"), transitions);
    }

    @Test
    void closingPublisherFencesInFlightRead() throws Exception {
        final BlockingHostSource source = new BlockingHostSource();
        harness(source);
        final List<SelectionChangedEvent> events = new ArrayList<>();
        subscribe("plugin.alpha", events, new CountDownLatch(1));

        assertTrue(source.readEntered.await(5, TimeUnit.SECONDS));
        publisher.close();
        source.releaseReads.countDown();
        source.replaceSelection(List.of("mesh-face"));
        publisher.signalDemand();
        publisher.requestObservation();

        // Intentionally assert nothing happens: a read fenced by close must not publish.
        Thread.sleep(60);
        assertTrue(events.isEmpty(), "a read fenced by close must not publish");
    }

    @Test
    void unresponsiveHostReadDoesNotStallSchedulerOrClose() throws Exception {
        final BlockingHostSource source = new BlockingHostSource();
        harness(source);
        subscribe("plugin.alpha", new ArrayList<>(), new CountDownLatch(1));

        assertTrue(source.readEntered.await(5, TimeUnit.SECONDS));
        try {
            // While the host read is blocked, the shared scheduler must still
            // serve unrelated timers.
            final CountDownLatch timerFired = new CountDownLatch(1);
            assertTrue(scheduler.schedule(Duration.ZERO, timerFired::countDown).accepted());
            assertTrue(
                    timerFired.await(5, TimeUnit.SECONDS),
                    "a blocked host read must not stall unrelated scheduler timers");
            // And close must return promptly without waiting for the read.
            publisher.close();
        } finally {
            source.releaseReads.countDown();
        }
    }

    @Test
    void atMostOnePhysicalReadIsInFlight() throws Exception {
        final MutableHostSource source = new MutableHostSource();
        harness(source);
        subscribe("plugin.alpha", new ArrayList<>(), new CountDownLatch(1));

        awaitBaselineCommit();
        for (int i = 0; i < 25; i++) {
            source.replaceSelection(List.of("mesh-" + i));
            publisher.requestObservation();
        }
        Await.condition("push signals must produce reads", () -> source.reads.get() >= 2, Duration.ofSeconds(2));
        assertEquals(1, source.maxConcurrentReads.get(), "reads must not overlap");
    }

    @Test
    void sessionSourceObservesDocumentCloseToEmpty() throws Exception {
        // Real production composition: HostSessionSnapshotSource over a mutable
        // ProjectWorkspaceAdapter. Closing the last document must publish the
        // transition to the empty selection — isHostPresent must not suppress it.
        final MutableProjectWorkspace workspace = new MutableProjectWorkspace();
        workspace.openDocument(modelDocument("doc-1", "model-1"));
        final HostSnapshotSource source = HostSessionSnapshotSource.forSession(workspace);
        harness(source);
        final List<SelectionChangedEvent> events = new ArrayList<>();
        final CountDownLatch delivered = new CountDownLatch(1);
        subscribe("plugin.alpha", events, delivered);

        // Wait for the initial (silent) baseline commit before mutating.
        awaitBaselineCommit();
        workspace.closeDocument();
        publisher.requestObservation();

        assertTrue(delivered.await(5, TimeUnit.SECONDS));
        final SelectionChangedEvent event = events.get(0);
        assertTrue(
                event.previousSelection().activeDocumentId().isPresent(),
                "previous selection must carry the closed document");
        assertTrue(
                event.currentSelection().activeDocumentId().isEmpty()
                        && event.currentSelection().selectedModelObjectIds().isEmpty(),
                "closing the last document must publish the empty selection");
    }

    @Test
    void initialObservationIsSilent() throws Exception {
        final MutableHostSource source = new MutableHostSource();
        source.replaceSelection(List.of("mesh-face"));
        harness(source);
        final List<SelectionChangedEvent> events = new ArrayList<>();
        subscribe("plugin.alpha", events, new CountDownLatch(1));

        awaitBaselineCommit();

        assertTrue(events.isEmpty(), "the first observation establishes the baseline without an event");
    }

    @Test
    void documentLifecycleSubscriberActivatesPublisherAndReceivesSwitchEvent() throws Exception {
        final MutableHostSource source = new MutableHostSource();
        source.replaceDocument("doc-1");
        harness(source);
        final List<ProjectDocumentLifecycleEvent.After> events = new ArrayList<>();
        final CountDownLatch switched = new CountDownLatch(1);
        final RuntimeEventBroker.Owner owner = broker.admit("plugin.mirror-relation");
        broker.subscribe(owner.key(), ProjectDocumentLifecycleEvent.class, event -> {
            if (event instanceof ProjectDocumentLifecycleEvent.After after
                    && after.operation() == ProjectDocumentLifecycleEvent.Operation.SWITCH_ACTIVE) {
                events.add(after);
                switched.countDown();
            }
        });
        owner.activate();

        awaitBaselineCommit();
        source.replaceDocument("doc-2");
        publisher.requestObservation();

        assertTrue(
                switched.await(5, TimeUnit.SECONDS),
                "subscribing only to ProjectDocumentLifecycleEvent must activate SWITCH_ACTIVE observation");
        assertEquals(1, events.size());
        assertEquals(Optional.of("doc-2"), events.get(0).documentId());
    }

    @Test
    void openingFirstDocumentAfterEmptyBaselinePublishesSwitchEvent() throws Exception {
        final MutableHostSource source = new MutableHostSource();
        source.replaceDocument(null);
        harness(source);
        final List<Optional<String>> observed = new ArrayList<>();
        final CountDownLatch firstOpen = new CountDownLatch(1);
        final CountDownLatch reopenAfterClose = new CountDownLatch(3);
        final RuntimeEventBroker.Owner owner = broker.admit("plugin.mirror-relation");
        broker.subscribe(owner.key(), ProjectDocumentLifecycleEvent.class, event -> {
            if (event instanceof ProjectDocumentLifecycleEvent.After after
                    && after.operation() == ProjectDocumentLifecycleEvent.Operation.SWITCH_ACTIVE) {
                observed.add(after.documentId());
                firstOpen.countDown();
                reopenAfterClose.countDown();
            }
        });
        owner.activate();

        awaitBaselineCommit();
        assertTrue(observed.isEmpty(), "empty startup baseline must not emit a spurious switch");

        source.replaceDocument("doc-1");
        publisher.requestObservation();
        assertTrue(firstOpen.await(5, TimeUnit.SECONDS), "opening first document after empty startup must publish");
        assertEquals(List.of(Optional.of("doc-1")), List.copyOf(observed));

        source.replaceDocument(null);
        publisher.requestObservation();
        Await.condition("close transition not observed", () -> observed.size() == 2, Duration.ofSeconds(5));
        source.replaceDocument("doc-2");
        publisher.requestObservation();
        assertTrue(
                reopenAfterClose.await(5, TimeUnit.SECONDS),
                "opening a document after closing the last document must publish");
        assertEquals(List.of(Optional.of("doc-1"), Optional.empty(), Optional.of("doc-2")), List.copyOf(observed));
    }

    @Test
    void selectionTransitionPublishesChangeSelectionOperationLifecycleEvents() throws Exception {
        final MutableHostSource source = new MutableHostSource();
        harness(source);
        final List<String> phases = new java.util.concurrent.CopyOnWriteArrayList<>();
        final CountDownLatch delivered = new CountDownLatch(2);
        final RuntimeEventBroker.Owner owner = broker.admit("plugin.selection-op");
        broker.subscribe(owner.key(), dev.turboism.sdk.cubism.event.CubismOperationLifecycleEvent.class, event -> {
            final dev.turboism.sdk.cubism.event.CubismOperationEvent op = event.operation();
            if (op.operation() == dev.turboism.sdk.cubism.event.CubismOperation.CHANGE_SELECTION) {
                assertEquals(dev.turboism.sdk.cubism.event.CubismOperationOrigin.HOST_UI, op.origin());
                if (event instanceof dev.turboism.sdk.cubism.event.CubismOperationLifecycleEvent.On) {
                    phases.add("ON:" + op.subjectId().orElse(""));
                    delivered.countDown();
                } else if (event instanceof dev.turboism.sdk.cubism.event.CubismOperationLifecycleEvent.After) {
                    phases.add("AFTER:" + op.subjectId().orElse(""));
                    delivered.countDown();
                }
            }
        });
        owner.activate();

        awaitBaselineCommit();
        source.replaceSelection(List.of("mesh-face"));
        publisher.requestObservation();

        assertTrue(
                delivered.await(5, TimeUnit.SECONDS),
                "subscribing to CubismOperationLifecycleEvent must publish CHANGE_SELECTION On and After");
        assertEquals(List.of("ON:mesh-face", "AFTER:mesh-face"), phases);
    }

    @Test
    void modelIdentityResetWithinSameDocumentEmitsReinitializeModel() throws Exception {
        final MutableHostSource source = new MutableHostSource();
        source.replaceDocument("doc-1", "content-1", "model-1");
        harness(source);
        final List<String> phases = new java.util.concurrent.CopyOnWriteArrayList<>();
        final CountDownLatch delivered = new CountDownLatch(2);
        final RuntimeEventBroker.Owner owner = broker.admit("plugin.model-reinit-op");
        broker.subscribe(owner.key(), dev.turboism.sdk.cubism.event.CubismOperationLifecycleEvent.class, event -> {
            final dev.turboism.sdk.cubism.event.CubismOperationEvent op = event.operation();
            if (op.operation() == dev.turboism.sdk.cubism.event.CubismOperation.REINITIALIZE_MODEL) {
                assertEquals(dev.turboism.sdk.cubism.event.CubismOperationOrigin.HOST_UI, op.origin());
                if (event instanceof dev.turboism.sdk.cubism.event.CubismOperationLifecycleEvent.On) {
                    phases.add("ON:" + op.subjectId().orElse(""));
                    delivered.countDown();
                } else if (event instanceof dev.turboism.sdk.cubism.event.CubismOperationLifecycleEvent.After after) {
                    phases.add(
                            "AFTER:" + after.confirmed() + ":" + op.subjectId().orElse(""));
                    delivered.countDown();
                }
            }
        });
        owner.activate();

        awaitBaselineCommit();
        source.replaceDocument("doc-1", "content-1", "model-2");
        publisher.requestObservation();

        assertTrue(
                delivered.await(5, TimeUnit.SECONDS),
                "model identity reset within the same document must publish REINITIALIZE_MODEL On and After");
        assertEquals(List.of("ON:model-2", "AFTER:true:model-2"), phases);
    }

    @Test
    void documentReloadTransitionsEmitReloadDocumentWithHostUiOrigin() throws Exception {
        final MutableHostSource source = new MutableHostSource();
        source.replaceDocument("doc-1", "content-1", "model-1");
        harness(source);
        final List<String> phases = new java.util.concurrent.CopyOnWriteArrayList<>();
        final CountDownLatch firstReload = new CountDownLatch(2);
        final CountDownLatch secondReload = new CountDownLatch(4);
        final RuntimeEventBroker.Owner owner = broker.admit("plugin.doc-reload-op");
        broker.subscribe(owner.key(), dev.turboism.sdk.cubism.event.CubismOperationLifecycleEvent.class, event -> {
            final dev.turboism.sdk.cubism.event.CubismOperationEvent op = event.operation();
            if (op.operation() == dev.turboism.sdk.cubism.event.CubismOperation.RELOAD_DOCUMENT) {
                assertEquals(dev.turboism.sdk.cubism.event.CubismOperationOrigin.HOST_UI, op.origin());
                if (event instanceof dev.turboism.sdk.cubism.event.CubismOperationLifecycleEvent.On) {
                    phases.add("ON:" + op.subjectId().orElse(""));
                    firstReload.countDown();
                    secondReload.countDown();
                } else if (event instanceof dev.turboism.sdk.cubism.event.CubismOperationLifecycleEvent.After after) {
                    phases.add(
                            "AFTER:" + after.confirmed() + ":" + op.subjectId().orElse(""));
                    firstReload.countDown();
                    secondReload.countDown();
                }
            }
        });
        owner.activate();

        awaitBaselineCommit();
        // Same contentId with a new documentId represents a host-side reload.
        source.replaceDocument("doc-2", "content-1", "model-2");
        publisher.requestObservation();
        assertTrue(firstReload.await(5, TimeUnit.SECONDS), "same-content document reload must emit RELOAD_DOCUMENT");

        // Same documentId returning after transient absence also represents a reload.
        source.replaceDocument(null);
        publisher.requestObservation();
        Await.condition(
                "transient detach not observed",
                () -> broker.observationBaseline(SelectionObservation.class)
                        .get()
                        .summary()
                        .activeDocumentId()
                        .isEmpty(),
                Duration.ofSeconds(5));
        source.replaceDocument("doc-2", "content-1", "model-2");
        publisher.requestObservation();
        assertTrue(
                secondReload.await(5, TimeUnit.SECONDS), "same-document return after detach must emit RELOAD_DOCUMENT");
        assertEquals(List.of("ON:doc-2", "AFTER:true:doc-2", "ON:doc-2", "AFTER:true:doc-2"), phases);
    }

    @Test
    void sessionSourceObservationReadsInvokeActiveDocumentOnceAndNeverActiveProject() throws Exception {
        final MutableProjectWorkspace workspace = new MutableProjectWorkspace();
        workspace.openDocument(modelDocument("doc-1", "model-1"));
        final AtomicInteger selectionCalls = new AtomicInteger();
        final HostSnapshotSource source = HostSessionSnapshotSource.forSession(workspace, () -> {
            selectionCalls.incrementAndGet();
            return HostSnapshotSource.HostSelection.empty();
        });
        harness(source);
        subscribe("plugin.alpha", new ArrayList<>(), new CountDownLatch(1));

        awaitBaselineCommit();
        Await.condition("baseline read must complete", () -> selectionCalls.get() == 1, Duration.ofSeconds(2));
        publisher.requestObservation();
        Await.condition("second read must complete", () -> selectionCalls.get() == 2, Duration.ofSeconds(2));
        publisher.requestObservation();
        Await.condition("third read must complete", () -> selectionCalls.get() == 3, Duration.ofSeconds(2));
        publisher.close();
        lane.close();

        assertEquals(3, selectionCalls.get());
        assertEquals(
                selectionCalls.get(),
                workspace.activeDocumentCalls.get(),
                "each observation read must invoke activeDocument() exactly once");
        assertEquals(0, workspace.activeProjectCalls.get(), "observation reads must not call activeProject()");
        assertEquals(
                0,
                workspace.activeProjectAndDocumentCalls.get(),
                "observation reads must not call activeProjectAndDocument()");
    }

    @Test
    void publisherDeclaresZeroTimersOrPollingFields() {
        for (final java.lang.reflect.Field field : SelectionObservationPublisher.class.getDeclaredFields()) {
            final Class<?> type = field.getType();
            assertFalse(
                    RuntimeScheduler.class.isAssignableFrom(type)
                            || dev.turboism.core.runtime.RuntimeTimerHandle.class.isAssignableFrom(type)
                            || Duration.class.isAssignableFrom(type)
                            || javax.swing.Timer.class.isAssignableFrom(type)
                            || java.util.Timer.class.isAssignableFrom(type)
                            || java.util.concurrent.ScheduledExecutorService.class.isAssignableFrom(type),
                    "SelectionObservationPublisher must not retain timer or polling field: " + field.getName());
        }
        for (final java.lang.reflect.Constructor<?> ctor :
                SelectionObservationPublisher.class.getDeclaredConstructors()) {
            for (final Class<?> param : ctor.getParameterTypes()) {
                assertFalse(
                        RuntimeScheduler.class.isAssignableFrom(param) || Duration.class.isAssignableFrom(param),
                        "SelectionObservationPublisher constructor must not accept timer/interval parameters");
            }
        }
    }

    @Test
    void idleObserverPerformsZeroEdtReadsOverTwoSecondsOnLargeFixture() throws Exception {
        final List<HostSnapshotSource.HostArtMesh> meshes = new ArrayList<>(2_000);
        for (int i = 0; i < 2_000; i++) {
            meshes.add(new HostSnapshotSource.HostArtMesh("mesh-" + i, "Mesh " + i, Optional.empty(), true, true));
        }
        final HostSnapshotSource.HostModel largeModel =
                new HostSnapshotSource.HostModel("large-model", "Large Model", List.of(), meshes, List.of());
        final AtomicInteger edtReads = new AtomicInteger();
        final AtomicLong token = new AtomicLong(1);
        final AtomicReference<List<String>> selected = new AtomicReference<>(List.of());
        final HostSnapshotSource edtLargeSource = new HostSnapshotSource() {
            @Override
            public Optional<HostProject> activeProject() {
                return Optional.empty();
            }

            @Override
            public Optional<HostDocument> activeDocument() {
                return Optional.of(new HostDocument(
                        "doc-large",
                        "doc-large",
                        DocumentKind.MODEL,
                        "large.cmo3",
                        Optional.empty(),
                        Optional.of("content-large"),
                        Optional.of(largeModel),
                        Optional.empty()));
            }

            @Override
            public Optional<HostModel> activeModel() {
                return Optional.of(largeModel);
            }

            @Override
            public HostSelection selection() {
                try {
                    javax.swing.SwingUtilities.invokeAndWait(edtReads::incrementAndGet);
                } catch (Exception failure) {
                    throw new IllegalStateException(failure);
                }
                return new HostSelection(selected.get(), Optional.empty(), Optional.empty(), Optional.empty());
            }

            @Override
            public boolean isHostPresent() {
                return true;
            }

            @Override
            public long invalidationToken() {
                return token.get();
            }
        };
        harness(edtLargeSource);
        final List<SelectionChangedEvent> events = new java.util.concurrent.CopyOnWriteArrayList<>();
        final CountDownLatch delivered = new CountDownLatch(1);
        subscribe("plugin.idle-bench", events, delivered);

        awaitBaselineCommit();
        assertEquals(1, edtReads.get(), "initial subscription demand must perform exactly one baseline EDT read");

        // Remain completely idle for 2 seconds with an active subscriber: zero EDT reads must occur.
        Thread.sleep(2_000);
        assertEquals(1, edtReads.get(), "2-second idle window must perform zero additional EDT reads");
        assertTrue(events.isEmpty(), "idle window must not publish spurious events");

        // Trigger one push invalidation and verify it still observes immediately.
        selected.set(List.of("mesh-1999"));
        token.incrementAndGet();
        publisher.requestObservation();
        assertTrue(delivered.await(5, TimeUnit.SECONDS), "push signal after idle must publish promptly");
        assertEquals(2, edtReads.get());
        assertEquals(
                List.of(new ModelObjectId("mesh-1999")),
                events.get(0).currentSelection().selectedModelObjectIds());
    }

    @Test
    void burstRequestsCoalesceIntoBoundedReadsAndObserveFinalState() throws Exception {
        final AtomicInteger selectionReads = new AtomicInteger();
        final CountDownLatch postBaselineReadEntered = new CountDownLatch(1);
        final CountDownLatch releasePostBaselineRead = new CountDownLatch(1);
        final AtomicReference<List<String>> selected = new AtomicReference<>(List.of());
        final AtomicLong token = new AtomicLong(1);
        final AtomicBoolean blockReads = new AtomicBoolean(false);
        final HostSnapshotSource source = new HostSnapshotSource() {
            @Override
            public Optional<HostProject> activeProject() {
                return Optional.empty();
            }

            @Override
            public Optional<HostDocument> activeDocument() {
                if (blockReads.get()) {
                    postBaselineReadEntered.countDown();
                    awaitQuietly(releasePostBaselineRead);
                }
                return Optional.empty();
            }

            @Override
            public Optional<HostModel> activeModel() {
                return Optional.empty();
            }

            @Override
            public HostSelection selection() {
                selectionReads.incrementAndGet();
                return new HostSelection(selected.get(), Optional.empty(), Optional.empty(), Optional.empty());
            }

            @Override
            public boolean isHostPresent() {
                return true;
            }

            @Override
            public long invalidationToken() {
                return token.get();
            }
        };
        harness(source);
        final List<SelectionChangedEvent> events = new java.util.concurrent.CopyOnWriteArrayList<>();
        final CountDownLatch delivered = new CountDownLatch(1);
        subscribe("plugin.burst", events, delivered);
        awaitBaselineCommit();
        final int baselineReads = selectionReads.get();

        // Arm blocking on the first post-baseline read, trigger it, then burst 50 signals while it is in-flight.
        blockReads.set(true);
        selected.set(List.of("mesh-0"));
        token.incrementAndGet();
        publisher.requestObservation();
        assertTrue(postBaselineReadEntered.await(5, TimeUnit.SECONDS));

        for (int i = 1; i < 50; i++) {
            selected.set(List.of("mesh-" + i));
            token.incrementAndGet();
            publisher.requestObservation();
        }
        blockReads.set(false);
        releasePostBaselineRead.countDown();

        assertTrue(delivered.await(5, TimeUnit.SECONDS), "coalesced burst must observe the final selection");
        // Wait briefly for any single coalesced trailing read to settle.
        final long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (!List.of(new ModelObjectId("mesh-49"))
                .equals(events.get(events.size() - 1).currentSelection().selectedModelObjectIds())) {
            if (System.nanoTime() > deadline) {
                break;
            }
            Thread.sleep(10);
        }
        assertEquals(
                List.of(new ModelObjectId("mesh-49")),
                events.get(events.size() - 1).currentSelection().selectedModelObjectIds());
        final int postBaselineReads = selectionReads.get() - baselineReads;
        assertTrue(
                postBaselineReads <= 2, "50 burst signals must coalesce to at most 2 reads, got " + postBaselineReads);
    }

    @Test
    void edtRequestDefersUntilCurrentEventCompletes() throws Exception {
        final MutableHostSource source = new MutableHostSource();
        harness(source);
        final List<SelectionChangedEvent> events = new java.util.concurrent.CopyOnWriteArrayList<>();
        final CountDownLatch delivered = new CountDownLatch(1);
        subscribe("plugin.edt-defer", events, delivered);
        awaitBaselineCommit();

        javax.swing.SwingUtilities.invokeAndWait(() -> {
            // Signal before mutating inside the same EDT event: deferral via invokeLater ensures
            // the read observes the state after the outer EDT envelope finishes.
            publisher.requestObservation();
            source.replaceSelection(List.of("mesh-face"));
        });

        assertTrue(delivered.await(5, TimeUnit.SECONDS), "EDT-deferred request must observe settled state");
        assertEquals(
                List.of(new ModelObjectId("mesh-face")),
                events.get(0).currentSelection().selectedModelObjectIds());
    }

    // -- harness ------------------------------------------------------------

    private void harness(final HostSnapshotSource source) {
        scheduler = directScheduler();
        lane = new SharedAsyncHostReadLane(16);
        broker = new RuntimeEventBroker(scheduler);
        publisher = new SelectionObservationPublisher(
                source, lane, broker, broker.observationBaseline(SelectionObservation.class));
        publisher.signalDemand();
    }

    private void subscribe(
            final String pluginId, final List<SelectionChangedEvent> sink, final CountDownLatch delivered) {
        final RuntimeEventBroker.Owner owner = broker.admit(pluginId);
        broker.subscribe(owner.key(), SelectionChangedEvent.class, event -> {
            sink.add(event);
            delivered.countDown();
        });
        owner.activate();
    }

    private void awaitBaselineCommit() {
        Await.condition(
                "baseline was never committed",
                () -> broker.observationBaseline(SelectionObservation.class).get() != null,
                Duration.ofSeconds(5));
    }

    private static java.util.function.BiConsumer<SelectionSummary, SelectionSummary> record(
            final List<String> transitions) {
        return (previous, current) -> transitions.add(marker(previous) + ">" + marker(current));
    }

    private static String marker(final SelectionSummary summary) {
        return summary.selectedModelObjectIds().isEmpty()
                ? "?"
                : summary.selectedModelObjectIds().get(0).value().toUpperCase();
    }

    private static SelectionSummary observedIdentity(final List<String> selectedIds) {
        return new SelectionSummary(
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                List.of(),
                List.of(),
                List.of(),
                selectedIds.stream().map(ModelObjectId::new).toList());
    }

    private static void awaitQuietly(final CountDownLatch latch) {
        try {
            latch.await(10, TimeUnit.SECONDS);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }

    private static DocumentSnapshot modelDocument(final String documentId, final String modelId) {
        return new DocumentSnapshot(
                documentId,
                documentId,
                "model.moc",
                Optional.empty(),
                Optional.of(new ModelSnapshot(modelId, modelId, List.of(), List.of(), List.of(), List.of())),
                DocumentKind.MODEL,
                Optional.empty(),
                Optional.empty());
    }

    private static RuntimeScheduler directScheduler() {
        return new RuntimeScheduler(
                new DefaultWorkBudgetPolicy(),
                new PluginWorkExecutorRegistry(1, 2, event -> {}, FIXED_CLOCK),
                event -> {});
    }

    // -- fixtures -------------------------------------------------------------

    /** Mutable source: object selection ids can be replaced; each read is counted. */
    private static final class MutableHostSource implements HostSnapshotSource {

        private static final HostArtMesh MESH = new HostArtMesh("mesh-face", "Face Mesh", Optional.empty(), true, true);
        private static final HostParameter PARAMETER =
                new HostParameter("param-angle-x", "Angle X", 0.0, 0.0, -30.0, 30.0, true, true);
        private static final HostModel MODEL =
                new HostModel("model-1", "Model", List.of(PARAMETER), List.of(MESH), List.of());

        final AtomicInteger reads = new AtomicInteger();
        final AtomicInteger concurrentReads = new AtomicInteger();
        final AtomicInteger maxConcurrentReads = new AtomicInteger();
        private final AtomicLong invalidationToken = new AtomicLong();
        private volatile List<String> selectedObjectIds = List.of();
        private volatile HostDocument activeDocument;
        private volatile HostModel activeModel = MODEL;

        void replaceSelection(final List<String> next) {
            selectedObjectIds = List.copyOf(next);
            invalidationToken.incrementAndGet();
        }

        void replaceDocument(final String documentId) {
            replaceDocument(documentId, null, MODEL.modelId());
        }

        void replaceDocument(final String documentId, final String contentId, final String modelId) {
            final HostModel model = new HostModel(modelId, "Model", List.of(PARAMETER), List.of(MESH), List.of());
            activeModel = model;
            activeDocument = documentId == null
                    ? null
                    : new HostDocument(
                            documentId,
                            documentId,
                            DocumentKind.MODEL,
                            documentId + ".cmo3",
                            Optional.empty(),
                            Optional.ofNullable(contentId),
                            Optional.of(model),
                            Optional.empty());
            invalidationToken.incrementAndGet();
        }

        @Override
        public Optional<HostProject> activeProject() {
            return Optional.empty();
        }

        @Override
        public Optional<HostDocument> activeDocument() {
            return Optional.ofNullable(activeDocument);
        }

        @Override
        public Optional<HostModel> activeModel() {
            return Optional.ofNullable(activeModel);
        }

        @Override
        public HostSelection selection() {
            final int inFlight = concurrentReads.incrementAndGet();
            maxConcurrentReads.accumulateAndGet(inFlight, Math::max);
            try {
                return new HostSelection(selectedObjectIds, Optional.empty(), Optional.empty(), Optional.empty());
            } finally {
                concurrentReads.decrementAndGet();
            }
        }

        @Override
        public boolean isHostPresent() {
            return true;
        }

        @Override
        public long invalidationToken() {
            reads.incrementAndGet();
            return invalidationToken.get();
        }
    }

    /** Source whose reads block until released — proves reads cannot stall close/timers. */
    private static final class BlockingHostSource implements HostSnapshotSource {

        final CountDownLatch readEntered = new CountDownLatch(1);
        final CountDownLatch releaseReads = new CountDownLatch(1);
        final AtomicInteger selectionCalls = new AtomicInteger();
        private final AtomicLong token = new AtomicLong(1);
        private volatile List<String> selectedObjectIds = List.of();

        void replaceSelection(final List<String> next) {
            selectedObjectIds = List.copyOf(next);
            token.incrementAndGet();
        }

        private <T> T block(final T value) {
            readEntered.countDown();
            awaitQuietly(releaseReads);
            return value;
        }

        @Override
        public Optional<HostProject> activeProject() {
            return block(Optional.empty());
        }

        @Override
        public Optional<HostDocument> activeDocument() {
            return block(Optional.empty());
        }

        @Override
        public Optional<HostModel> activeModel() {
            return block(Optional.empty());
        }

        @Override
        public HostSelection selection() {
            selectionCalls.incrementAndGet();
            return block(new HostSelection(selectedObjectIds, Optional.empty(), Optional.empty(), Optional.empty()));
        }

        @Override
        public boolean isHostPresent() {
            return true;
        }

        @Override
        public long invalidationToken() {
            readEntered.countDown();
            awaitQuietly(releaseReads);
            return token.get();
        }
    }

    /** Real-adapter composition fixture: mutable document/project/workspace snapshots. */
    private static final class MutableProjectWorkspace implements ProjectWorkspaceAdapter {

        final AtomicInteger activeProjectCalls = new AtomicInteger();
        final AtomicInteger activeDocumentCalls = new AtomicInteger();
        final AtomicInteger activeProjectAndDocumentCalls = new AtomicInteger();
        private volatile Optional<DocumentSnapshot> document = Optional.empty();

        void openDocument(final DocumentSnapshot snapshot) {
            document = Optional.of(snapshot);
        }

        void closeDocument() {
            document = Optional.empty();
        }

        @Override
        public AdapterResult<Optional<ProjectSnapshot>> activeProject() {
            activeProjectCalls.incrementAndGet();
            return AdapterResult.available(Optional.empty());
        }

        @Override
        public AdapterResult<Optional<DocumentSnapshot>> activeDocument() {
            activeDocumentCalls.incrementAndGet();
            return AdapterResult.available(document);
        }

        @Override
        public AdapterResult<ActiveProjectDocument> activeProjectAndDocument() {
            activeProjectAndDocumentCalls.incrementAndGet();
            return AdapterResult.available(new ActiveProjectDocument(Optional.empty(), document));
        }

        @Override
        public AdapterResult<Optional<WorkspaceSnapshot>> workspace() {
            return AdapterResult.available(Optional.empty());
        }

        @Override
        public AdapterResult<ProjectWorkspaceSnapshot> projectWorkspaceSnapshot() {
            return AdapterResult.unavailable(SafeModeDiagnostic.capabilityUnavailable(WORKSPACE_CAPABILITY_ID));
        }
    }
}
