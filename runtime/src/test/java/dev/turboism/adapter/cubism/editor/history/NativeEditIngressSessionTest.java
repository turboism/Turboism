package dev.turboism.adapter.cubism.editor.history;

import static dev.turboism.adapter.cubism.editor.EditorTestFixtures.internal;
import static dev.turboism.adapter.cubism.editor.EditorTestFixtures.method;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.mapping.verification.StaticSelector;
import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.event.CubismOperation;
import dev.turboism.sdk.cubism.event.CubismOperationOrigin;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * Verifies the ingress session attaches, drains on the host event thread, and detaches without
 * turning a temporary disconnect into a permanent one.
 */
public class NativeEditIngressSessionTest {

    @org.junit.jupiter.api.AfterEach
    void releaseSharedHook() {
        // The hook bridges are process-wide by design, so a test must not leave them bound.
        NativeEditBeginBridge.reset();
        NativeUndoManagerBridge.reset();
    }

    @Test
    void aHostEditIsPublishedAfterTheDrainMovesOffTheHostThread() {
        final Fixture fixture = new Fixture();
        assertTrue(fixture.session.bind(1L, fixture.resolver));

        fixture.manager.commit(new PartMembershipEntry("BodyMesh", true));

        assertEquals(1, fixture.posted.size(), "the callback only posts, it does not drain");
        assertEquals(0, fixture.published.size(), "nothing is published inside the host listener loop");
        fixture.runPosted();

        assertEquals(1, fixture.published.size());
        assertEquals(
                CubismOperation.SET_HIERARCHY_PARENT, fixture.published.get(0).operation());
        assertEquals(CubismOperationOrigin.HOST_UI, fixture.published.get(0).origin());
        assertEquals(1, fixture.session.drainCount());
    }

    @Test
    void severalHostTransitionsPostAtMostOneDrain() {
        final Fixture fixture = new Fixture();
        fixture.session.bind(1L, fixture.resolver);

        fixture.manager.commit(new PartMembershipEntry("BodyMesh", true));
        fixture.manager.commit(new PartMembershipEntry("OtherMesh", true));
        fixture.manager.undo();

        assertEquals(3, fixture.session.notificationCount());
        assertEquals(1, fixture.session.drainRequestCount());
        assertEquals(1, fixture.posted.size(), "a burst of host callbacks must not post per callback");

        fixture.runPosted();
        assertEquals(1, fixture.session.drainCount());
        assertEquals(1, fixture.published.size(), "the burst collapses into one net observation");
    }

    @Test
    void rebindingToTheSameManagerAndGenerationIsANoOp() {
        final Fixture fixture = new Fixture();

        assertTrue(fixture.session.bind(1L, fixture.resolver));
        assertTrue(fixture.session.bind(1L, fixture.resolver));

        assertEquals(1, fixture.session.bindCount());
        assertEquals(1, fixture.manager.listenerCount());
    }

    @Test
    void aDocumentSwitchDetachesTheOldListenerBeforeAttachingTheNewOne() {
        final Fixture fixture = new Fixture();
        fixture.session.bind(1L, fixture.resolver);
        final NativeUndoIngressObserverTest.Manager previous = fixture.manager;

        fixture.replaceManager();
        assertTrue(fixture.session.bind(1L, fixture.resolver));

        assertEquals(2, fixture.session.bindCount());
        assertEquals(0, previous.listenerCount(), "the previous listener must be gone");
        assertEquals(1, fixture.manager.listenerCount());
    }

    @Test
    void deactivatingForATemporaryDisconnectStillAllowsARebind() {
        final Fixture fixture = new Fixture();
        fixture.session.bind(1L, fixture.resolver);

        fixture.session.deactivate();
        assertFalse(fixture.session.isAttached());

        assertTrue(
                fixture.session.bind(2L, fixture.resolver),
                "safe-mode cleanup must not permanently disable observation");
        assertEquals(2, fixture.session.bindCount(), "the rebind is a real binding, not a no-op");
    }

    @Test
    void closingIsTerminalAndRefusesLaterBindings() {
        final Fixture fixture = new Fixture();
        fixture.session.bind(1L, fixture.resolver);

        fixture.session.close();
        fixture.session.close();

        assertFalse(fixture.session.bind(2L, fixture.resolver));
        assertEquals(0, fixture.manager.listenerCount());
    }

    @Test
    void aHostWithoutAUsableResolverLeavesTheSessionInactiveWithoutThrowing() {
        final Fixture fixture = new Fixture();

        assertFalse(fixture.session.bind(1L, fixture.resolverWithoutManager()));
        assertFalse(fixture.session.isAttached());
        assertEquals(0, fixture.manager.listenerCount());
        fixture.session.close();
    }

    @Test
    void anEditorThatIsStillStartingDoesNotSpawnARetryThreadAndBindsWhenSignaled() {
        // The runtime admits a host as soon as its classes are available, which is before the
        // Editor has built its app controller. The first resolve therefore finds nothing, and the
        // session must stay quiescent until an explicit host/document readiness signal arrives.
        final Fixture fixture = new Fixture();
        App.clearForTest();

        assertFalse(fixture.session.bind(1L, fixture.resolver));
        assertFalse(fixture.session.isAttached(), "nothing is attached while the Editor is starting");
        assertFalse(fixture.retryThreadRunning(), "no background retry polling thread may be spawned");

        fixture.makeEditorReady();
        fixture.session.retryBinding();
        assertEquals(1, fixture.posted.size(), "the readiness signal is posted once");
        fixture.runPosted();

        assertTrue(fixture.session.isAttached(), "the readiness signal binds the ingress");
        assertEquals(1, fixture.session.bindCount());
        assertEquals(1, fixture.manager.listenerCount(), "the real listener is registered");
        fixture.session.close();
    }

    @Test
    void aLatestGenerationRecoverySignalIsNotLostBehindAnOlderQueuedSignal() {
        final Fixture fixture = new Fixture();
        App.clearForTest();

        assertFalse(fixture.session.bind(1L, fixture.resolver));
        fixture.makeEditorReady();
        fixture.session.retryBinding();
        assertEquals(1, fixture.posted.size(), "generation A recovery is queued");

        fixture.replaceManager();
        App.clearForTest();
        assertFalse(fixture.session.bind(2L, fixture.resolver));

        fixture.makeEditorReady();
        fixture.session.retryBinding();
        assertEquals(1, fixture.posted.size(), "the latest request coalesces into the existing queue slot");

        fixture.runPosted();

        assertTrue(fixture.session.isAttached(), "generation B must be recovered");
        assertEquals(1, fixture.session.bindCount());
        assertEquals(1, fixture.manager.listenerCount());
        fixture.session.close();
    }

    @Test
    void repeatedRebindSignalsDoNotQueueOrAttachAnotherListener() {
        final Fixture fixture = new Fixture();
        App.clearForTest();

        assertFalse(fixture.session.bind(1L, fixture.resolver));
        fixture.makeEditorReady();

        fixture.session.retryBinding();
        fixture.session.retryBinding();

        assertEquals(1, fixture.posted.size(), "rebind signals must be coalesced");
        fixture.runPosted();
        fixture.session.retryBinding();
        fixture.runPosted();

        assertEquals(1, fixture.session.bindCount());
        assertEquals(1, fixture.manager.listenerCount(), "the manager has one listener");
        fixture.session.close();
    }

    @Test
    void queuedRebindFromAnOlderGenerationCannotReplaceTheNewBinding() {
        final Fixture fixture = new Fixture();
        App.clearForTest();

        assertFalse(fixture.session.bind(1L, fixture.resolver));
        fixture.session.retryBinding();
        assertEquals(1, fixture.posted.size());

        fixture.replaceManager();
        assertTrue(fixture.session.bind(2L, fixture.resolver));
        fixture.runPosted();

        assertEquals(1, fixture.session.bindCount(), "the stale queued request did not rebind");
        assertEquals(1, fixture.manager.listenerCount());
        fixture.session.close();
    }

    @Test
    void closingCancelsAQueuedRebindAndIgnoresSubsequentSignals() {
        final Fixture fixture = new Fixture();
        App.clearForTest();

        assertFalse(fixture.session.bind(1L, fixture.resolver));
        fixture.makeEditorReady();
        fixture.session.retryBinding();
        fixture.session.close();
        fixture.runPosted();
        fixture.session.retryBinding();

        assertTrue(fixture.posted.isEmpty(), "a closed session must not enqueue retries");
        assertFalse(fixture.session.isAttached());
        assertEquals(0, fixture.manager.listenerCount());
    }

