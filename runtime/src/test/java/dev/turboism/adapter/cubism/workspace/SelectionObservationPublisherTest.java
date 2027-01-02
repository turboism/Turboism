package dev.turboism.adapter.cubism.workspace;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.HostSnapshotSource;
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
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.test.concurrent.Await;
import dev.turboism.test.ui.SwingUiTest;
import java.awt.AWTEvent;
import java.awt.Frame;
import java.awt.GraphicsEnvironment;
import java.awt.Toolkit;
import java.awt.event.MouseEvent;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/**
 * Bounded session-driven selection observation: subscriber demand starts a fixed-interval
 * poll whose host reads run on the shared host-read lane, never on the scheduler timer.
 *
 * <p>These tests drive the observer machinery over mutable fixtures; per the production
 * source review they prove plumbing only — {@link HostSessionSnapshotSource#selection()}
 * is currently a constant empty read, so live native object-selection ids are not covered
 * here (documented limitation). The real composition path is exercised through
 * {@link HostSessionSnapshotSource} over a mutable {@link ProjectWorkspaceAdapter} in
 * {@link #sessionSourceObservesDocumentCloseToEmpty()}.</p>
 */
@SwingUiTest
class SelectionObservationPublisherTest {

    private static final Clock FIXED_CLOCK = Clock.fixed(Instant.parse("2026-08-23T00:00:00Z"), ZoneOffset.UTC);
    private static final Duration FAST = Duration.ofMillis(10);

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