    @Test
    void deactivationCancelsAQueuedRebindButAllowsALaterExplicitBind() {
        final Fixture fixture = new Fixture();
        App.clearForTest();

        assertFalse(fixture.session.bind(1L, fixture.resolver));
        fixture.makeEditorReady();
        fixture.session.retryBinding();
        fixture.session.deactivate();
        fixture.runPosted();
        fixture.session.retryBinding();

        assertTrue(fixture.posted.isEmpty(), "a deactivated session must not enqueue retries");
        assertFalse(fixture.session.isAttached());
        assertEquals(0, fixture.manager.listenerCount());
        assertTrue(fixture.session.bind(2L, fixture.resolver));
        assertEquals(1, fixture.manager.listenerCount());
        fixture.session.close();
    }

    @Test
    void anObservedNativeEditStartIsPublishedBeforeItsConfirmedOperation() {
        final Fixture fixture = new Fixture();
        fixture.session.bind(1L, fixture.resolver);

        // The host enters beginEdit, which queues a start and asks for a drain, and then commits,
        // which the listener reports on the same thread before beginEdit returns.
        NativeEditBeginBridge.ingress().accept("Add Part");
        fixture.manager.commit(new PartMembershipEntry("BodyMesh", true));

        assertEquals(1, fixture.posted.size(), "both observations share one coalesced drain");
        assertTrue(fixture.starts.isEmpty(), "the host entry publishes nothing itself");

        fixture.runPosted();

        assertEquals(List.of(Optional.of("Add Part")), fixture.starts);
        assertEquals(1, fixture.published.size(), "the commit is published after the start");
        assertEquals(
                CubismOperation.SET_HIERARCHY_PARENT, fixture.published.get(0).operation());
    }

    @Test
    void deactivatingReleasesTheHookSoAnEditIsNotQueuedForAClosedSession() {
        final Fixture fixture = new Fixture();
        fixture.session.bind(1L, fixture.resolver);
        fixture.session.deactivate();

        NativeEditBeginBridge.ingress().accept("Add Part");

        assertTrue(fixture.posted.isEmpty(), "no drain is posted for a detached session");
        assertEquals(1, NativeEditBeginBridge.unboundCount());
    }

    @Test
    void aPublisherFailureDoesNotEscapeTheHostEventThread() {
        final Fixture fixture = new Fixture();
        fixture.failPublications = true;
        fixture.session.bind(1L, fixture.resolver);

        fixture.manager.commit(new PartMembershipEntry("BodyMesh", true));
        fixture.runPosted();

        assertTrue(fixture.published.isEmpty());
    }