        assertTrue(delivered.await(5, TimeUnit.SECONDS));
        assertEquals(1, first.size());
        assertEquals(1, second.size());
        assertEquals(first.get(0).currentSelection(), second.get(0).currentSelection());
    }

    @Test
    void noSubscriptionMeansNoHostReads() throws Exception {
        final MutableHostSource source = new MutableHostSource();
        harness(source);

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
    void concurrentDemandsNeverOverlapPhysicalReads() throws Exception {
        final Object previousGate = installHostGate();
        final MutableHostSource source = new MutableHostSource();
        try {
            harness(source);
            subscribe("plugin.alpha", new ArrayList<>(), new CountDownLatch(1));
            for (int index = 0; index < 8; index++) {
                publisher.requestObservation();
            }

            Await.condition("demand must produce reads", () -> source.reads.get() >= 2, Duration.ofSeconds(2));
            assertEquals(1, source.maxConcurrentReads.get(), "reads must not overlap");
        } finally {
            restoreGate(previousGate);
        }
    }

    @Test
    void hostGateSignalCostsOneReadAndAnIdleSessionReadsNothing() throws Exception {
        final Object previousGate = installHostGate();
        final MutableHostSource source = new MutableHostSource();
        try {
            harness(source);
            final List<SelectionChangedEvent> events = new ArrayList<>();
            final CountDownLatch delivered = new CountDownLatch(1);
            subscribe("plugin.alpha", events, delivered);
            awaitBaselineCommit();
            final int afterBaseline = source.reads.get();

            // With the gate installed the interval never arms: an idle session reads nothing.
            Thread.sleep(80);
            assertEquals(afterBaseline, source.reads.get(), "an idle session must not read the host");

            // One host selection change is one observation.
            source.replaceSelection(List.of("mesh-face"));
            assertTrue(delivered.await(5, TimeUnit.SECONDS));
            assertEquals(afterBaseline + 1, source.reads.get(), "one host signal must cost exactly one read");
        } finally {
            restoreGate(previousGate);
        }
    }

    @Test
    void hostSignalsDuringAReadCollapseIntoOneFurtherRead() throws Exception {
        final Object previousGate = installHostGate();
        final MutableHostSource source = new MutableHostSource();
        try {
            harness(source);
            subscribe("plugin.alpha", new ArrayList<>(), new CountDownLatch(1));
            awaitBaselineCommit();
            source.selectionDelayMillis = 120L;
            final int before = source.reads.get();

            for (int index = 0; index < 6; index++) {
                publisher.requestObservation();
            }

            Await.condition(
                    "coalesced demands must produce exactly two reads",
                    () -> source.reads.get() == before + 2,
                    Duration.ofSeconds(5));
            Thread.sleep(150);
            assertEquals(
                    before + 2,
                    source.reads.get(),
                    "six demands during one in-flight read must cost one further read, not six");
        } finally {
            restoreGate(previousGate);
        }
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
        workspace.onMutate = publisher::requestObservation;
        final List<SelectionChangedEvent> events = new ArrayList<>();
        final CountDownLatch delivered = new CountDownLatch(1);
        subscribe("plugin.alpha", events, delivered);

        // Wait for the initial (silent) baseline commit before mutating.
        awaitBaselineCommit();
        workspace.closeDocument();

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
        assertTrue(firstOpen.await(5, TimeUnit.SECONDS), "opening first document after empty startup must publish");
        assertEquals(List.of(Optional.of("doc-1")), List.copyOf(observed));

        source.replaceDocument(null);
        Await.condition("close transition not observed", () -> observed.size() == 2, Duration.ofSeconds(5));
        source.replaceDocument("doc-2");
        assertTrue(
                reopenAfterClose.await(5, TimeUnit.SECONDS),
                "opening a document after closing the last document must publish");
        assertEquals(List.of(Optional.of("doc-1"), Optional.empty(), Optional.of("doc-2")), List.copyOf(observed));
    }

    @Test
    void beforeOnlySemanticSubscriberActivatesObservation() {
        final Object previousGate = installHostGate();
        try {
            final MutableHostSource source = new MutableHostSource();
            scheduler = directScheduler();
            lane = new SharedAsyncHostReadLane(16);
            broker = new RuntimeEventBroker(scheduler);
            publisher = new SelectionObservationPublisher(
                    source, lane, scheduler, broker, broker.observationBaseline(SelectionObservation.class));
            final RuntimeEventBroker.Owner owner = broker.admit("plugin.before-only");
            broker.subscribe(
                    owner.key(), dev.turboism.sdk.cubism.event.CubismOperationLifecycleEvent.Before.class, event -> {});
            owner.activate();

            // A plugin that only wants the pre-operation phase is still observation demand;
            // dropping it would leave the Before phase without any host read behind it.
            publisher.signalDemand();

            Await.condition(
                    "a Before-only subscriber must still activate observation",
                    () -> source.reads.get() > 0,
                    Duration.ofSeconds(5));
        } finally {
            restoreGate(previousGate);
        }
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
        assertTrue(firstReload.await(5, TimeUnit.SECONDS), "same-content document reload must emit RELOAD_DOCUMENT");

        // Same documentId returning after transient absence also represents a reload.
        source.replaceDocument(null);
        Await.condition(
                "transient detach not observed",
                () -> broker.observationBaseline(SelectionObservation.class)
                        .get()
                        .summary()
                        .activeDocumentId()
                        .isEmpty(),
                Duration.ofSeconds(5));
        source.replaceDocument("doc-2", "content-1", "model-2");
        assertTrue(
                secondReload.await(5, TimeUnit.SECONDS), "same-document return after detach must emit RELOAD_DOCUMENT");
        assertEquals(List.of("ON:doc-2", "AFTER:true:doc-2", "ON:doc-2", "AFTER:true:doc-2"), phases);
    }

    @Test
    void missingHostGateLogsDegradationDiagnosticAndNeverPollsWhileIdle() throws Exception {
        // Without the woven host gate, observation does not fall back to periodic polling:
        // it runs on demand (initial subscription + explicit/event triggers) and logs a
        // structured degradation diagnostic.
        final Object previousGate = removeHostGate();
        final MutableProjectWorkspace workspace = new MutableProjectWorkspace();
        workspace.openDocument(modelDocument("doc-1", "model-1"));
        final AtomicInteger selectionCalls = new AtomicInteger();
        final HostSnapshotSource source = HostSessionSnapshotSource.forSession(workspace, () -> {
            selectionCalls.incrementAndGet();
            return HostSnapshotSource.HostSelection.empty();
        });
        final List<String> diagnostics = new java.util.concurrent.CopyOnWriteArrayList<>();
        dev.turboism.runtime.log.RuntimeDiagnostics.install((level, component, message, failure) -> {
            if ("selection-observation".equals(component)) {
                diagnostics.add(level + ":" + message);
            }
        });
        try {
            harness(source);
            subscribe("plugin.alpha", new ArrayList<>(), new CountDownLatch(1));

            Await.condition(
                    "initial subscription demand must still trigger one observation",
                    () -> selectionCalls.get() == 1,
                    Duration.ofSeconds(5));
            Thread.sleep(200L);
            assertEquals(1, selectionCalls.get(), "missing host gate must not start periodic background polling");
            assertTrue(
                    diagnostics.stream().anyMatch(entry -> entry.contains("SELECTION_OBSERVATION_DEGRADED")),
                    "missing host gate must emit a structured degradation diagnostic: " + diagnostics);

            // Explicit on-demand re-trigger still works cleanly.
            publisher.requestObservation();
            Await.condition(
                    "explicit on-demand re-trigger must run one observation",
                    () -> selectionCalls.get() == 2,
                    Duration.ofSeconds(5));
            publisher.close();
            lane.close();

            assertEquals(
                    selectionCalls.get(),
                    workspace.activeDocumentCalls.get(),
                    "each observation must invoke activeDocument() exactly once");
            assertEquals(0, workspace.activeProjectCalls.get(), "observations must not call activeProject()");
            assertEquals(
                    0,
                    workspace.activeProjectAndDocumentCalls.get(),
                    "observations must not call activeProjectAndDocument()");
        } finally {
            dev.turboism.runtime.log.RuntimeDiagnostics.clear();
            restoreGate(previousGate);
        }
    }

    @Test
    void zeroSubscriptionRegistersNoAwtListenersAndHealthyPathOmitsDegradedInputListener() {
        final Object previousGate = installHostGate();
        final MutableHostSource source = new MutableHostSource();
        try {
            final int baselineWindowListeners = windowListenerCount();
            final int baselineInputListeners = inputListenerCount();
            harness(source);

            assertFalse(publisher.isWindowListenerInstalled(), "zero demand must not install window listener");
            assertFalse(
                    publisher.isDegradedInputListenerInstalled(),
                    "zero demand must not install degraded input listener");
            assertEquals(baselineWindowListeners, windowListenerCount());
            assertEquals(baselineInputListeners, inputListenerCount());

            final RuntimeEventBroker.Owner owner = broker.admit("plugin.healthy-demand");
            final Registration registration = broker.subscribe(owner.key(), SelectionChangedEvent.class, ignored -> {});
            owner.activate();
            awaitBaselineCommit();

            if (!GraphicsEnvironment.isHeadless()) {
                assertTrue(publisher.isWindowListenerInstalled(), "active demand must install window listener");
                assertFalse(
                        publisher.isDegradedInputListenerInstalled(),
                        "healthy host gate path must not install degraded input listener");
                assertEquals(baselineWindowListeners + 1, windowListenerCount());
                assertEquals(baselineInputListeners, inputListenerCount());
            }

            registration.close();
            assertFalse(publisher.isWindowListenerInstalled(), "unsubscribing must detach window listener");
            assertFalse(publisher.isDegradedInputListenerInstalled());
            assertEquals(baselineWindowListeners, windowListenerCount());
            assertEquals(baselineInputListeners, inputListenerCount());
        } finally {
            restoreGate(previousGate);
        }
    }

    @Test
    void missingHostGateMountsDegradedInputListenerAndUnmountsOnUnsubscribe() {
        final Object previousGate = removeHostGate();
        final MutableHostSource source = new MutableHostSource();
        try {
            final int baselineWindowListeners = windowListenerCount();
            final int baselineInputListeners = inputListenerCount();
            harness(source);

            assertFalse(publisher.isWindowListenerInstalled());
            assertFalse(publisher.isDegradedInputListenerInstalled());
            assertEquals(baselineWindowListeners, windowListenerCount());
            assertEquals(baselineInputListeners, inputListenerCount());

            final RuntimeEventBroker.Owner owner = broker.admit("plugin.missing-gate");
            final Registration registration = broker.subscribe(owner.key(), SelectionChangedEvent.class, ignored -> {});
            owner.activate();
            awaitBaselineCommit();

            if (!GraphicsEnvironment.isHeadless()) {
                assertTrue(publisher.isWindowListenerInstalled());
                assertTrue(
                        publisher.isDegradedInputListenerInstalled(),
                        "missing host gate with active demand must mount degraded input listener");
                assertEquals(baselineWindowListeners + 1, windowListenerCount());
                assertEquals(baselineInputListeners + 1, inputListenerCount());
            }

            registration.close();
            assertFalse(publisher.isWindowListenerInstalled());
            assertFalse(publisher.isDegradedInputListenerInstalled());
            assertEquals(baselineWindowListeners, windowListenerCount());
            assertEquals(baselineInputListeners, inputListenerCount());
        } finally {
            restoreGate(previousGate);
        }
    }

    @Test
    void observationFailureMountsDegradedInputListenerAndRecoveryUnmountsIt() {
        final Object previousGate = installHostGate();
        final FlakyHostSource source = new FlakyHostSource();
        source.failReads.set(true);
        try {
            final int baselineInputListeners = inputListenerCount();
            harness(source);

            final RuntimeEventBroker.Owner owner = broker.admit("plugin.flaky-recovery");
            broker.subscribe(owner.key(), SelectionChangedEvent.class, ignored -> {});
            owner.activate();

            Await.condition(
                    "first failing observation did not run", () -> source.reads.get() >= 1, Duration.ofSeconds(5));
            if (!GraphicsEnvironment.isHeadless()) {
                Await.condition(
                        "observation failure must mount degraded input listener",
                        () -> publisher.isDegradedInputListenerInstalled(),
                        Duration.ofSeconds(5));
                assertTrue(publisher.isWindowListenerInstalled());
                assertEquals(baselineInputListeners + 1, inputListenerCount());
            }

            // Recover: a degraded mouse release triggers a fresh observation that succeeds and unmounts the listener.
            source.failReads.set(false);
            publisher.onDegradedInputEvent(new MouseEvent(
                    new javax.swing.JPanel(),
                    MouseEvent.MOUSE_RELEASED,
                    System.currentTimeMillis(),
                    0,
                    1,
                    1,
                    1,
                    false));

            awaitBaselineCommit();
            if (!GraphicsEnvironment.isHeadless()) {
                Await.condition(
                        "successful recovery must unmount degraded input listener",
                        () -> !publisher.isDegradedInputListenerInstalled(),
                        Duration.ofSeconds(5));
                assertTrue(publisher.isWindowListenerInstalled());
                assertEquals(baselineInputListeners, inputListenerCount());
            }
        } finally {
            restoreGate(previousGate);
        }
    }

    @Test
    void unsubscribingDetachesFrameTitlePropertyListeners() {
        if (GraphicsEnvironment.isHeadless()) {
            return;
        }
        final Object previousGate = installHostGate();
        final Frame frame = new Frame("selection-demand-test");
        try {
            final int baselineTitleListeners = frame.getPropertyChangeListeners("title").length;
            final MutableHostSource source = new MutableHostSource();
            harness(source);
            assertEquals(
                    baselineTitleListeners,
                    frame.getPropertyChangeListeners("title").length,
                    "zero demand must not attach Frame title listeners");

            final RuntimeEventBroker.Owner owner = broker.admit("plugin.frame-title");
            final Registration registration = broker.subscribe(owner.key(), SelectionChangedEvent.class, ignored -> {});
            owner.activate();
            awaitBaselineCommit();
            assertEquals(baselineTitleListeners + 1, frame.getPropertyChangeListeners("title").length);

            registration.close();
            assertEquals(
                    baselineTitleListeners,
                    frame.getPropertyChangeListeners("title").length,
                    "unsubscribing must detach Frame title listeners");
        } finally {
            frame.dispose();
            restoreGate(previousGate);
        }
    }

    private static int windowListenerCount() {
        if (GraphicsEnvironment.isHeadless()) {
            return 0;
        }
        return Toolkit.getDefaultToolkit().getAWTEventListeners(AWTEvent.WINDOW_EVENT_MASK).length;
    }

    private static int inputListenerCount() {
        if (GraphicsEnvironment.isHeadless()) {
            return 0;
        }
        return Toolkit.getDefaultToolkit()
                .getAWTEventListeners(AWTEvent.MOUSE_EVENT_MASK | AWTEvent.KEY_EVENT_MASK)
                .length;
    }

    // -- harness ------------------------------------------------------------

    private void harness(final HostSnapshotSource source) {
        scheduler = directScheduler();
        lane = new SharedAsyncHostReadLane(16);
        broker = new RuntimeEventBroker(scheduler);
        publisher = new SelectionObservationPublisher(
                source, lane, scheduler, broker, broker.observationBaseline(SelectionObservation.class));
        // The woven host gate reports every selection change; the fixtures stand in for it.
        final Runnable demand = publisher::requestObservation;
        if (source instanceof MutableHostSource mutable) {
            mutable.onMutate = demand;
        }
        if (source instanceof BlockingHostSource blocking) {
            blocking.onMutate = demand;
        }
        publisher.signalDemand();
    }

    /** Marks the woven parameter-row gate as installed for the duration of one test. */
    private static Object installHostGate() {
        final java.util.Properties properties = System.getProperties();
        return properties.setProperty(
                dev.turboism.adapter.cubism.optimization.paramrow.ParameterRowRepaintBridge.SELECTION_UPDATE_PROPERTY,
                "test-gate");
    }

    /** Removes the gate slot so the fallback interval is the only trigger. */
    private static Object removeHostGate() {
        return System.getProperties()
                .remove(
                        dev.turboism.adapter.cubism.optimization.paramrow.ParameterRowRepaintBridge
                                .SELECTION_UPDATE_PROPERTY);
    }

    private static void restoreGate(final Object previous) {
        final java.util.Properties properties = System.getProperties();
        final String key =
                dev.turboism.adapter.cubism.optimization.paramrow.ParameterRowRepaintBridge.SELECTION_UPDATE_PROPERTY;
        if (previous == null) {
            properties.remove(key);
        } else {
            properties.setProperty(key, String.valueOf(previous));
        }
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
        volatile Runnable onMutate = () -> {};
        volatile long selectionDelayMillis;
        private final AtomicLong invalidationToken = new AtomicLong();
        private volatile List<String> selectedObjectIds = List.of();
        private volatile HostDocument activeDocument;
        private volatile HostModel activeModel = MODEL;

        void replaceSelection(final List<String> next) {
            selectedObjectIds = List.copyOf(next);
            invalidationToken.incrementAndGet();
            onMutate.run();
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
            onMutate.run();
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
                final long delay = selectionDelayMillis;
                if (delay > 0L) {
                    try {
                        Thread.sleep(delay);
                    } catch (InterruptedException interrupted) {
                        Thread.currentThread().interrupt();
                    }
                }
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
        private volatile List<String> selectedObjectIds = List.of();

        volatile Runnable onMutate = () -> {};

        void replaceSelection(final List<String> next) {
            selectedObjectIds = List.copyOf(next);
            onMutate.run();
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
            return 0L;
        }
    }

    /** Real-adapter composition fixture: mutable document/project/workspace snapshots. */
    private static final class MutableProjectWorkspace implements ProjectWorkspaceAdapter {

        final AtomicInteger activeProjectCalls = new AtomicInteger();
        final AtomicInteger activeDocumentCalls = new AtomicInteger();
        final AtomicInteger activeProjectAndDocumentCalls = new AtomicInteger();
        private volatile Optional<DocumentSnapshot> document = Optional.empty();
        volatile Runnable onMutate = () -> {};

        void openDocument(final DocumentSnapshot snapshot) {
            document = Optional.of(snapshot);
            onMutate.run();
        }

        void closeDocument() {
            document = Optional.empty();
            onMutate.run();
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

    /** Source that can fail on demand to exercise degraded input listener mount and recovery unmount. */
    private static final class FlakyHostSource implements HostSnapshotSource {
        final AtomicInteger reads = new AtomicInteger();
        final java.util.concurrent.atomic.AtomicBoolean failReads = new java.util.concurrent.atomic.AtomicBoolean();

        @Override
        public Optional<HostProject> activeProject() {
            return Optional.empty();
        }

        @Override
        public Optional<HostDocument> activeDocument() {
            return Optional.empty();
        }

        @Override
        public Optional<HostModel> activeModel() {
            return Optional.empty();
        }

        @Override
        public HostSelection selection() {
            reads.incrementAndGet();
            if (failReads.get()) {
                throw new IllegalStateException("simulated host read failure");
            }
            return HostSelection.empty();
        }

        @Override
        public boolean isHostPresent() {
            return true;
        }

        @Override
        public long invalidationToken() {
            return reads.get();
        }
    }
}