    @Test
    void preCommitBeginBridgeEmitsHistoryLifecycleBeforePrecedingOnAndAfter() throws Exception {
        final dev.turboism.core.runtime.RuntimeScheduler scheduler = dev.turboism.testkit.RuntimeTestKit.scheduler();
        try {
            final dev.turboism.core.event.RuntimeEventBroker broker =
                    new dev.turboism.core.event.RuntimeEventBroker(scheduler);
            final List<String> historyPhases = new java.util.concurrent.CopyOnWriteArrayList<>();
            final java.util.concurrent.CountDownLatch delivered = new java.util.concurrent.CountDownLatch(3);
            final dev.turboism.core.event.RuntimeEventBroker.Owner owner = broker.admit("history-before-order");
            broker.subscribe(owner.key(), dev.turboism.sdk.cubism.event.HistoryLifecycleEvent.class, event -> {
                if (event instanceof dev.turboism.sdk.cubism.event.HistoryLifecycleEvent.Before before) {
                    historyPhases.add("BEFORE:" + before.kind());
                    delivered.countDown();
                } else if (event instanceof dev.turboism.sdk.cubism.event.HistoryLifecycleEvent.On on) {
                    historyPhases.add("ON:" + on.kind());
                    delivered.countDown();
                } else if (event instanceof dev.turboism.sdk.cubism.event.HistoryLifecycleEvent.After after) {
                    historyPhases.add("AFTER:" + after.kind());
                    delivered.countDown();
                }
            });
            owner.activate();

            final HistoryLifecycleEvents historyEvents = new HistoryLifecycleEvents();
            historyEvents.attachEventBroker(broker);
            final List<Runnable> posted = new ArrayList<>();
            final List<dev.turboism.sdk.cubism.history.HistoryEntryDetail> observedDetails = new ArrayList<>();
            final NativeUndoIngressObserverTest.Manager manager = new NativeUndoIngressObserverTest.Manager();
            final VerifiedMemberResolver resolver = resolver(manager);
            final NativeEditIngressSession session = new NativeEditIngressSession(
                    (operation, origin, subject, label) -> {},
                    label -> {},
                    posted::add,
                    historyEvents,
                    observedDetails::add);
            try {
                assertTrue(session.bind(1L, resolver));

                NativeEditBeginBridge.ingress().accept("Add Part");
                manager.commit(new PartMembershipEntry("BodyMesh", true));

                final List<Runnable> pending = List.copyOf(posted);
                posted.clear();
                for (final Runnable task : pending) {
                    task.run();
                }

                assertTrue(delivered.await(5, java.util.concurrent.TimeUnit.SECONDS));
                assertEquals(List.of("BEFORE:RECORD", "ON:RECORD", "AFTER:RECORD"), historyPhases);
                assertEquals(1, observedDetails.size());
            } finally {
                session.close();
            }
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void primaryManagerEventsAreFilteredAtBridgeWhileStandaloneManagersStillRoute() {
        final Fixture fixture = new Fixture();
        final List<Object> standaloneObserved = new ArrayList<>();
        fixture.session.setStandaloneManagerObserver((mgr, res, kind) -> standaloneObserved.add(mgr));
        try {
            assertTrue(fixture.session.bind(1L, fixture.resolver));
            assertTrue(NativeUndoManagerBridge.isPrimaryManager(fixture.manager));

            NativeUndoManagerBridge.observeIngress().accept(fixture.manager, NativeUndoManagerBridge.OP_UNDO);
            assertEquals(0, fixture.posted.size(), "primary CUndoManager bridge event must be skipped before EDT");
            assertEquals(0, NativeUndoManagerBridge.pendingCount());
            assertEquals(1L, NativeUndoManagerBridge.primarySkippedCount());

            final Object standalone = new Object();
            NativeUndoManagerBridge.observeIngress().accept(standalone, NativeUndoManagerBridge.OP_UNDO);
            assertEquals(1, fixture.posted.size(), "standalone CUndoManager must still schedule drain");
            fixture.runPosted();

            assertEquals(List.of(standalone), standaloneObserved);
            assertEquals(1, fixture.published.size());
            assertEquals(CubismOperation.UNDO, fixture.published.get(0).operation());
        } finally {
            fixture.session.close();
        }
        assertFalse(NativeUndoManagerBridge.isPrimaryManager(fixture.manager));
    }

    @Test
    void layeredDemandCapturesCommitMetadataWithoutSubscribersAndPublishesImmediatelyOnSubscribe() throws Exception {
        final dev.turboism.core.runtime.RuntimeScheduler scheduler = dev.turboism.testkit.RuntimeTestKit.scheduler();
        try {
            final dev.turboism.core.event.RuntimeEventBroker broker =
                    new dev.turboism.core.event.RuntimeEventBroker(scheduler);
            final Fixture fixture = new Fixture();
            fixture.session.attachEventBroker(broker);
            try {
                assertFalse(fixture.session.hasObservationDemand());
                assertFalse(fixture.session.hasEventPublicationDemand());
                assertTrue(fixture.session.hasCommitCaptureDemand());
                assertFalse(fixture.session.hasBeforeDemand());

                assertTrue(fixture.session.bind(1L, fixture.resolver));
                assertFalse(fixture.session.isCanvasMoveGestureAttached());
                assertFalse(NativeEditBeginBridge.isDemandEnabled());

                // With no subscribers, beginEdit and primary CUndoManager bridge are skipped before EDT,
                // while primary commits still capture commit-time metadata without publishing events.
                NativeEditBeginBridge.ingress().accept("Skipped Edit");
                NativeUndoManagerBridge.observeIngress().accept(fixture.manager, NativeUndoManagerBridge.OP_ADD_EDIT);
                assertTrue(fixture.posted.isEmpty(), "Before bridge and primary bridge must not post EDT work");

                final PartMembershipEntry capturedOnly = new PartMembershipEntry("BodyMesh", true);
                fixture.manager.commit(capturedOnly);
                assertEquals(1, fixture.posted.size(), "commit capture schedules EDT drain for tip metadata");
                fixture.runPosted();

                assertTrue(
                        EditorHistoryMetadataRegistry.observed(capturedOnly).isPresent(),
                        "commit-time detail must be persisted for on-demand snapshots without subscribers");
                assertTrue(fixture.published.isEmpty(), "no semantic events published without subscribers");
                assertTrue(fixture.starts.isEmpty(), "no Before starts published without Before subscribers");

                // Subscribe to HistoryLifecycleEvent.After + SelectionChangedEvent (HistoryPanelPlugin pattern)
                final dev.turboism.core.event.RuntimeEventBroker.Owner owner = broker.admit("history-observer");
                final var subscription = broker.subscribe(
                        owner.key(), dev.turboism.sdk.cubism.event.HistoryLifecycleEvent.After.class, event -> {});
                final var selectionSubscription = broker.subscribe(
                        owner.key(), dev.turboism.sdk.cubism.event.SelectionChangedEvent.class, event -> {});
                owner.activate();

                assertTrue(fixture.session.hasObservationDemand());
                assertTrue(fixture.session.hasEventPublicationDemand());
                assertFalse(broker.hasObserversFor(dev.turboism.sdk.cubism.event.HistoryLifecycleEvent.Before.class));
                assertFalse(fixture.session.hasBeforeDemand(), "After-only subscriber must not enable Before bridge");
                assertFalse(NativeEditBeginBridge.isDemandEnabled());
                assertTrue(
                        fixture.posted.isEmpty(),
                        "commit capture already tracks baseline, so subscribing requires no deferred baseline resync");

                // Immediate commit right after subscribing must be published with zero silent drops
                NativeEditBeginBridge.ingress().accept("After Wakeup");
                fixture.manager.commit(new PartMembershipEntry("OtherMesh", true));
                assertEquals(1, fixture.posted.size());
                fixture.runPosted();

                assertTrue(fixture.starts.isEmpty(), "Before bridge remains gated with no Before subscribers");
                assertEquals(1, fixture.published.size());
                assertEquals(
                        CubismOperation.SET_HIERARCHY_PARENT,
                        fixture.published.get(0).operation());

                // Subscribing to Before enables NativeEditBeginBridge
                final var beforeSubscription = broker.subscribe(
                        owner.key(),
                        dev.turboism.sdk.cubism.event.CubismOperationLifecycleEvent.Before.class,
                        event -> {});
                assertTrue(fixture.session.hasBeforeDemand());
                assertTrue(NativeEditBeginBridge.isDemandEnabled());

                NativeEditBeginBridge.ingress().accept("With Before");
                assertEquals(1, fixture.posted.size());
                fixture.runPosted();
                assertEquals(List.of(Optional.of("With Before")), fixture.starts);

                // Unsubscribing everything disables event publication and Before while keeping commit capture
                beforeSubscription.close();
                selectionSubscription.close();
                subscription.close();
                assertFalse(fixture.session.hasObservationDemand());
                assertFalse(fixture.session.hasBeforeDemand());
                assertTrue(fixture.session.hasCommitCaptureDemand());
                assertFalse(NativeEditBeginBridge.isDemandEnabled());
            } finally {
                fixture.session.close();
            }
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void afterOnlyLifecycleSubscriptionsKeepBeforeDemandFalse() throws Exception {
        final dev.turboism.core.runtime.RuntimeScheduler scheduler = dev.turboism.testkit.RuntimeTestKit.scheduler();
        try {
            final dev.turboism.core.event.RuntimeEventBroker broker =
                    new dev.turboism.core.event.RuntimeEventBroker(scheduler);
            final Fixture fixture = new Fixture();
            fixture.session.attachEventBroker(broker);
            try {
                assertTrue(fixture.session.bind(1L, fixture.resolver));
                final dev.turboism.core.event.RuntimeEventBroker.Owner owner = broker.admit("command-palette-and-mcp");
                final var s1 = broker.subscribe(
                        owner.key(), dev.turboism.sdk.cubism.event.HistoryLifecycleEvent.After.class, event -> {});
                final var s2 = broker.subscribe(
                        owner.key(),
                        dev.turboism.sdk.cubism.event.ProjectDocumentLifecycleEvent.After.class,
                        event -> {});
                final var s3 = broker.subscribe(
                        owner.key(), dev.turboism.sdk.cubism.event.ModelObjectLifecycleEvent.After.class, event -> {});
                final var s4 = broker.subscribe(
                        owner.key(),
                        dev.turboism.sdk.cubism.event.ParameterStructureLifecycleEvent.After.class,
                        event -> {});
                final var s5 = broker.subscribe(
                        owner.key(), dev.turboism.sdk.cubism.modeling.ArtPathLifecycleEvent.After.class, event -> {});
                final var s6 = broker.subscribe(
                        owner.key(), dev.turboism.sdk.cubism.modeling.AliasLifecycleEvent.After.class, event -> {});
                final var s7 = broker.subscribe(
                        owner.key(), dev.turboism.sdk.cubism.modeling.GlueLifecycleEvent.After.class, event -> {});
                owner.activate();

                assertFalse(
                        fixture.session.hasBeforeDemand(),
                        "After-only lifecycle subscriptions must not enable native edit-begin hook demand");
                assertFalse(NativeEditBeginBridge.isDemandEnabled());

                // Subscribing to parent HistoryLifecycleEvent.class (which includes Before) DOES enable Before demand.
                final var parentSub = broker.subscribe(
                        owner.key(), dev.turboism.sdk.cubism.event.HistoryLifecycleEvent.class, event -> {});
                assertTrue(fixture.session.hasBeforeDemand());
                assertTrue(NativeEditBeginBridge.isDemandEnabled());

                parentSub.close();
                assertFalse(fixture.session.hasBeforeDemand());
                assertFalse(NativeEditBeginBridge.isDemandEnabled());

                s7.close();
                s6.close();
                s5.close();
                s4.close();
                s3.close();
                s2.close();
                s1.close();
            } finally {
                fixture.session.close();
            }
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void completelyDormantSessionWakesUpWithSynchronousBarrierAndPublishesImmediateCommit() throws Exception {
        final dev.turboism.core.runtime.RuntimeScheduler scheduler = dev.turboism.testkit.RuntimeTestKit.scheduler();
        try {
            final dev.turboism.core.event.RuntimeEventBroker broker =
                    new dev.turboism.core.event.RuntimeEventBroker(scheduler);
            final Fixture fixture = new Fixture();
            fixture.session.attachEventBroker(broker);
            fixture.session.setCommitCaptureDemand(false);
            try {
                assertTrue(fixture.session.bind(1L, fixture.resolver));
                assertFalse(fixture.session.hasObservationDemand());
                assertFalse(fixture.session.hasCommitCaptureDemand());

                // Dormant native edit must not post EDT work
                fixture.manager.commit(new PartMembershipEntry("DormantMesh", true));
                assertTrue(fixture.posted.isEmpty(), "completely dormant session must not post EDT work");

                // Subscribe and immediately commit before any EDT task runs
                final dev.turboism.core.event.RuntimeEventBroker.Owner owner = broker.admit("dynamic-subscriber");
                broker.subscribe(
                        owner.key(), dev.turboism.sdk.cubism.event.HistoryLifecycleEvent.After.class, event -> {});
                owner.activate();

                fixture.manager.commit(new PartMembershipEntry("ImmediateMesh", true));
                fixture.runPosted();

                assertEquals(
                        1,
                        fixture.published.size(),
                        "immediate post-wakeup edit must be published and dormant edit must not be replayed");
                assertEquals(
                        CubismOperation.SET_HIERARCHY_PARENT,
                        fixture.published.get(0).operation());
            } finally {
                fixture.session.close();
            }
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void legacyHookDemandWakesUpDormantSessionWithoutEventBrokerSubscribers() {
        final dev.turboism.core.runtime.RuntimeScheduler scheduler = dev.turboism.testkit.RuntimeTestKit.scheduler();
        try {
            final dev.turboism.core.event.RuntimeEventBroker broker =
                    new dev.turboism.core.event.RuntimeEventBroker(scheduler);
            final boolean[] hasLegacyHook = {false};
            final List<Runnable> posted = new ArrayList<>();
            final List<Published> published = new ArrayList<>();
            final NativeUndoIngressObserverTest.Manager manager = new NativeUndoIngressObserverTest.Manager();
            final VerifiedMemberResolver resolver = resolver(manager);
            final NativeEditIngressSession session = new NativeEditIngressSession(
                    (operation, origin, subject, label) ->
                            published.add(new Published(operation, origin, subject, label)),
                    label -> {},
                    posted::add,
                    new HistoryLifecycleEvents(),
                    detail -> {},
                    () -> hasLegacyHook[0]);
            session.attachEventBroker(broker);
            session.setCommitCaptureDemand(false);
            try {
                assertTrue(session.bind(1L, resolver));
                assertFalse(session.hasObservationDemand());

                manager.commit(new PartMembershipEntry("SkippedMesh", true));
                assertTrue(posted.isEmpty());

                hasLegacyHook[0] = true;
                session.refreshDemand();
                assertTrue(session.hasObservationDemand());
                assertFalse(session.hasBeforeDemand());

                // Immediate commit right after refreshDemand() must be published, not swallowed.
                manager.commit(new PartMembershipEntry("LiveMesh", true));
                assertEquals(1, posted.size());
                final List<Runnable> drainTasks = List.copyOf(posted);
                posted.clear();
                drainTasks.forEach(Runnable::run);
                assertEquals(1, published.size());

                hasLegacyHook[0] = false;
                session.refreshDemand();
                assertFalse(session.hasObservationDemand());
                assertFalse(session.isCanvasMoveGestureAttached());
            } finally {
                session.close();
            }
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void multiDocumentSwitchRebindsPrimaryManagerViaDocumentAndFileLifecycleEvents() throws Exception {
        final dev.turboism.core.runtime.RuntimeScheduler scheduler = dev.turboism.testkit.RuntimeTestKit.scheduler();
        try {
            final dev.turboism.core.event.RuntimeEventBroker broker =
                    new dev.turboism.core.event.RuntimeEventBroker(scheduler);
            final java.util.concurrent.BlockingQueue<Runnable> posted =
                    new java.util.concurrent.LinkedBlockingQueue<>();
            final List<Published> published = new ArrayList<>();
            final NativeUndoIngressObserverTest.Manager managerA = new NativeUndoIngressObserverTest.Manager();
            final NativeUndoIngressObserverTest.Manager managerB = new NativeUndoIngressObserverTest.Manager();
            final VerifiedMemberResolver resolver = resolver(managerA);
            final NativeEditIngressSession session = new NativeEditIngressSession(
                    (operation, origin, subject, label) ->
                            published.add(new Published(operation, origin, subject, label)),
                    label -> {},
                    posted::add);
            session.attachEventBroker(broker);
            final dev.turboism.core.event.RuntimeEventBroker.Owner owner = broker.admit("doc-switch-observer");
            broker.subscribe(owner.key(), dev.turboism.sdk.cubism.event.HistoryLifecycleEvent.After.class, event -> {});
            owner.activate();
            try {
                assertTrue(session.bind(1L, resolver));
                assertTrue(NativeUndoManagerBridge.isPrimaryManager(managerA));

                // Switch active document from A to B and publish ProjectDocumentLifecycleEvent.After(SWITCH_ACTIVE)
                new App(managerB);
                broker.publishRuntime(new dev.turboism.sdk.cubism.event.ProjectDocumentLifecycleEvent.After(
                        dev.turboism.sdk.cubism.event.ProjectDocumentLifecycleEvent.Operation.SWITCH_ACTIVE,
                        true,
                        Optional.of("doc-b"),
                        Optional.of(dev.turboism.sdk.cubism.DocumentKind.MODEL)));
                final Runnable switchRebind = posted.poll(5, java.util.concurrent.TimeUnit.SECONDS);
                assertTrue(switchRebind != null, "SWITCH_ACTIVE must schedule a coalesced rebind");
                switchRebind.run();

                assertTrue(NativeUndoManagerBridge.isPrimaryManager(managerB));
                assertEquals(0, managerA.listenerCount());
                assertEquals(1, managerB.listenerCount());

                // Switch back to A via ProjectFileLifecycleEvent.After(CLOSE) of B
                new App(managerA);
                final var closeRequest = new dev.turboism.sdk.cubism.ProjectFileOperation(
                        dev.turboism.sdk.cubism.ProjectContentKind.MODEL,
                        dev.turboism.sdk.cubism.ProjectFileOperationType.CLOSE,
                        Optional.empty(),
                        "DocB",
                        Optional.empty());
                broker.publishRuntimeSync(new dev.turboism.sdk.cubism.event.ProjectFileLifecycleEvent.After(
                        new dev.turboism.sdk.cubism.ProjectFileOperationResult(
                                closeRequest, Optional.empty(), true, Optional.empty())));
                final Runnable closeRebind = posted.poll(5, java.util.concurrent.TimeUnit.SECONDS);
                assertTrue(closeRebind != null, "MODEL CLOSE must schedule a coalesced rebind");
                closeRebind.run();

                assertTrue(NativeUndoManagerBridge.isPrimaryManager(managerA));
                assertEquals(1, managerA.listenerCount());
                assertEquals(0, managerB.listenerCount());

                managerA.commit(new PartMembershipEntry("DocAMesh", true));
                final Runnable drainTask = posted.poll(5, java.util.concurrent.TimeUnit.SECONDS);
                assertTrue(drainTask != null, "commit on rebound manager A must schedule drain");
                drainTask.run();
                assertEquals(1, published.size());
                assertEquals(
                        CubismOperation.SET_HIERARCHY_PARENT, published.get(0).operation());
            } finally {
                session.close();
            }
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void nonModelDocumentAndFileLifecycleEventsRebindBeforeFirstEditAndIgnoreSaveOrFailure() throws Exception {
        final dev.turboism.core.runtime.RuntimeScheduler scheduler = dev.turboism.testkit.RuntimeTestKit.scheduler();
        try {
            final dev.turboism.core.event.RuntimeEventBroker broker =
                    new dev.turboism.core.event.RuntimeEventBroker(scheduler);
            final java.util.concurrent.BlockingQueue<Runnable> posted =
                    new java.util.concurrent.LinkedBlockingQueue<>();
            final List<Published> published = new ArrayList<>();
            final List<Optional<String>> beforeObserved = new ArrayList<>();
            final NativeUndoIngressObserverTest.Manager managerModel = new NativeUndoIngressObserverTest.Manager();
            final VerifiedMemberResolver resolver = resolver(managerModel);
            final NativeEditIngressSession session = new NativeEditIngressSession(
                    (operation, origin, subject, label) ->
                            published.add(new Published(operation, origin, subject, label)),
                    beforeObserved::add,
                    posted::add);
            session.attachEventBroker(broker);
            final dev.turboism.core.event.RuntimeEventBroker.Owner owner = broker.admit("non-model-doc-observer");
            broker.subscribe(
                    owner.key(), dev.turboism.sdk.cubism.event.HistoryLifecycleEvent.Before.class, event -> {});
            broker.subscribe(owner.key(), dev.turboism.sdk.cubism.event.HistoryLifecycleEvent.After.class, event -> {});
            final java.util.concurrent.atomic.AtomicReference<java.util.concurrent.CountDownLatch> ignoredEventLatch =
                    new java.util.concurrent.atomic.AtomicReference<>();
            broker.subscribe(
                    owner.key(), dev.turboism.sdk.cubism.event.ProjectDocumentLifecycleEvent.After.class, event -> {
                        final var latch = ignoredEventLatch.get();
                        if (latch != null) {
                            latch.countDown();
                        }
                    });
            broker.subscribe(
                    owner.key(), dev.turboism.sdk.cubism.event.ProjectFileLifecycleEvent.After.class, event -> {
                        final var latch = ignoredEventLatch.get();
                        if (latch != null) {
                            latch.countDown();
                        }
                    });
            owner.activate();
            try {
                assertTrue(session.bind(1L, resolver));
                assertTrue(NativeUndoManagerBridge.isPrimaryManager(managerModel));
                assertTrue(session.hasBeforeDemand());

                NativeUndoIngressObserverTest.Manager previous = managerModel;
                final var docCases = List.of(
                        java.util.Map.entry(
                                dev.turboism.sdk.cubism.DocumentKind.ANIMATION_SCENE,
                                dev.turboism.sdk.cubism.event.ProjectDocumentLifecycleEvent.Operation.SWITCH_ACTIVE),
                        java.util.Map.entry(
                                dev.turboism.sdk.cubism.DocumentKind.IMAGE,
                                dev.turboism.sdk.cubism.event.ProjectDocumentLifecycleEvent.Operation.OPEN),
                        java.util.Map.entry(
                                dev.turboism.sdk.cubism.DocumentKind.GAME_DATA,
                                dev.turboism.sdk.cubism.event.ProjectDocumentLifecycleEvent.Operation.CREATE),
                        java.util.Map.entry(
                                dev.turboism.sdk.cubism.DocumentKind.PHYSICS_SETTINGS,
                                dev.turboism.sdk.cubism.event.ProjectDocumentLifecycleEvent.Operation.SWITCH_ACTIVE),
                        java.util.Map.entry(
                                dev.turboism.sdk.cubism.DocumentKind.OTHER,
                                dev.turboism.sdk.cubism.event.ProjectDocumentLifecycleEvent.Operation.CLOSE));

                for (final var docCase : docCases) {
                    final NativeUndoIngressObserverTest.Manager next = new NativeUndoIngressObserverTest.Manager();
                    new App(next);
                    broker.publishRuntime(new dev.turboism.sdk.cubism.event.ProjectDocumentLifecycleEvent.After(
                            docCase.getValue(),
                            true,
                            Optional.of("doc-" + docCase.getKey().name()),
                            Optional.of(docCase.getKey())));
                    final Runnable rebind = posted.poll(5, java.util.concurrent.TimeUnit.SECONDS);
                    assertTrue(
                            rebind != null,
                            "document " + docCase.getKey() + " " + docCase.getValue() + " must schedule rebind");
                    rebind.run();

                    assertTrue(NativeUndoManagerBridge.isPrimaryManager(next));
                    assertEquals(0, previous.listenerCount());
                    assertEquals(1, next.listenerCount());
                    previous = next;
                }

                // Verify Before observation and first edit work immediately after non-model rebind
                NativeEditBeginBridge.ingress().accept("NonModelFirstEdit");
                previous.commit(new PartMembershipEntry("NonModelMesh", true));
                final Runnable drain = posted.poll(5, java.util.concurrent.TimeUnit.SECONDS);
                assertTrue(drain != null, "first edit on rebound non-model document must schedule drain");
                drain.run();
                assertEquals(List.of(Optional.of("NonModelFirstEdit")), beforeObserved);
                assertEquals(1, published.size());

                final var fileCases = List.of(
                        java.util.Map.entry(
                                dev.turboism.sdk.cubism.ProjectContentKind.ANIMATION,
                                dev.turboism.sdk.cubism.ProjectFileOperationType.OPEN),
                        java.util.Map.entry(
                                dev.turboism.sdk.cubism.ProjectContentKind.ANIMATION,
                                dev.turboism.sdk.cubism.ProjectFileOperationType.CREATE),
                        java.util.Map.entry(
                                dev.turboism.sdk.cubism.ProjectContentKind.ANIMATION,
                                dev.turboism.sdk.cubism.ProjectFileOperationType.CLOSE));

                for (final var fileCase : fileCases) {
                    final NativeUndoIngressObserverTest.Manager next = new NativeUndoIngressObserverTest.Manager();
                    new App(next);
                    final var request = new dev.turboism.sdk.cubism.ProjectFileOperation(
                            fileCase.getKey(),
                            fileCase.getValue(),
                            Optional.empty(),
                            "File-" + fileCase.getValue().name(),
                            Optional.empty());
                    broker.publishRuntimeSync(new dev.turboism.sdk.cubism.event.ProjectFileLifecycleEvent.After(
                            new dev.turboism.sdk.cubism.ProjectFileOperationResult(
                                    request, Optional.empty(), true, Optional.empty())));
                    final Runnable rebind = posted.poll(5, java.util.concurrent.TimeUnit.SECONDS);
                    assertTrue(
                            rebind != null,
                            "file " + fileCase.getKey() + " " + fileCase.getValue() + " must schedule rebind");
                    rebind.run();

                    assertTrue(NativeUndoManagerBridge.isPrimaryManager(next));
                    assertEquals(0, previous.listenerCount());
                    assertEquals(1, next.listenerCount());
                    previous = next;
                }

                // SAVE and failed events must not schedule rebinding
                final var latch = new java.util.concurrent.CountDownLatch(4);
                ignoredEventLatch.set(latch);
                broker.publishRuntime(new dev.turboism.sdk.cubism.event.ProjectDocumentLifecycleEvent.After(
                        dev.turboism.sdk.cubism.event.ProjectDocumentLifecycleEvent.Operation.SAVE,
                        true,
                        Optional.of("doc-save"),
                        Optional.of(dev.turboism.sdk.cubism.DocumentKind.ANIMATION_SCENE)));
                broker.publishRuntime(new dev.turboism.sdk.cubism.event.ProjectDocumentLifecycleEvent.After(
                        dev.turboism.sdk.cubism.event.ProjectDocumentLifecycleEvent.Operation.SWITCH_ACTIVE,
                        false,
                        Optional.of("doc-failed"),
                        Optional.of(dev.turboism.sdk.cubism.DocumentKind.IMAGE)));
                final var saveFileReq = new dev.turboism.sdk.cubism.ProjectFileOperation(
                        dev.turboism.sdk.cubism.ProjectContentKind.ANIMATION,
                        dev.turboism.sdk.cubism.ProjectFileOperationType.SAVE,
                        Optional.empty(),
                        "AnimSave",
                        Optional.empty());
                broker.publishRuntimeSync(new dev.turboism.sdk.cubism.event.ProjectFileLifecycleEvent.After(
                        new dev.turboism.sdk.cubism.ProjectFileOperationResult(
                                saveFileReq, Optional.empty(), true, Optional.empty())));
                final var failedFileReq = new dev.turboism.sdk.cubism.ProjectFileOperation(
                        dev.turboism.sdk.cubism.ProjectContentKind.ANIMATION,
                        dev.turboism.sdk.cubism.ProjectFileOperationType.OPEN,
                        Optional.empty(),
                        "AnimFailed",
                        Optional.empty());
                broker.publishRuntimeSync(new dev.turboism.sdk.cubism.event.ProjectFileLifecycleEvent.After(
                        new dev.turboism.sdk.cubism.ProjectFileOperationResult(
                                failedFileReq, Optional.empty(), false, Optional.of("failed"))));
                assertTrue(latch.await(5, java.util.concurrent.TimeUnit.SECONDS));
                assertTrue(posted.isEmpty(), "SAVE and failed lifecycle events must not schedule rebinding");
            } finally {
                session.close();
            }
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void handleNativeManagerEventSelfHealsAndRebindsWhenActiveDocumentSwitched() {
        final Fixture fixture = new Fixture();
        final List<Object> standaloneObserved = new ArrayList<>();
        fixture.session.setStandaloneManagerObserver((mgr, res, kind) -> standaloneObserved.add(mgr));
        try {
            final NativeUndoIngressObserverTest.Manager managerA = fixture.manager;
            final NativeUndoIngressObserverTest.Manager managerB = new NativeUndoIngressObserverTest.Manager();

            assertTrue(fixture.session.bind(1L, fixture.resolver));
            assertTrue(NativeUndoManagerBridge.isPrimaryManager(managerA));

            // User clicks tab B without a prior lifecycle event and performs a native edit on B.
            new App(managerB);
            final PartMembershipEntry entryOnB = new PartMembershipEntry("DocBMesh", true);
            managerB.commit(entryOnB);
            NativeUndoManagerBridge.observeIngress().accept(managerB, entryOnB);

            assertEquals(1, fixture.posted.size());
            fixture.runPosted();

            assertTrue(
                    NativeUndoManagerBridge.isPrimaryManager(managerB),
                    "handleNativeManagerEvent must rebind PRIMARY_MANAGER to the newly active document");
            assertEquals(0, managerA.listenerCount());
            assertEquals(1, managerB.listenerCount());
            assertTrue(
                    standaloneObserved.isEmpty(),
                    "active primary document manager must not be misclassified as standalone");
            assertEquals(1, fixture.published.size());
            assertEquals(
                    CubismOperation.SET_HIERARCHY_PARENT,
                    fixture.published.get(0).operation(),
                    "rebound primary edit must classify semantically instead of UPDATE_EDITOR_UI_STATE");
            assertTrue(EditorHistoryMetadataRegistry.observed(entryOnB).isPresent());
        } finally {
            fixture.session.close();
        }
    }

    @Test
    void failedAttachInAttemptBindKeepsNativeUndoManagerBridgeBoundForStandaloneManagers() {
        final Fixture fixture = new Fixture();
        final List<Object> standaloneObserved = new ArrayList<>();
        fixture.session.setStandaloneManagerObserver((mgr, res, kind) -> standaloneObserved.add(mgr));
        try {
            final VerifiedMemberResolver failingAttachResolver = resolverWithFailingAttach(fixture.manager);
            assertFalse(fixture.session.bind(1L, failingAttachResolver));
            assertFalse(fixture.session.isAttached());
            assertEquals(1, fixture.session.attachFailureCount());

            final Object standalone = new Object();
            NativeUndoManagerBridge.observeIngress().accept(standalone, NativeUndoManagerBridge.OP_UNDO);

            assertEquals(
                    0L,
                    NativeUndoManagerBridge.unboundCount(),
                    "failed candidate.attach() must not unbind NativeUndoManagerBridge");
            assertEquals(1, fixture.posted.size(), "standalone CUndoManager must still schedule drain");
            fixture.runPosted();

            assertEquals(List.of(standalone), standaloneObserved);
            assertEquals(1, fixture.published.size());
            assertEquals(CubismOperation.UNDO, fixture.published.get(0).operation());
        } finally {
            fixture.session.close();
        }
    }

    @Test
    void standaloneNativeManagerAddEditDecodesSemanticallyAndFallsBackWhenUnmatched() {
        final Fixture fixture = new Fixture();
        assertTrue(fixture.session.bind(1L, fixture.resolver));

        final NativeUndoIngressObserverTest.Manager standalone = new NativeUndoIngressObserverTest.Manager();
        final PartMembershipEntry decodedEntry = new PartMembershipEntry("BodyMesh", true);
        final NativeUndoIngressObserverTest.Entry unmatchedEntry = new NativeUndoIngressObserverTest.Entry("Custom UI");

        NativeUndoManagerBridge.observeIngress().accept(standalone, decodedEntry);
        NativeUndoManagerBridge.observeIngress().accept(standalone, unmatchedEntry);
        assertEquals(1, fixture.posted.size(), "standalone events coalesce into one host-thread drain");

        fixture.runPosted();

        assertEquals(2, fixture.published.size());
        final Published first = fixture.published.get(0);
        assertEquals(CubismOperation.SET_HIERARCHY_PARENT, first.operation());
        assertEquals(CubismOperationOrigin.HOST_UI, first.origin());
        assertEquals(Optional.of("mesh-1"), first.subjectId());
        assertEquals(Optional.of("Add Part"), first.label());
        assertTrue(
                EditorHistoryMetadataRegistry.observed(decodedEntry).isPresent(),
                "decoded standalone native edit must register observed detail");

        final Published second = fixture.published.get(1);
        assertEquals(CubismOperation.UPDATE_EDITOR_UI_STATE, second.operation());
        assertEquals(CubismOperationOrigin.HOST_UI, second.origin());
        assertTrue(second.subjectId().isEmpty());
        assertEquals(Optional.of("Custom UI"), second.label());

        fixture.session.close();
    }

    @Test
    void standaloneNativeManagerRejectsPendingGroupAndRecordsObservedNativeGroupCountForCompleteGroup() {
        final Fixture fixture = new Fixture();
        final VerifiedMemberResolver groupResolver = groupedResolver(fixture.manager);
        assertTrue(fixture.session.bind(1L, groupResolver));

        try {
            final NativeUndoIngressObserverTest.Manager standalone = new NativeUndoIngressObserverTest.Manager();

            // 1. Standalone GroupUndo with a pending post-state child (brush edit followed by an opaque child ->
            //    earlier child is withheld with history.detail.post-state-unavailable).
            final StandaloneBrushDouble liveBrush = new StandaloneBrushDouble("brush-s1", "Final", "SPLINE", 1.5f);
            final StandaloneSimpleEntry earlier = new StandaloneSimpleEntry(
                    "Rename 1", new StandaloneBrushUndoPayload(liveBrush, "Before1", "SPLINE", 1.5f));
            final NativeUndoIngressObserverTest.Entry opaqueChild =
                    new NativeUndoIngressObserverTest.Entry("Opaque Host Child");
            final NativeEditIngressTest.GroupBasicDataEntry pendingGroup =
                    new NativeEditIngressTest.GroupBasicDataEntry(
                            "Pending Standalone Group", List.of(earlier, opaqueChild));

            // 2. Complete standalone GroupUndo containing 1 semantic child + 1 NO_CHANGE child
            //    (observedChildCount=1, observedNativeGroupCount=2).
            final PartMembershipEntry semanticChild = new PartMembershipEntry("BodyMesh", true);
            final StandaloneBrushDouble unchangedBrush = new StandaloneBrushDouble("brush-s2", "Same", "SPLINE", 1.5f);
            final StandaloneSimpleEntry noChangeChild = new StandaloneSimpleEntry(
                    "NoOp Brush", new StandaloneBrushUndoPayload(unchangedBrush, "Same", "SPLINE", 1.5f));
            final NativeEditIngressTest.GroupBasicDataEntry completeGroup =
                    new NativeEditIngressTest.GroupBasicDataEntry(
                            "Complete Standalone Group", List.of(semanticChild, noChangeChild));

            NativeUndoManagerBridge.observeIngress().accept(standalone, pendingGroup);
            NativeUndoManagerBridge.observeIngress().accept(standalone, completeGroup);
            fixture.runPosted();

            assertTrue(
                    EditorHistoryMetadataRegistry.observed(pendingGroup).isEmpty(),
                    "standalone GroupUndo with pending post-state child must not be persisted");
            assertTrue(
                    EditorHistoryMetadataRegistry.observed(completeGroup).isPresent(),
                    "complete standalone GroupUndo must be persisted");
            assertEquals(
                    java.util.OptionalInt.of(2),
                    EditorHistoryMetadataRegistry.metadata(completeGroup).observedNativeGroupCount(),
                    "standalone GroupUndo must persist unfiltered observedNativeGroupCount");
        } finally {
            fixture.session.close();
        }
    }

    /** One session wired to a host double, with the posted work kept for the test to run. */
    private final class Fixture {
        private final List<Runnable> posted = new ArrayList<>();
        private final List<Published> published = new ArrayList<>();
        private final List<Optional<String>> starts = new ArrayList<>();
        private final NativeEditIngressSession session;
        private NativeUndoIngressObserverTest.Manager manager = new NativeUndoIngressObserverTest.Manager();
        private VerifiedMemberResolver resolver = resolver(manager);
        private boolean failPublications;

        Fixture() {
            this.session = new NativeEditIngressSession(
                    (operation, origin, subject, label) -> {
                        if (failPublications) throw new IllegalStateException("publication failure");
                        published.add(new Published(operation, origin, subject, label));
                    },
                    starts::add,
                    posted::add);
        }

        /** Simulates the Editor finishing its own startup and publishing its app controller. */
        void makeEditorReady() {
            new App(manager);
        }

        boolean retryThreadRunning() {
            for (final Thread thread : Thread.getAllStackTraces().keySet()) {
                if (thread.getName().equals("turboism-native-edit-ingress-bind") && thread.isAlive()) {
                    return true;
                }
            }
            return false;
        }

        void runPosted() {
            final List<Runnable> pending = List.copyOf(posted);
            posted.clear();
            for (final Runnable runnable : pending) runnable.run();
        }

        void replaceManager() {
            manager = new NativeUndoIngressObserverTest.Manager();
            resolver = resolver(manager);
        }

        VerifiedMemberResolver resolverWithoutManager() {
            return TestVerifiedResolvers.create(
                    "5.3.02",
                    "adapter.editor-model.readwrite",
                    Set.of("cubism.editor-history.read"),
                    List.of(method(
                            "cubism.editor-history.manager.entries",
                            NativeUndoIngressObserverTest.Manager.class,
                            "entries",
                            "()Ljava/util/List;")),
                    NativeEditIngressSessionTest.class.getClassLoader());
        }
    }

    public static VerifiedMemberResolver resolverForTest(final NativeUndoIngressObserverTest.Manager m) {
        return resolver(m);
    }

    private static VerifiedMemberResolver resolverWithFailingAttach(
            final NativeUndoIngressObserverTest.Manager manager) {
        new App(manager);
        return TestVerifiedResolvers.create(
                "5.3.02",
                "adapter.editor-model.readwrite",
                Set.of("cubism.editor-history.read"),
                List.of(
                        method(
                                "cubism.editor-model.app-controller.current-document",
                                App.class,
                                "currentDocument",
                                "()L" + internal(Document.class) + ";"),
                        method(
                                "cubism.editor-history.document.undo-manager",
                                Document.class,
                                "undoManager",
                                "()L" + internal(NativeUndoIngressObserverTest.Manager.class) + ";"),
                        StaticSelector.classSelector(
                                "cubism.editor-model.modeling-document.class", internal(Document.class)),
                        StaticSelector.classSelector(
                                "cubism.editor-history.manager.class",
                                internal(NativeUndoIngressObserverTest.Manager.class)),
                        StaticSelector.staticMethod(
                                "cubism.editor-model.app-controller.instance",
                                internal(App.class),
                                "instance",
                                "()L" + internal(App.class) + ";",
                                StaticSelector.ACCESS_PUBLIC),
                        method(
                                "cubism.editor-history.manager.entries",
                                NativeUndoIngressObserverTest.Manager.class,
                                "entries",
                                "()Ljava/util/List;"),
                        method(
                                "cubism.editor-history.manager.position",
                                NativeUndoIngressObserverTest.Manager.class,
                                "position",
                                "()I")),
                NativeEditIngressSessionTest.class.getClassLoader());
    }

    private static VerifiedMemberResolver resolver(final NativeUndoIngressObserverTest.Manager manager) {
        final ArrayList<StaticSelector> all = new ArrayList<>();
        all.add(method(
                "cubism.editor-model.app-controller.current-document",
                App.class,
                "currentDocument",
                "()L" + internal(Document.class) + ";"));
        all.add(method(
                "cubism.editor-history.document.undo-manager",
                Document.class,
                "undoManager",
                "()L" + internal(NativeUndoIngressObserverTest.Manager.class) + ";"));
        all.add(StaticSelector.classSelector("cubism.editor-model.modeling-document.class", internal(Document.class)));
        all.add(StaticSelector.classSelector(
                "cubism.editor-history.manager.class", internal(NativeUndoIngressObserverTest.Manager.class)));
        all.add(StaticSelector.staticMethod(
                "cubism.editor-model.app-controller.instance",
                internal(App.class),
                "instance",
                "()L" + internal(App.class) + ";",
                StaticSelector.ACCESS_PUBLIC));
        all.add(method(
                "cubism.editor-history.manager.entries",
                NativeUndoIngressObserverTest.Manager.class,
                "entries",
                "()Ljava/util/List;"));
        all.add(method(
                "cubism.editor-history.manager.position",
                NativeUndoIngressObserverTest.Manager.class,
                "position",
                "()I"));
        all.add(method(
                "cubism.editor-history.entry.presentation-name",
                NativeUndoIngressObserverTest.Entry.class,
                "presentationName",
                "()Ljava/lang/String;"));
        all.add(StaticSelector.classSelector(
                NativeUndoIngressObserver.LISTENER_CLASS_ALIAS,
                internal(NativeUndoIngressObserverTest.Listener.class)));
        all.add(method(
                NativeUndoIngressObserver.LISTENER_ADD_ALIAS,
                NativeUndoIngressObserverTest.Manager.class,
                "addUndoStateChangeListener",
                "(L" + internal(NativeUndoIngressObserverTest.Listener.class) + ";)V"));
        all.add(method(
                NativeUndoIngressObserver.LISTENER_REMOVE_ALIAS,
                NativeUndoIngressObserverTest.Manager.class,
                "removeUndoStateChangeListener",
                "(L" + internal(NativeUndoIngressObserverTest.Listener.class) + ";)V"));
        all.add(StaticSelector.classSelector(
                "cubism.editor-history.semantic.part-membership.class", internal(PartMembershipEntry.class)));
        all.add(method(
                "cubism.editor-history.semantic.part-membership.part",
                PartMembershipEntry.class,
                "getPart",
                "()L" + internal(PartSourceDouble.class) + ";"));
        all.add(method(
                "cubism.editor-history.semantic.part-membership.child",
                PartMembershipEntry.class,
                "getChild",
                "()L" + internal(ArtMeshDouble.class) + ";"));
        all.add(method(
                "cubism.editor-history.semantic.part-membership.index",
                PartMembershipEntry.class,
                "getInsertIndex",
                "()I"));
        all.add(method(
                "cubism.editor-history.semantic.part-membership.is-add", PartMembershipEntry.class, "isAdd", "()Z"));
        all.add(StaticSelector.classSelector(
                "cubism.editor-model.part-source.class", internal(PartSourceDouble.class)));
        all.add(method(
                "cubism.editor-model.part-source.id",
                PartSourceDouble.class,
                "id",
                "()L" + internal(PartId.class) + ";"));
        all.add(method("cubism.editor-model.part-id.value", PartId.class, "value", "()Ljava/lang/String;"));
        all.add(StaticSelector.classSelector(
                "cubism.editor-model.art-mesh-source.class", internal(ArtMeshDouble.class)));
        all.add(StaticSelector.classSelector("cubism.editor-model.art-path-source.class", internal(PartId.class)));
        all.add(StaticSelector.classSelector("cubism.editor-model.warp-source.class", internal(WarpDouble.class)));
        all.add(StaticSelector.classSelector(
                "cubism.editor-model.rotation-source.class", internal(RotationDouble.class)));
        all.add(StaticSelector.classSelector("cubism.editor-model.glue-source.class", internal(PartId.class)));
        all.add(method(
                "cubism.editor-model.parameter-controllable-source.id",
                ControllableSource.class,
                "id",
                "()L" + internal(SourceId.class) + ";"));
        all.add(method(
                "cubism.editor-model.parameter-controllable-source.local-name",
                SourceBase.class,
                "getLocalName",
                "()Ljava/lang/String;"));
        all.add(method("cubism.editor-model.id.value", SourceId.class, "value", "()Ljava/lang/String;"));
        // The host double is wired to the resolver through a static entry point, exactly like the
        // real app controller, so the test exercises the same binding path production uses.
        new App(manager);
        return TestVerifiedResolvers.create(
                "5.3.02",
                "adapter.editor-model.readwrite",
                Set.of("cubism.editor-history.read", "cubism.editor-history.semantic-read"),
                all,
                NativeEditIngressSessionTest.class.getClassLoader());
    }

    private record Published(
            CubismOperation operation,
            CubismOperationOrigin origin,
            Optional<String> subjectId,
            Optional<String> label) {}

    /** Static host entry point double. */
    public static final class App {
        private static App current;

        public App(final NativeUndoIngressObserverTest.Manager manager) {
            current = this;
            this.document = new Document(manager);
        }

        private final Document document;

        public static App instance() {
            return current;
        }

        public static void clearForTest() {
            current = null;
        }

        public Document currentDocument() {
            return document;
        }
    }

    /** Modeling document double exposing its native undo manager. */
    public static final class Document {
        private final NativeUndoIngressObserverTest.Manager manager;

        Document(final NativeUndoIngressObserverTest.Manager manager) {
            this.manager = manager;
        }

        public NativeUndoIngressObserverTest.Manager undoManager() {
            return manager;
        }
    }

    /** Test double for {@code Editor_Part$Undo_AddOrRemovePartChild}. */
    public static final class PartMembershipEntry extends NativeUndoIngressObserverTest.Entry {
        private final PartSourceDouble part;
        private final ArtMeshDouble child;
        private final boolean add;

        PartMembershipEntry(final String childName, final boolean add) {
            super("Add Part");
            this.part = new PartSourceDouble(add ? "PartB" : "PartA");
            this.child = new ArtMeshDouble(childName);
            this.add = add;
        }

        public PartSourceDouble getPart() {
            return part;
        }

        public ArtMeshDouble getChild() {
            return child;
        }

        public int getInsertIndex() {
            return 0;
        }

        public boolean isAdd() {
            return add;
        }
    }

    public static class SourceBase {
        private final String localName;

        SourceBase(final String localName) {
            this.localName = localName;
        }

        public String getLocalName() {
            return localName;
        }
    }

    public static class ControllableSource extends SourceBase {
        ControllableSource(final String localName) {
            super(localName);
        }

        public SourceId id() {
            return new SourceId("mesh-1");
        }
    }

    public static final class ArtMeshDouble extends ControllableSource {
        ArtMeshDouble(final String localName) {
            super(localName);
        }
    }

    public static final class WarpDouble extends ControllableSource {
        WarpDouble(final String localName) {
            super(localName);
        }
    }

    public static final class RotationDouble extends ControllableSource {
        RotationDouble(final String localName) {
            super(localName);
        }
    }

    public static final class PartSourceDouble extends SourceBase {
        PartSourceDouble(final String localName) {
            super(localName);
        }

        public PartId id() {
            return new PartId(getLocalName());
        }
    }

    public record SourceId(String value) {}

    public record PartId(String value) {}

    private static VerifiedMemberResolver groupedResolver(final NativeUndoIngressObserverTest.Manager manager) {
        final ArrayList<StaticSelector> all = new ArrayList<>();
        all.add(StaticSelector.classSelector("cubism.editor-model.app-controller.class", internal(App.class)));
        all.add(StaticSelector.staticMethod(
                "cubism.editor-model.app-controller.instance",
                internal(App.class),
                "instance",
                "()L" + internal(App.class) + ";",
                StaticSelector.ACCESS_PUBLIC | StaticSelector.ACCESS_STATIC));
        all.add(method(
                "cubism.editor-model.app-controller.current-document",
                App.class,
                "currentDocument",
                "()L" + internal(Document.class) + ";"));
        all.add(StaticSelector.classSelector("cubism.editor-model.modeling-document.class", internal(Document.class)));
        all.add(method(
                "cubism.editor-history.document.undo-manager",
                Document.class,
                "undoManager",
                "()L" + internal(NativeUndoIngressObserverTest.Manager.class) + ";"));
        all.add(StaticSelector.classSelector(
                "cubism.editor-history.manager.class", internal(NativeUndoIngressObserverTest.Manager.class)));
        all.add(method(
                "cubism.editor-history.manager.entries",
                NativeUndoIngressObserverTest.Manager.class,
                "entries",
                "()Ljava/util/List;"));
        all.add(method(
                "cubism.editor-history.manager.position",
                NativeUndoIngressObserverTest.Manager.class,
                "position",
                "()I"));
        all.add(method(
                "cubism.editor-history.entry.presentation-name",
                NativeUndoIngressObserverTest.Entry.class,
                "presentationName",
                "()Ljava/lang/String;"));
        all.add(StaticSelector.classSelector(
                NativeUndoIngressObserver.LISTENER_CLASS_ALIAS,
                internal(NativeUndoIngressObserverTest.Listener.class)));
        all.add(method(
                NativeUndoIngressObserver.LISTENER_ADD_ALIAS,
                NativeUndoIngressObserverTest.Manager.class,
                "addUndoStateChangeListener",
                "(L" + internal(NativeUndoIngressObserverTest.Listener.class) + ";)V"));
        all.add(method(
                NativeUndoIngressObserver.LISTENER_REMOVE_ALIAS,
                NativeUndoIngressObserverTest.Manager.class,
                "removeUndoStateChangeListener",
                "(L" + internal(NativeUndoIngressObserverTest.Listener.class) + ";)V"));
        all.add(StaticSelector.classSelector(
                "cubism.editor-history.semantic.group.class",
                internal(NativeEditIngressTest.GroupBasicDataEntry.class)));
        all.add(method(
                "cubism.editor-history.semantic.group.edits",
                NativeEditIngressTest.GroupBasicDataEntry.class,
                "getEdits",
                "()Ljava/util/List;"));
        all.add(method(
                "cubism.editor-history.semantic.group.count",
                NativeEditIngressTest.GroupBasicDataEntry.class,
                "getCount",
                "()I"));
        all.add(StaticSelector.classSelector(
                "cubism.editor-history.semantic.simple.class", internal(StandaloneSimpleEntry.class)));
        all.add(method(
                "cubism.editor-history.semantic.simple.target",
                StandaloneSimpleEntry.class,
                "getTarget",
                "()Ljava/lang/Object;"));
        all.add(method(
                "cubism.editor-history.semantic.simple.undo",
                StandaloneSimpleEntry.class,
                "getUndoData",
                "()Ljava/lang/Object;"));
        all.add(method(
                "cubism.editor-history.semantic.simple.redo",
                StandaloneSimpleEntry.class,
                "getRedoData",
                "()Ljava/lang/Object;"));
        all.add(StaticSelector.classSelector(
                "cubism.editor-history.semantic.art-path-brush-undo.class",
                internal(StandaloneBrushUndoPayload.class)));
        final int pf = java.lang.reflect.Modifier.PUBLIC | java.lang.reflect.Modifier.FINAL;
        all.add(StaticSelector.field(
                "cubism.editor-history.semantic.art-path-brush-undo.original",
                internal(StandaloneBrushUndoPayload.class),
                "original",
                "Ljava/lang/Object;",
                pf));
        all.add(StaticSelector.field(
                "cubism.editor-history.semantic.art-path-brush-undo.name",
                internal(StandaloneBrushUndoPayload.class),
                "name",
                "Ljava/lang/String;",
                pf));
        all.add(StaticSelector.field(
                "cubism.editor-history.semantic.art-path-brush-undo.drawing-curve-type",
                internal(StandaloneBrushUndoPayload.class),
                "drawingCurveType",
                "Ljava/lang/Object;",
                pf));
        all.add(StaticSelector.field(
                "cubism.editor-history.semantic.art-path-brush-undo.width-coefficient",
                internal(StandaloneBrushUndoPayload.class),
                "widthCoefficient",
                "F",
                pf));
        all.add(StaticSelector.classSelector(
                "cubism.editor-model.art-path-brush.class", internal(StandaloneBrushDouble.class)));
        all.add(method(
                "cubism.editor-model.art-path-brush.id",
                StandaloneBrushDouble.class,
                "getId",
                "()L" + internal(SourceId.class) + ";"));
        all.add(method(
                "cubism.editor-model.art-path-brush.guid",
                StandaloneBrushDouble.class,
                "getGuid",
                "()L" + internal(SourceId.class) + ";"));
        all.add(method(
                "cubism.editor-model.art-path-brush.name",
                StandaloneBrushDouble.class,
                "getName",
                "()Ljava/lang/String;"));
        all.add(method(
                "cubism.editor-model.art-path-brush.drawing-curve-type",
                StandaloneBrushDouble.class,
                "getDrawingCurveType",
                "()Ljava/lang/Object;"));
        all.add(method(
                "cubism.editor-model.art-path-brush.width-coefficient",
                StandaloneBrushDouble.class,
                "getWidthCoefficient",
                "()F"));
        all.add(StaticSelector.classSelector(
                "cubism.editor-history.semantic.part-membership.class", internal(PartMembershipEntry.class)));
        all.add(method(
                "cubism.editor-history.semantic.part-membership.part",
                PartMembershipEntry.class,
                "getPart",
                "()L" + internal(PartSourceDouble.class) + ";"));
        all.add(method(
                "cubism.editor-history.semantic.part-membership.child",
                PartMembershipEntry.class,
                "getChild",
                "()L" + internal(ArtMeshDouble.class) + ";"));
        all.add(method(
                "cubism.editor-history.semantic.part-membership.index",
                PartMembershipEntry.class,
                "getInsertIndex",
                "()I"));
        all.add(method(
                "cubism.editor-history.semantic.part-membership.is-add", PartMembershipEntry.class, "isAdd", "()Z"));
        all.add(StaticSelector.classSelector(
                "cubism.editor-model.part-source.class", internal(PartSourceDouble.class)));
        all.add(method(
                "cubism.editor-model.part-source.id",
                PartSourceDouble.class,
                "id",
                "()L" + internal(PartId.class) + ";"));
        all.add(method("cubism.editor-model.part-id.value", PartId.class, "value", "()Ljava/lang/String;"));
        all.add(StaticSelector.classSelector(
                "cubism.editor-model.art-mesh-source.class", internal(ArtMeshDouble.class)));
        all.add(StaticSelector.classSelector("cubism.editor-model.art-path-source.class", internal(PartId.class)));
        all.add(StaticSelector.classSelector("cubism.editor-model.warp-source.class", internal(WarpDouble.class)));
        all.add(StaticSelector.classSelector(
                "cubism.editor-model.rotation-source.class", internal(RotationDouble.class)));
        all.add(StaticSelector.classSelector("cubism.editor-model.glue-source.class", internal(PartId.class)));
        all.add(method(
                "cubism.editor-model.parameter-controllable-source.id",
                ControllableSource.class,
                "id",
                "()L" + internal(SourceId.class) + ";"));
        all.add(method(
                "cubism.editor-model.parameter-controllable-source.local-name",
                SourceBase.class,
                "getLocalName",
                "()Ljava/lang/String;"));
        all.add(method("cubism.editor-model.id.value", SourceId.class, "value", "()Ljava/lang/String;"));
        all.add(method("cubism.editor-model.guid.value", SourceId.class, "value", "()Ljava/lang/String;"));
        new App(manager);
        return TestVerifiedResolvers.create(
                "5.3.02",
                "adapter.editor-model.readwrite",
                Set.of("cubism.editor-history.read", "cubism.editor-history.semantic-read"),
                all,
                NativeEditIngressSessionTest.class.getClassLoader());
    }

    public static final class StandaloneBrushDouble {
        private final SourceId id;
        private final String name;
        private final Object drawingCurveType;
        private final float widthCoefficient;

        StandaloneBrushDouble(
                final String id, final String name, final Object drawingCurveType, final float widthCoefficient) {
            this.id = new SourceId(id);
            this.name = name;
            this.drawingCurveType = drawingCurveType;
            this.widthCoefficient = widthCoefficient;
        }

        public SourceId getId() {
            return id;
        }

        public SourceId getGuid() {
            return id;
        }

        public String getName() {
            return name;
        }

        public Object getDrawingCurveType() {
            return drawingCurveType;
        }

        public float getWidthCoefficient() {
            return widthCoefficient;
        }
    }

    public static final class StandaloneBrushUndoPayload {
        public final Object original;
        public final String name;
        public final Object drawingCurveType;
        public final float widthCoefficient;

        StandaloneBrushUndoPayload(
                final Object original, final String name, final Object drawingCurveType, final float widthCoefficient) {
            this.original = original;
            this.name = name;
            this.drawingCurveType = drawingCurveType;
            this.widthCoefficient = widthCoefficient;
        }
    }

    public static final class StandaloneSimpleEntry extends NativeUndoIngressObserverTest.Entry {
        private final Object target;
        private final Object undoData;

        StandaloneSimpleEntry(final String name, final Object undoData) {
            super(name);
            this.target = undoData;
            this.undoData = undoData;
        }

        public Object getTarget() {
            return target;
        }

        public Object getUndoData() {
            return undoData;
        }

        public Object getRedoData() {
            return null;
        }
    }
}
