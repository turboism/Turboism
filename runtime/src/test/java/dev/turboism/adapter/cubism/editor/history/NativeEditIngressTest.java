package dev.turboism.adapter.cubism.editor.history;

import static dev.turboism.adapter.cubism.editor.EditorTestFixtures.internal;
import static dev.turboism.adapter.cubism.editor.EditorTestFixtures.method;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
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
 * Verifies the native edit ingress publishes only facts an exact decode proves, publishes them
 * once, and never lets a failure escape into the caller that drained it.
 */
class NativeEditIngressTest {

    @Test
    void anExactPartMembershipCommitPublishesTheHierarchyOperationWithItsSubject() {
        final Recorder recorder = new Recorder();

        recorder.manager.commit(recorder.partEntry(true));
        assertEquals(1, recorder.ingress.drain());

        assertEquals(1, recorder.published.size());
        assertEquals(CubismOperation.SET_HIERARCHY_PARENT, recorder.operation());
        assertEquals(CubismOperationOrigin.HOST_UI, recorder.origin());
        assertEquals(Optional.of("mesh-1"), recorder.subject());
        assertEquals(Optional.of("Add Part"), recorder.label());
    }

    @Test
    void aDetachCommitPublishesTheDetachOperation() {
        final Recorder recorder = new Recorder();

        recorder.manager.commit(recorder.partEntry(false));
        assertEquals(1, recorder.ingress.drain());

        assertEquals(CubismOperation.DETACH_HIERARCHY_PARENT, recorder.operation());
    }

    @Test
    void anEntryTurboismItselfAuthoredIsNotPublishedTwice() {
        final Recorder recorder = new Recorder();

        final PartMembershipEntry own = recorder.partEntry(true);
        EditorHistoryMetadataRegistry.registerTransaction(own, "transaction-1");
        recorder.manager.commit(own);
        assertEquals(1, recorder.ingress.drain(), "the change is still observed");

        assertTrue(recorder.published.isEmpty(), "Turboism's own commit must not be republished");
        assertEquals(0, recorder.ingress.publishedCount());
        assertEquals(1, recorder.ingress.suppressedOwnCommitCount());
    }

    @Test
    void anEntryOnlyKnownFromASnapshotProjectionIsStillPublished() {
        final Recorder recorder = new Recorder();

        final PartMembershipEntry nativeEntry = recorder.partEntry(true);
        // A snapshot projection allocates an entry identity without claiming authorship.
        assertNotNull(EditorHistoryMetadataRegistry.metadata(nativeEntry).entryId());
        recorder.manager.commit(nativeEntry);
        assertEquals(1, recorder.ingress.drain());

        assertEquals(CubismOperation.SET_HIERARCHY_PARENT, recorder.operation());
        assertEquals(0, recorder.ingress.suppressedOwnCommitCount());
    }

    @Test
    void aDecodedCommitPersistsItsObservedDetailForLaterSnapshots() {
        final Recorder recorder = new Recorder();

        final PartMembershipEntry committed = recorder.partEntry(true);
        recorder.manager.commit(committed);
        assertEquals(1, recorder.ingress.drain());

        final var observed = EditorHistoryMetadataRegistry.observed(committed);
        assertTrue(
                observed.isPresent(),
                "the detail proven while the entry was the tip must survive for later projections");
        assertFalse(
                EditorHistoryMetadataRegistry.claimsProvenance(committed),
                "an observed detail must not turn a host edit into a Turboism-authored one");
    }

    @Test
    void anUndecodableCommitRecordsNoObservedDetail() {
        final Recorder recorder = new Recorder();

        final var committed = new NativeUndoIngressObserverTest.Entry("Rename part");
        recorder.manager.commit(committed);
        assertEquals(1, recorder.ingress.drain());

        assertTrue(EditorHistoryMetadataRegistry.observed(committed).isEmpty());
    }

    @Test
    void anUndecodableCommitFallsBackToTheGenericEditorCommand() {
        final Recorder recorder = new Recorder();

        recorder.manager.commit(new NativeUndoIngressObserverTest.Entry("Rename part"));
        assertEquals(1, recorder.ingress.drain());

        assertEquals(CubismOperation.EXECUTE_EDITOR_COMMAND, recorder.operation());
        assertEquals(CubismOperationOrigin.HOST_UI, recorder.origin());
        assertTrue(recorder.subject().isEmpty());
        assertEquals(
                Optional.of("Rename part"),
                recorder.label(),
                "a native name may be published as presentation, but never as an identity");
    }

    @Test
    void anUndoAndRedoNameNoSubjectAndNoLabelOfTheirOwn() {
        final Recorder recorder = new Recorder();

        recorder.manager.commit(new NativeUndoIngressObserverTest.Entry("Rename part"));
        recorder.ingress.drain();
        recorder.published.clear();

        recorder.manager.undo();
        recorder.ingress.drain();
        recorder.manager.redo();
        recorder.ingress.drain();

        // The observer only labels a commit, where the newly appended entry is exact. An undo or a
        // redo establishes which entry moved, not a name for the move itself, so the ingress
        // publishes neither a subject nor a label rather than deriving one from the moved entry.
        assertTrue(recorder.published.get(0).label().isEmpty());
        assertTrue(recorder.published.get(1).label().isEmpty());
        assertTrue(recorder.published.get(0).subjectId().isEmpty());
        assertTrue(recorder.published.get(1).subjectId().isEmpty());
    }

    @Test
    void undoingAndRedoingAHostEditPublishesTheirOwnOrigins() {
        final Recorder recorder = new Recorder();

        recorder.manager.commit(recorder.partEntry(true));
        recorder.ingress.drain();
        recorder.published.clear();

        recorder.manager.undo();
        assertEquals(1, recorder.ingress.drain());
        recorder.manager.redo();
        assertEquals(1, recorder.ingress.drain());

        assertEquals(CubismOperation.UNDO, recorder.published.get(0).operation());
        assertEquals(CubismOperationOrigin.UNDO, recorder.published.get(0).origin());
        assertEquals(CubismOperation.REDO, recorder.published.get(1).operation());
        assertEquals(CubismOperationOrigin.REDO, recorder.published.get(1).origin());
    }

    @Test
    void activeSameThreadCommandOperationsSuppressDuplicateSemanticPublicationWithoutReentrancyFailure() {
        final dev.turboism.core.event.RuntimeEventBroker broker =
                dev.turboism.core.event.RuntimeEventBroker.synchronousOnly();
        final dev.turboism.adapter.cubism.lifecycle.SemanticOperationLifecycleCoordinator semanticCoordinator =
                new dev.turboism.adapter.cubism.lifecycle.SemanticOperationLifecycleCoordinator();
        semanticCoordinator.attachEventBroker(broker);
        final HistoryLifecycleEvents historyEvents = new HistoryLifecycleEvents();
        historyEvents.attachEventBroker(broker);

        final List<String> semanticPhases = new ArrayList<>();
        final List<dev.turboism.sdk.cubism.event.HistoryLifecycleEvent> observedHistoryEvents = new ArrayList<>();
        final dev.turboism.core.event.RuntimeEventBroker.Owner owner = broker.admit("native-ingress.dedup");
        broker.subscribe(owner.key(), dev.turboism.sdk.cubism.event.CubismOperationLifecycleEvent.class, event -> {
            if (event instanceof dev.turboism.sdk.cubism.event.CubismOperationLifecycleEvent.Before) {
                semanticPhases.add("before:" + event.operation().operation());
            } else if (event instanceof dev.turboism.sdk.cubism.event.CubismOperationLifecycleEvent.On) {
                semanticPhases.add("on:" + event.operation().operation());
            } else if (event instanceof dev.turboism.sdk.cubism.event.CubismOperationLifecycleEvent.After aft) {
                semanticPhases.add("after:" + event.operation().operation() + ":" + aft.confirmed());
            }
        });
        broker.subscribe(
                owner.key(), dev.turboism.sdk.cubism.event.HistoryLifecycleEvent.class, observedHistoryEvents::add);
        owner.activate();

        final NativeUndoIngressObserverTest.Manager manager = new NativeUndoIngressObserverTest.Manager();
        final NativeEditIngress ingress = new NativeEditIngress(
                resolver(),
                manager,
                NativeEditIngress.Publisher.of(
                        semanticCoordinator::publishObserved,
                        dev.turboism.adapter.cubism.lifecycle.SemanticOperationLifecycleCoordinator
                                ::isActiveOnCurrentThread),
                () -> {},
                historyEvents);
        ingress.attach();

        // 1. Commit during active EXECUTE_EDITOR_COMMAND suppresses semantic publishObserved,
        //    preserves observed metadata and HistoryLifecycleEvent, and does not throw.
        final PartMembershipEntry commandCommit = new PartMembershipEntry("mesh-1", true);
        semanticCoordinator.runWithOutcome(
                CubismOperation.EXECUTE_EDITOR_COMMAND,
                CubismOperationOrigin.TURBOISM_API,
                Optional.of("paste"),
                () -> {
                    manager.commit(commandCommit);
                    assertEquals(1, ingress.drain());
                    return true;
                },
                Boolean::booleanValue);

        assertEquals(0, ingress.publishedCount());
        assertEquals(0, ingress.failureCount());
        assertEquals(1, ingress.suppressedOwnCommitCount());
        assertTrue(
                EditorHistoryMetadataRegistry.observed(commandCommit).isPresent(),
                "observed detail must still be persisted for history snapshots");
        assertEquals(
                List.of(
                        "before:EXECUTE_EDITOR_COMMAND",
                        "on:EXECUTE_EDITOR_COMMAND",
                        "after:EXECUTE_EDITOR_COMMAND:true"),
                semanticPhases);
        assertEquals(2, observedHistoryEvents.size());
        assertTrue(observedHistoryEvents.get(0) instanceof dev.turboism.sdk.cubism.event.HistoryLifecycleEvent.On on
                && on.kind() == dev.turboism.sdk.cubism.event.HistoryLifecycleEvent.Kind.RECORD);
        assertTrue(observedHistoryEvents.get(1) instanceof dev.turboism.sdk.cubism.event.HistoryLifecycleEvent.After aft
                && aft.kind() == dev.turboism.sdk.cubism.event.HistoryLifecycleEvent.Kind.RECORD);

        // 2. Synchronous UNDO during active UNDO suppresses semantic publishObserved (no IllegalStateException)
        //    while still publishing HistoryLifecycleEvent.
        semanticPhases.clear();
        observedHistoryEvents.clear();
        semanticCoordinator.runWithOutcome(
                CubismOperation.UNDO,
                CubismOperationOrigin.TURBOISM_API,
                Optional.of("undo"),
                () -> {
                    manager.undo();
                    assertEquals(1, ingress.drain());
                    return true;
                },
                Boolean::booleanValue);

        assertEquals(0, ingress.publishedCount());
        assertEquals(0, ingress.failureCount());
        assertEquals(2, ingress.suppressedOwnCommitCount());
        assertEquals(List.of("before:UNDO", "on:UNDO", "after:UNDO:true"), semanticPhases);
        assertEquals(2, observedHistoryEvents.size());
        assertTrue(observedHistoryEvents.get(0) instanceof dev.turboism.sdk.cubism.event.HistoryLifecycleEvent.On on
                && on.kind() == dev.turboism.sdk.cubism.event.HistoryLifecycleEvent.Kind.UNDO);
        assertTrue(observedHistoryEvents.get(1) instanceof dev.turboism.sdk.cubism.event.HistoryLifecycleEvent.After aft
                && aft.kind() == dev.turboism.sdk.cubism.event.HistoryLifecycleEvent.Kind.UNDO);

        // 3. Synchronous REDO during active REDO suppresses semantic publishObserved (no IllegalStateException)
        //    while still publishing HistoryLifecycleEvent.
        semanticPhases.clear();
        observedHistoryEvents.clear();
        semanticCoordinator.runWithOutcome(
                CubismOperation.REDO,
                CubismOperationOrigin.TURBOISM_API,
                Optional.of("redo"),
                () -> {
                    manager.redo();
                    assertEquals(1, ingress.drain());
                    return true;
                },
                Boolean::booleanValue);

        assertEquals(0, ingress.publishedCount());
        assertEquals(0, ingress.failureCount());
        assertEquals(3, ingress.suppressedOwnCommitCount());
        assertEquals(List.of("before:REDO", "on:REDO", "after:REDO:true"), semanticPhases);
        assertEquals(2, observedHistoryEvents.size());
        assertTrue(observedHistoryEvents.get(0) instanceof dev.turboism.sdk.cubism.event.HistoryLifecycleEvent.On on
                && on.kind() == dev.turboism.sdk.cubism.event.HistoryLifecycleEvent.Kind.REDO);
        assertTrue(observedHistoryEvents.get(1) instanceof dev.turboism.sdk.cubism.event.HistoryLifecycleEvent.After aft
                && aft.kind() == dev.turboism.sdk.cubism.event.HistoryLifecycleEvent.Kind.REDO);
    }

    @Test
    void observeRecordedEntryDoesNotEmitPostCommitHistoryLifecycleBefore() throws Exception {
        final dev.turboism.core.runtime.RuntimeScheduler scheduler = dev.turboism.testkit.RuntimeTestKit.scheduler();
        try {
            final dev.turboism.core.event.RuntimeEventBroker broker =
                    new dev.turboism.core.event.RuntimeEventBroker(scheduler);
            final List<dev.turboism.sdk.cubism.event.HistoryLifecycleEvent> historyEventsList =
                    new java.util.concurrent.CopyOnWriteArrayList<>();
            final java.util.concurrent.CountDownLatch delivered = new java.util.concurrent.CountDownLatch(2);
            final dev.turboism.core.event.RuntimeEventBroker.Owner owner = broker.admit("test.observer");
            broker.subscribe(owner.key(), dev.turboism.sdk.cubism.event.HistoryLifecycleEvent.class, event -> {
                historyEventsList.add(event);
                delivered.countDown();
            });
            owner.activate();

            final HistoryLifecycleEvents historyEvents = new HistoryLifecycleEvents();
            historyEvents.attachEventBroker(broker);
            final NativeUndoIngressObserverTest.Manager manager = new NativeUndoIngressObserverTest.Manager();
            final NativeEditIngress ingress =
                    new NativeEditIngress(resolver(), manager, (o, r, s, l) -> {}, () -> {}, historyEvents);
            ingress.attach();

            manager.commit(new PartMembershipEntry("BodyMesh", true));
            assertEquals(1, ingress.drain());
            assertTrue(delivered.await(5, java.util.concurrent.TimeUnit.SECONDS));

            assertFalse(
                    historyEventsList.stream()
                            .anyMatch(e -> e instanceof dev.turboism.sdk.cubism.event.HistoryLifecycleEvent.Before),
                    "observeRecordedEntry() must not emit post-commit HistoryLifecycleEvent.Before");
            assertTrue(historyEventsList.stream()
                    .anyMatch(e -> e instanceof dev.turboism.sdk.cubism.event.HistoryLifecycleEvent.On));
            assertTrue(historyEventsList.stream()
                    .anyMatch(e -> e instanceof dev.turboism.sdk.cubism.event.HistoryLifecycleEvent.After));
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void undoRedoRevertAndClearEmitPairedHistoryLifecycleOnAndAfterEvents() throws Exception {
        final dev.turboism.core.runtime.RuntimeScheduler scheduler = dev.turboism.testkit.RuntimeTestKit.scheduler();
        try {
            final dev.turboism.core.event.RuntimeEventBroker broker =
                    new dev.turboism.core.event.RuntimeEventBroker(scheduler);
            final List<dev.turboism.sdk.cubism.event.HistoryLifecycleEvent> historyEventsList =
                    new java.util.concurrent.CopyOnWriteArrayList<>();
            final java.util.concurrent.atomic.AtomicReference<java.util.concurrent.CountDownLatch> latch =
                    new java.util.concurrent.atomic.AtomicReference<>(new java.util.concurrent.CountDownLatch(4));
            final dev.turboism.core.event.RuntimeEventBroker.Owner owner = broker.admit("test.lifecycle.observer");
            broker.subscribe(owner.key(), dev.turboism.sdk.cubism.event.HistoryLifecycleEvent.class, event -> {
                historyEventsList.add(event);
                latch.get().countDown();
            });
            owner.activate();

            final HistoryLifecycleEvents historyEvents = new HistoryLifecycleEvents();
            historyEvents.attachEventBroker(broker);
            final NativeUndoIngressObserverTest.Manager manager = new NativeUndoIngressObserverTest.Manager();
            final List<Published> published = new ArrayList<>();
            final NativeEditIngress ingress = new NativeEditIngress(
                    resolver(),
                    manager,
                    (o, r, s, l) -> published.add(new Published(o, r, s, l)),
                    () -> {},
                    historyEvents);
            ingress.attach();

            manager.commit(new PartMembershipEntry("MeshA", true));
            assertEquals(1, ingress.drain());
            manager.commit(new PartMembershipEntry("MeshB", true));
            assertEquals(1, ingress.drain());
            assertTrue(latch.get().await(5, java.util.concurrent.TimeUnit.SECONDS));

            // 1. Native UNDO -> paired On(UNDO) + After(UNDO)
            historyEventsList.clear();
            published.clear();
            latch.set(new java.util.concurrent.CountDownLatch(2));
            manager.undo();
            assertEquals(1, ingress.drain());
            assertTrue(latch.get().await(5, java.util.concurrent.TimeUnit.SECONDS));
            assertEquals(2, historyEventsList.size());
            assertTrue(historyEventsList.get(0) instanceof dev.turboism.sdk.cubism.event.HistoryLifecycleEvent.On on
                    && on.kind() == dev.turboism.sdk.cubism.event.HistoryLifecycleEvent.Kind.UNDO);
            assertTrue(historyEventsList.get(1) instanceof dev.turboism.sdk.cubism.event.HistoryLifecycleEvent.After aft
                    && aft.kind() == dev.turboism.sdk.cubism.event.HistoryLifecycleEvent.Kind.UNDO);

            // 2. Native REDO -> paired On(REDO) + After(REDO)
            historyEventsList.clear();
            latch.set(new java.util.concurrent.CountDownLatch(2));
            manager.redo();
            assertEquals(1, ingress.drain());
            assertTrue(latch.get().await(5, java.util.concurrent.TimeUnit.SECONDS));
            assertEquals(2, historyEventsList.size());
            assertTrue(historyEventsList.get(0) instanceof dev.turboism.sdk.cubism.event.HistoryLifecycleEvent.On on
                    && on.kind() == dev.turboism.sdk.cubism.event.HistoryLifecycleEvent.Kind.REDO);
            assertTrue(historyEventsList.get(1) instanceof dev.turboism.sdk.cubism.event.HistoryLifecycleEvent.After aft
                    && aft.kind() == dev.turboism.sdk.cubism.event.HistoryLifecycleEvent.Kind.REDO);

            // 3. Multi-entry REVERT -> paired On(MOVE_TO) + After(MOVE_TO), NO RECORD and NO semantic commit
            historyEventsList.clear();
            published.clear();
            latch.set(new java.util.concurrent.CountDownLatch(2));
            manager.revert();
            assertEquals(1, ingress.drain());
            assertTrue(latch.get().await(5, java.util.concurrent.TimeUnit.SECONDS));
            assertEquals(2, historyEventsList.size());
            assertTrue(historyEventsList.get(0) instanceof dev.turboism.sdk.cubism.event.HistoryLifecycleEvent.On on
                    && on.kind() == dev.turboism.sdk.cubism.event.HistoryLifecycleEvent.Kind.MOVE_TO);
            assertTrue(historyEventsList.get(1) instanceof dev.turboism.sdk.cubism.event.HistoryLifecycleEvent.After aft
                    && aft.kind() == dev.turboism.sdk.cubism.event.HistoryLifecycleEvent.Kind.MOVE_TO);
            assertEquals(1, published.size());
            assertEquals(
                    CubismOperation.UPDATE_EDITOR_UI_STATE,
                    published.get(0).operation(),
                    "multi-entry revert must not be misclassified as a semantic commit");

            // 4. CLEAR -> paired On(MOVE_TO) + After(MOVE_TO)
            historyEventsList.clear();
            published.clear();
            latch.set(new java.util.concurrent.CountDownLatch(2));
            manager.clear();
            assertEquals(1, ingress.drain());
            assertTrue(latch.get().await(5, java.util.concurrent.TimeUnit.SECONDS));
            assertEquals(2, historyEventsList.size());
            assertTrue(historyEventsList.get(0) instanceof dev.turboism.sdk.cubism.event.HistoryLifecycleEvent.On on
                    && on.kind() == dev.turboism.sdk.cubism.event.HistoryLifecycleEvent.Kind.MOVE_TO);
            assertTrue(historyEventsList.get(1) instanceof dev.turboism.sdk.cubism.event.HistoryLifecycleEvent.After aft
                    && aft.kind() == dev.turboism.sdk.cubism.event.HistoryLifecycleEvent.Kind.MOVE_TO);
            assertEquals(1, published.size());
            assertEquals(
                    CubismOperation.UPDATE_EDITOR_UI_STATE, published.get(0).operation());
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void aPublisherFailureIsCountedInsteadOfEscapingTheDrain() {
        final NativeUndoIngressObserverTest.Manager manager = new NativeUndoIngressObserverTest.Manager();
        final NativeEditIngress ingress = new NativeEditIngress(resolver(), manager, (o, r, s, l) -> {
            throw new IllegalStateException("publisher failure");
        });
        ingress.attach();

        manager.commit(new PartMembershipEntry("BodyMesh", true));

        assertEquals(1, ingress.drain(), "the observer still reports the observed change");
        assertEquals(1, ingress.failureCount());
        assertEquals(0, ingress.publishedCount());
    }

    @Test
    void canvasMoveGestureStaysDetachedWhenGestureAliasesAreAbsent() {
        final NativeUndoIngressObserverTest.Manager manager = new NativeUndoIngressObserverTest.Manager();
        final NativeEditIngress ingress = new NativeEditIngress(resolver(), manager, (o, r, s, l) -> {});
        try {
            ingress.setDemandEnabled(false);
            ingress.attach();
            assertFalse(ingress.isCanvasMoveGestureAttached());

            ingress.setDemandEnabled(true);
            assertFalse(
                    ingress.isCanvasMoveGestureAttached(),
                    "resolver without gesture aliases must never attach global AWT mouse listener");
        } finally {
            ingress.close();
        }
    }

    private static VerifiedMemberResolver resolver() {
        return TestVerifiedResolvers.create(
                "5.3.02",
                "adapter.editor-model.readwrite",
                Set.of("cubism.editor-history.read", "cubism.editor-history.semantic-read"),
                selectors(),
                NativeEditIngressTest.class.getClassLoader());
    }

    private static List<StaticSelector> selectors() {
        final ArrayList<StaticSelector> all = new ArrayList<>();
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
        return List.copyOf(all);
    }

    /** One wired ingress plus the publications it produced. */
    private static final class Recorder {
        private final NativeUndoIngressObserverTest.Manager manager = new NativeUndoIngressObserverTest.Manager();
        private final List<Published> published = new ArrayList<>();
        private final NativeEditIngress ingress;

        Recorder() {
            this.ingress = new NativeEditIngress(
                    resolver(),
                    manager,
                    (operation, origin, subject, label) ->
                            published.add(new Published(operation, origin, subject, label)));
            this.ingress.attach();
        }

        PartMembershipEntry partEntry(final boolean add) {
            return new PartMembershipEntry("BodyMesh", add);
        }

        CubismOperation operation() {
            return published.get(0).operation();
        }

        CubismOperationOrigin origin() {
            return published.get(0).origin();
        }

        Optional<String> subject() {
            return published.get(0).subjectId();
        }

        Optional<String> label() {
            return published.get(0).label();
        }
    }

    private record Published(
            CubismOperation operation,
            CubismOperationOrigin origin,
            Optional<String> subjectId,
            Optional<String> label) {}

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

    /** Test double for {@code ACParameterControllableSource}. */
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

    @Test
    void onlyTheTipOfTheUndoListMayBeReadAsALivePostState() {
        // A decode runs outside the host's listener loop, so the operator may have committed
        // another edit since. A cursor behind the tail means later entries exist that could
        // already hold a different value for the same object.
        final Object first = new Object();
        final Object second = new Object();

        assertTrue(NativeEditIngress.isCurrentTip(List.of(first), 1, first), "the entry at position - 1 is the tip");
        assertFalse(
                NativeEditIngress.isCurrentTip(List.of(first, second), 1, first),
                "a cursor behind the tail means later entries exist");
        assertTrue(
                NativeEditIngress.isCurrentTip(List.of(first, second), 2, second),
                "the last entry with the cursor at the end is the tip");
        assertFalse(
                NativeEditIngress.isCurrentTip(List.of(first, second), 2, first),
                "only the entry the cursor points at may be read");
        assertFalse(NativeEditIngress.isCurrentTip(List.of(), 0, first), "an empty list has no tip");
        assertFalse(NativeEditIngress.isCurrentTip(null, 1, first), "an unreadable list has no tip");
    }

    @Test
    void aSimpleUndoBasicDataCommitCapturesLivePostStateAtTipAndRetainsItAfterSubsequentCommits() {
        final NativeUndoIngressObserverTest.Manager manager = new NativeUndoIngressObserverTest.Manager();
        final List<Published> published = new ArrayList<>();
        final NativeEditIngress ingress = new NativeEditIngress(
                brushUndoResolver(), manager, (o, r, s, l) -> published.add(new Published(o, r, s, l)));
        ingress.attach();

        final MutableBrushDouble liveBrush = new MutableBrushDouble("brush-1", "AfterRename", "SPLINE", 1.5f);
        final SimpleBasicDataEntry first = new SimpleBasicDataEntry(
                "Rename Brush", liveBrush, new BrushUndoPayload(liveBrush, "BeforeRename", "SPLINE", 1.5f));
        manager.commit(first);
        assertEquals(1, ingress.drain());

        // Later commit pushes 'first' below the tip and mutates liveBrush further.
        liveBrush.name = "LaterRename";
        final SimpleBasicDataEntry second = new SimpleBasicDataEntry(
                "Rename Brush Again", liveBrush, new BrushUndoPayload(liveBrush, "AfterRename", "SPLINE", 1.5f));
        manager.commit(second);
        assertEquals(1, ingress.drain());

        final var firstObserved = EditorHistoryMetadataRegistry.observed(first).orElseThrow();
        assertEquals(dev.turboism.sdk.cubism.history.HistoryAction.DetailLevel.FULL, firstObserved.detailLevel());
        assertEquals(Optional.of("name"), firstObserved.changes().get(0).property());
        assertEquals(Optional.of("BeforeRename"), firstObserved.changes().get(0).before());
        assertEquals(Optional.of("AfterRename"), firstObserved.changes().get(0).after());

        final var secondObserved =
                EditorHistoryMetadataRegistry.observed(second).orElseThrow();
        assertEquals(dev.turboism.sdk.cubism.history.HistoryAction.DetailLevel.FULL, secondObserved.detailLevel());
        assertEquals(Optional.of("AfterRename"), secondObserved.changes().get(0).before());
        assertEquals(Optional.of("LaterRename"), secondObserved.changes().get(0).after());
    }

    @Test
    void aNonTipBasicDataEntryWithPostStateUnavailableIsNotPersistedAsObserved() {
        final NativeUndoIngressObserverTest.Manager manager = new NativeUndoIngressObserverTest.Manager();
        final NativeEditIngress ingress = new NativeEditIngress(brushUndoResolver(), manager, (o, r, s, l) -> {});
        ingress.attach();

        final MutableBrushDouble liveBrush = new MutableBrushDouble("brush-1", "After2", "SPLINE", 1.5f);
        final SimpleBasicDataEntry first = new SimpleBasicDataEntry(
                "Rename 1", liveBrush, new BrushUndoPayload(liveBrush, "Before1", "SPLINE", 1.5f));
        final SimpleBasicDataEntry second = new SimpleBasicDataEntry(
                "Rename 2", liveBrush, new BrushUndoPayload(liveBrush, "After1", "SPLINE", 1.5f));
        // Both commits occur before drain(), so 'first' is no longer the tip when decoded.
        manager.commit(first);
        manager.commit(second);
        assertTrue(ingress.drain() >= 1);

        assertTrue(
                EditorHistoryMetadataRegistry.observed(first).isEmpty(),
                "degraded post-state-unavailable detail must not be persisted into observed metadata");
        assertTrue(
                EditorHistoryMetadataRegistry.observed(second).isPresent(),
                "tip entry must persist its full observed detail");
    }

    @Test
    void groupUndoWithPendingPostStateChildIsNotPersistedAsObservedForRegularAndHoistedPaths() {
        final NativeUndoIngressObserverTest.Manager manager = new NativeUndoIngressObserverTest.Manager();
        final List<dev.turboism.sdk.cubism.history.HistoryEntryDetail> observedDetails = new ArrayList<>();
        final NativeEditIngress ingress = new NativeEditIngress(
                groupedBrushUndoResolver(),
                manager,
                (o, r, s, l) -> {},
                () -> {},
                new HistoryLifecycleEvents(),
                observedDetails::add);
        ingress.attach();
        try {
            // 1. Regular (non-hoisted) GroupUndo: brush edit followed by an opaque host child ->
            //    earlier child is withheld with history.detail.post-state-unavailable, parent top-level =
            // group-partial.
            final MutableBrushDouble brush1 = new MutableBrushDouble("brush-1", "FinalName", "SPLINE", 1.5f);
            final SimpleBasicDataEntry regularChild1 = new SimpleBasicDataEntry(
                    "Rename 1", brush1, new BrushUndoPayload(brush1, "InitialName", "SPLINE", 1.5f));
            final NativeUndoIngressObserverTest.Entry opaqueChild =
                    new NativeUndoIngressObserverTest.Entry("Opaque Host Child");
            final GroupBasicDataEntry regularGroup =
                    new GroupBasicDataEntry("Regular Brush Group", List.of(regularChild1, opaqueChild));
            manager.commit(regularGroup);
            assertEquals(1, ingress.drain());

            assertEquals(1, observedDetails.size());
            assertEquals(
                    Optional.of("history.detail.group-partial"),
                    observedDetails.get(0).degradationCode());
            assertTrue(
                    EditorHistoryMetadataRegistry.observed(regularGroup).isEmpty(),
                    "regular GroupUndo containing post-state-unavailable child must not be persisted");
        } finally {
            ingress.close();
        }

        // 2. Hoisted uniform-subject GroupUndo: two FormAnimationUndo children targeting the same
        //    FormAnimationSet -> earlier child withheld with history.detail.post-state-unavailable,
        //    later child reads live post-state -> hoistUniformSubject emits group-values-vary.
        final FormAnimationIngressAndSnapshotRecoveryTest.Manager formManager =
                new FormAnimationIngressAndSnapshotRecoveryTest.Manager();
        final List<dev.turboism.sdk.cubism.history.HistoryEntryDetail> hoistedObserved = new ArrayList<>();
        final NativeEditIngress formIngress = new NativeEditIngress(
                FormAnimationIngressAndSnapshotRecoveryTest.formAnimationHistoryResolver(),
                formManager,
                (o, r, s, l) -> {},
                () -> {},
                new HistoryLifecycleEvents(),
                hoistedObserved::add);
        formIngress.attach();
        try {
            final var g1 = new FormAnimationIngressAndSnapshotRecoveryTest.GuidDouble("guid-1");
            final var liveSet = new FormAnimationIngressAndSnapshotRecoveryTest.FormAnimationSetDouble();
            liveSet.putGlobal(g1, List.of(new FormAnimationIngressAndSnapshotRecoveryTest.FramePosAndFormDouble(10)));
            final var child1 = new FormAnimationIngressAndSnapshotRecoveryTest.FormAnimationUndoEntry(
                    "Edit 1",
                    liveSet,
                    false,
                    10,
                    List.of(g1),
                    new java.util.HashMap<>(),
                    new java.util.HashMap<>(),
                    false);
            final var child2 = new FormAnimationIngressAndSnapshotRecoveryTest.FormAnimationUndoEntry(
                    "Edit 2",
                    liveSet,
                    false,
                    10,
                    List.of(g1),
                    new java.util.HashMap<>(),
                    new java.util.HashMap<>(),
                    false);
            final var hoistedGroup = new FormAnimationIngressAndSnapshotRecoveryTest.GroupUndoEntry(
                    "Hoisted Form Group", List.of(child1, child2));
            formManager.commit(hoistedGroup);
            assertEquals(1, formIngress.drain());

            assertEquals(1, hoistedObserved.size());
            assertEquals(
                    Optional.of("history.detail.group-values-vary"),
                    hoistedObserved.get(0).degradationCode());
            assertTrue(
                    EditorHistoryMetadataRegistry.observed(hoistedGroup).isEmpty(),
                    "hoisted GroupUndo containing post-state-unavailable child must not be persisted");
        } finally {
            formIngress.close();
        }
    }

    @Test
    void aTipKeyFormGridCommitDecodesLivePostStateAndNonTipSkipsObservedCache() {
        final NativeUndoIngressObserverTest.Manager manager = new NativeUndoIngressObserverTest.Manager();
        final List<Published> published = new ArrayList<>();
        final NativeEditIngress ingress = new NativeEditIngress(
                keyformGridUndoResolver(), manager, (o, r, s, l) -> published.add(new Published(o, r, s, l)));
        ingress.attach();

        // 1. Fresh tip commit (afterGrid == null): live read captures 3 keyforms and 1 binding -> BIND_PARAMETER
        final MutableControllableMesh mesh = new MutableControllableMesh(
                "ArtMesh1", "Face", List.of("k1", "k2", "k3"), new KeyformGridDouble(List.of("b1")));
        final KeyFormGridCommitEntry tipEntry = new KeyFormGridCommitEntry(
                "Bind parameter", mesh, List.of("k1"), List.of(), new KeyformGridDouble(List.of()), null);
        manager.commit(tipEntry);
        assertEquals(1, ingress.drain());

        assertEquals(1, published.size());
        assertEquals(CubismOperation.BIND_PARAMETER, published.get(0).operation());
        assertEquals(Optional.of("ArtMesh1"), published.get(0).subjectId());
        final var tipObserved = EditorHistoryMetadataRegistry.observed(tipEntry).orElseThrow();
        assertEquals(dev.turboism.sdk.cubism.history.HistoryAction.DetailLevel.FULL, tipObserved.detailLevel());
        assertTrue(tipObserved.degradationCode().isEmpty());
        assertEquals(Optional.of("3"), tipObserved.changes().get(0).after());
        assertEquals(Optional.of("1"), tipObserved.changes().get(1).after());

        // 2. Non-tip commit (two commits before drain): first degrades to PARTIAL + post-state-unavailable
        // and MUST NOT be persisted into EditorHistoryMetadataRegistry.
        published.clear();
        mesh.keyforms = List.of("k1", "k2", "k3", "k4");
        final KeyFormGridCommitEntry nonTipEntry = new KeyFormGridCommitEntry(
                "Add point 1", mesh, List.of("k1", "k2", "k3"), List.of(), new KeyformGridDouble(List.of("b1")), null);
        final KeyFormGridCommitEntry latestTipEntry = new KeyFormGridCommitEntry(
                "Add point 2", mesh, List.of("k1", "k2", "k3"), List.of(), new KeyformGridDouble(List.of("b1")), null);
        manager.commit(nonTipEntry);
        manager.commit(latestTipEntry);
        assertTrue(ingress.drain() >= 1);

        assertTrue(
                EditorHistoryMetadataRegistry.observed(nonTipEntry).isEmpty(),
                "degraded KeyFormGridUndo must not be permanently cached in observed metadata");
        final var latestObserved =
                EditorHistoryMetadataRegistry.observed(latestTipEntry).orElseThrow();
        assertEquals(dev.turboism.sdk.cubism.history.HistoryAction.DetailLevel.FULL, latestObserved.detailLevel());
        assertEquals(
                CubismOperation.CREATE_PARAMETER_BINDING_POINT,
                NativeHistoryOperations.resolve(latestObserved).operation());
    }

    @Test
    void deformerToolEntriesWithPostStateUnavailableAreNotCachedAndRecoverAfterUndo() {
        final VerifiedMemberResolver resolver = deformerToolUndoResolver();
        final NativeUndoIngressObserverTest.Manager manager = new NativeUndoIngressObserverTest.Manager();
        final NativeEditIngress ingress = new NativeEditIngress(resolver, manager, (o, r, s, l) -> {});
        ingress.attach();

        // AutoFaceDeformerSliderUndo: commit two entries before drain() so first is non-tip
        final MutableSliderControl slider = new MutableSliderControl(80);
        final MutableAutoFaceEntry firstAutoFace =
                new MutableAutoFaceEntry("Auto face 1", 10, new MutableAutoFaceObj(slider));
        final MutableAutoFaceEntry secondAutoFace =
                new MutableAutoFaceEntry("Auto face 2", 40, new MutableAutoFaceObj(slider));
        manager.commit(firstAutoFace);
        manager.commit(secondAutoFace);
        assertTrue(ingress.drain() >= 1);

        assertTrue(
                EditorHistoryMetadataRegistry.observed(firstAutoFace).isEmpty(),
                "non-tip AutoFaceDeformerSliderUndo with post-state-unavailable must not be cached");
        final var secondAutoFaceObserved =
                EditorHistoryMetadataRegistry.observed(secondAutoFace).orElseThrow();
        assertEquals(
                dev.turboism.sdk.cubism.history.HistoryAction.DetailLevel.FULL, secondAutoFaceObserved.detailLevel());
        assertEquals(Optional.of("80"), secondAutoFaceObserved.changes().get(0).after());

        // Simulate host undo() lazily populating afterValue, then re-decode
        firstAutoFace.afterValue = 40;
        try (var registry = new dev.turboism.adapter.cubism.editor.history.decoder.NativeHistoryDecoderRegistry()) {
            final var recovered = registry.decode(resolver, firstAutoFace, "Auto face 1", false)
                    .detail()
                    .orElseThrow();
            assertEquals(dev.turboism.sdk.cubism.history.HistoryAction.DetailLevel.FULL, recovered.detailLevel());
            assertTrue(recovered.degradationCode().isEmpty());
            assertEquals(Optional.of("10"), recovered.changes().get(0).before());
            assertEquals(Optional.of("40"), recovered.changes().get(0).after());
        }

        // DeformerOriginalShapeUndo: commit two entries before drain() so first is non-tip
        final OriginalShapeSnapshot beforeShape = new OriginalShapeSnapshot(true, false, new float[] {0f, 1f});
        final OriginalShapeSnapshot midShape = new OriginalShapeSnapshot(true, true, new float[] {0f, 1f, 2f, 3f});
        final OriginalShapeSnapshot liveShape =
                new OriginalShapeSnapshot(true, true, new float[] {0f, 1f, 2f, 3f, 4f, 5f});
        final MutableDeformerWithExt deformer = new MutableDeformerWithExt("warp-orig-1", "FaceWarp", liveShape);
        final MutableOriginalShapeEntry firstOrig =
                new MutableOriginalShapeEntry("Orig shape 1", deformer, beforeShape);
        final MutableOriginalShapeEntry secondOrig = new MutableOriginalShapeEntry("Orig shape 2", deformer, midShape);
        manager.commit(firstOrig);
        manager.commit(secondOrig);
        assertTrue(ingress.drain() >= 1);

        assertTrue(
                EditorHistoryMetadataRegistry.observed(firstOrig).isEmpty(),
                "non-tip DeformerOriginalShapeUndo with post-state-unavailable must not be cached");
        final var secondOrigObserved =
                EditorHistoryMetadataRegistry.observed(secondOrig).orElseThrow();
        assertEquals(dev.turboism.sdk.cubism.history.HistoryAction.DetailLevel.FULL, secondOrigObserved.detailLevel());
        assertTrue(secondOrigObserved.changes().get(0).after().orElseThrow().contains("ORIGINAL_SHAPE_POSITIONS"));

        // Simulate host undo() lazily populating backUp_forRedo, then re-decode
        firstOrig.backUp_forRedo = midShape;
        try (var registry = new dev.turboism.adapter.cubism.editor.history.decoder.NativeHistoryDecoderRegistry()) {
            final var recovered = registry.decode(resolver, firstOrig, "Orig shape 1", false)
                    .detail()
                    .orElseThrow();
            assertEquals(dev.turboism.sdk.cubism.history.HistoryAction.DetailLevel.FULL, recovered.detailLevel());
            assertTrue(recovered.degradationCode().isEmpty());
            assertTrue(recovered.changes().get(0).after().orElseThrow().contains("ORIGINAL_SHAPE_POSITIONS"));
        }

        // Clearing an original shape (present -> null) at tip persists FULL REMOVE and allows settled snapshot reuse
        final MutableDeformerWithExt clearedDeformer = new MutableDeformerWithExt("warp-orig-clear", "ClearedWarp", null);
        final MutableOriginalShapeEntry clearOrig =
                new MutableOriginalShapeEntry("Clear original shape", clearedDeformer, beforeShape);
        manager.commit(clearOrig);
        assertTrue(ingress.drain() >= 1);

        final var clearObserved =
                EditorHistoryMetadataRegistry.observed(clearOrig).orElseThrow();
        assertEquals(dev.turboism.sdk.cubism.history.HistoryAction.DetailLevel.FULL, clearObserved.detailLevel());
        assertTrue(clearObserved.degradationCode().isEmpty());
        assertEquals(
                dev.turboism.sdk.cubism.history.HistoryChange.Operation.REMOVE,
                clearObserved.changes().get(0).operation());
        assertFalse(EditorHistorySnapshotSupport.containsPendingPostState(clearObserved));
        final var settledClearSnapshot = new dev.turboism.sdk.cubism.history.HistorySnapshot(
                dev.turboism.sdk.cubism.history.HistorySnapshot.Availability.AVAILABLE,
                1L,
                1L,
                1,
                List.of(new dev.turboism.sdk.cubism.history.HistoryEntry(
                        0,
                        "Clear original shape",
                        true,
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        clearObserved)),
                true,
                false);
        assertTrue(EditorHistorySnapshotSupport.canReuseSettledEntry(
                settledClearSnapshot, List.of(new java.lang.ref.WeakReference<>(clearOrig)), 1, 0, clearOrig));

        // After host undo(), canRedo == true with backUp_forRedo == null still decodes FULL REMOVE off-tip
        clearOrig.canRedo = true;
        try (var registry = new dev.turboism.adapter.cubism.editor.history.decoder.NativeHistoryDecoderRegistry()) {
            final var undoneClear = registry.decode(resolver, clearOrig, "Clear original shape", false)
                    .detail()
                    .orElseThrow();
            assertEquals(dev.turboism.sdk.cubism.history.HistoryAction.DetailLevel.FULL, undoneClear.detailLevel());
            assertTrue(undoneClear.degradationCode().isEmpty());
            assertEquals(
                    dev.turboism.sdk.cubism.history.HistoryChange.Operation.REMOVE,
                    undoneClear.changes().get(0).operation());
            assertFalse(EditorHistorySnapshotSupport.containsPendingPostState(undoneClear));
        }

        // No-original-shape keyform-grid GroupUndo (null -> null child) stays FULL, persists, and is reusable
        final MutableDeformerWithExt noShapeDeformer =
                new MutableDeformerWithExt("warp-orig-none", "NoShapeWarp", null);
        final MutableOriginalShapeEntry noChangeOrig =
                new MutableOriginalShapeEntry("Original shape no change", noShapeDeformer, null);
        final MutableAutoFaceEntry companionEdit =
                new MutableAutoFaceEntry("Auto face companion", 10, new MutableAutoFaceObj(slider));
        final GroupBasicDataEntry noShapeGroup =
                new GroupBasicDataEntry("Keyform grid edit", List.of(companionEdit, noChangeOrig));
        manager.commit(noShapeGroup);
        assertTrue(ingress.drain() >= 1);

        final var groupObserved =
                EditorHistoryMetadataRegistry.observed(noShapeGroup).orElseThrow();
        assertEquals(dev.turboism.sdk.cubism.history.HistoryAction.DetailLevel.FULL, groupObserved.detailLevel());
        assertTrue(groupObserved.degradationCode().isEmpty());
        assertFalse(EditorHistorySnapshotSupport.containsPendingPostState(groupObserved));
        final var settledGroupSnapshot = new dev.turboism.sdk.cubism.history.HistorySnapshot(
                dev.turboism.sdk.cubism.history.HistorySnapshot.Availability.AVAILABLE,
                1L,
                2L,
                1,
                List.of(new dev.turboism.sdk.cubism.history.HistoryEntry(
                        0,
                        "Keyform grid edit",
                        true,
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        groupObserved)),
                true,
                false);
        assertTrue(EditorHistorySnapshotSupport.canReuseSettledEntry(
                settledGroupSnapshot, List.of(new java.lang.ref.WeakReference<>(noShapeGroup)), 1, 0, noShapeGroup));
    }

    @Test
    void commitCaptureWithoutEventPublicationPersistsPostStateWithoutPublishingEvents() throws Exception {
        final dev.turboism.core.runtime.RuntimeScheduler scheduler = dev.turboism.testkit.RuntimeTestKit.scheduler();
        try {
            final dev.turboism.core.event.RuntimeEventBroker broker =
                    new dev.turboism.core.event.RuntimeEventBroker(scheduler);
            final List<dev.turboism.sdk.cubism.event.HistoryLifecycleEvent> historyEventsList =
                    new java.util.concurrent.CopyOnWriteArrayList<>();
            final dev.turboism.core.event.RuntimeEventBroker.Owner owner = broker.admit("capture-only-check");
            broker.subscribe(
                    owner.key(), dev.turboism.sdk.cubism.event.HistoryLifecycleEvent.class, historyEventsList::add);
            owner.activate();

            final HistoryLifecycleEvents historyEvents = new HistoryLifecycleEvents();
            historyEvents.attachEventBroker(broker);
            final NativeUndoIngressObserverTest.Manager manager = new NativeUndoIngressObserverTest.Manager();
            final List<Published> published = new ArrayList<>();
            final List<dev.turboism.sdk.cubism.history.HistoryEntryDetail> observedDetails = new ArrayList<>();
            final NativeEditIngress ingress = new NativeEditIngress(
                    brushUndoResolver(),
                    manager,
                    (o, r, s, l) -> published.add(new Published(o, r, s, l)),
                    () -> {},
                    historyEvents,
                    observedDetails::add);
            try {
                ingress.setDemand(true, false);
                ingress.attach();

                final MutableBrushDouble liveBrush = new MutableBrushDouble("brush-1", "AfterRename", "SPLINE", 1.5f);
                final SimpleBasicDataEntry first = new SimpleBasicDataEntry(
                        "Rename Brush", liveBrush, new BrushUndoPayload(liveBrush, "BeforeRename", "SPLINE", 1.5f));
                manager.commit(first);
                assertEquals(1, ingress.drain());

                // Subsequent edit mutates liveBrush so only commit-time capture could preserve AfterRename.
                liveBrush.name = "LaterRename";
                final SimpleBasicDataEntry second = new SimpleBasicDataEntry(
                        "Rename Brush Again",
                        liveBrush,
                        new BrushUndoPayload(liveBrush, "AfterRename", "SPLINE", 1.5f));
                manager.commit(second);
                assertEquals(1, ingress.drain());

                final var firstObserved =
                        EditorHistoryMetadataRegistry.observed(first).orElseThrow();
                assertEquals(
                        dev.turboism.sdk.cubism.history.HistoryAction.DetailLevel.FULL, firstObserved.detailLevel());
                assertTrue(firstObserved.degradationCode().isEmpty());
                assertEquals(
                        Optional.of("BeforeRename"),
                        firstObserved.changes().get(0).before());
                assertEquals(
                        Optional.of("AfterRename"),
                        firstObserved.changes().get(0).after());

                assertTrue(published.isEmpty(), "commit-capture-only mode must not publish semantic events");
                assertTrue(observedDetails.isEmpty(), "commit-capture-only mode must not notify object-state consumer");
                assertTrue(historyEventsList.isEmpty(), "commit-capture-only mode must not emit HistoryLifecycleEvent");
            } finally {
                ingress.close();
            }
        } finally {
            scheduler.shutdown();
        }
    }

    private static VerifiedMemberResolver brushUndoResolver() {
        final ArrayList<StaticSelector> all = new ArrayList<>(selectors());
        all.add(StaticSelector.classSelector(
                "cubism.editor-history.semantic.simple.class", internal(SimpleBasicDataEntry.class)));
        all.add(method(
                "cubism.editor-history.semantic.simple.target",
                SimpleBasicDataEntry.class,
                "getTarget",
                "()Ljava/lang/Object;"));
        all.add(method(
                "cubism.editor-history.semantic.simple.undo",
                SimpleBasicDataEntry.class,
                "getUndoData",
                "()Ljava/lang/Object;"));
        all.add(method(
                "cubism.editor-history.semantic.simple.redo",
                SimpleBasicDataEntry.class,
                "getRedoData",
                "()Ljava/lang/Object;"));
        all.add(StaticSelector.classSelector(
                "cubism.editor-history.semantic.art-path-brush-undo.class", internal(BrushUndoPayload.class)));
        final int pf = java.lang.reflect.Modifier.PUBLIC | java.lang.reflect.Modifier.FINAL;
        all.add(StaticSelector.field(
                "cubism.editor-history.semantic.art-path-brush-undo.original",
                internal(BrushUndoPayload.class),
                "original",
                "Ljava/lang/Object;",
                pf));
        all.add(StaticSelector.field(
                "cubism.editor-history.semantic.art-path-brush-undo.name",
                internal(BrushUndoPayload.class),
                "name",
                "Ljava/lang/String;",
                pf));
        all.add(StaticSelector.field(
                "cubism.editor-history.semantic.art-path-brush-undo.drawing-curve-type",
                internal(BrushUndoPayload.class),
                "drawingCurveType",
                "Ljava/lang/Object;",
                pf));
        all.add(StaticSelector.field(
                "cubism.editor-history.semantic.art-path-brush-undo.width-coefficient",
                internal(BrushUndoPayload.class),
                "widthCoefficient",
                "F",
                pf));
        all.add(StaticSelector.classSelector(
                "cubism.editor-model.art-path-brush.class", internal(MutableBrushDouble.class)));
        all.add(method(
                "cubism.editor-model.art-path-brush.id",
                MutableBrushDouble.class,
                "getId",
                "()L" + internal(SourceId.class) + ";"));
        all.add(method(
                "cubism.editor-model.art-path-brush.guid",
                MutableBrushDouble.class,
                "getGuid",
                "()L" + internal(SourceId.class) + ";"));
        all.add(method(
                "cubism.editor-model.art-path-brush.name",
                MutableBrushDouble.class,
                "getName",
                "()Ljava/lang/String;"));
        all.add(method(
                "cubism.editor-model.art-path-brush.drawing-curve-type",
                MutableBrushDouble.class,
                "getDrawingCurveType",
                "()Ljava/lang/Object;"));
        all.add(method(
                "cubism.editor-model.art-path-brush.width-coefficient",
                MutableBrushDouble.class,
                "getWidthCoefficient",
                "()F"));
        all.add(method("cubism.editor-model.guid.value", SourceId.class, "value", "()Ljava/lang/String;"));
        return TestVerifiedResolvers.create(
                "5.3.02",
                "adapter.editor-model.readwrite",
                Set.of("cubism.editor-history.read", "cubism.editor-history.semantic-read"),
                all,
                NativeEditIngressTest.class.getClassLoader());
    }

    public static final class SimpleBasicDataEntry extends NativeUndoIngressObserverTest.Entry {
        private final Object target;
        private final Object undoData;

        SimpleBasicDataEntry(final String name, final Object ignoredLiveTarget, final Object undoData) {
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

    public static final class BrushUndoPayload {
        public final Object original;
        public final String name;
        public final Object drawingCurveType;
        public final float widthCoefficient;

        BrushUndoPayload(
                final Object original, final String name, final Object drawingCurveType, final float widthCoefficient) {
            this.original = original;
            this.name = name;
            this.drawingCurveType = drawingCurveType;
            this.widthCoefficient = widthCoefficient;
        }
    }

    public static final class MutableBrushDouble {
        private final SourceId guid;
        String name;
        Object drawingCurveType;
        float widthCoefficient;

        MutableBrushDouble(
                final String guid, final String name, final Object drawingCurveType, final float widthCoefficient) {
            this.guid = new SourceId(guid);
            this.name = name;
            this.drawingCurveType = drawingCurveType;
            this.widthCoefficient = widthCoefficient;
        }

        public SourceId getGuid() {
            return guid;
        }

        public SourceId getId() {
            return guid;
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

    private static VerifiedMemberResolver keyformGridUndoResolver() {
        final ArrayList<StaticSelector> all = new ArrayList<>();
        for (final StaticSelector selector : selectors()) {
            if (!selector.alias().equals("cubism.editor-model.art-mesh-source.class")) {
                all.add(selector);
            }
        }
        all.add(StaticSelector.classSelector(
                "cubism.editor-model.art-mesh-source.class", internal(MutableControllableMesh.class)));
        all.add(StaticSelector.classSelector("cubism.editor-model.glue-source.class", internal(PartId.class)));
        all.add(StaticSelector.classSelector(
                "cubism.editor-history.semantic.keyform-grid-undo.class", internal(KeyFormGridCommitEntry.class)));
        all.add(method(
                "cubism.editor-history.semantic.keyform-grid-undo.target",
                KeyFormGridCommitEntry.class,
                "target",
                "()Ljava/lang/Object;"));
        all.add(method(
                "cubism.editor-history.semantic.keyform-grid-undo.before",
                KeyFormGridCommitEntry.class,
                "before",
                "()Ljava/util/List;"));
        all.add(method(
                "cubism.editor-history.semantic.keyform-grid-undo.after",
                KeyFormGridCommitEntry.class,
                "after",
                "()Ljava/util/List;"));
        all.add(method(
                "cubism.editor-history.semantic.keyform-grid-undo.before-grid",
                KeyFormGridCommitEntry.class,
                "beforeGrid",
                "()L" + internal(KeyformGridDouble.class) + ";"));
        all.add(method(
                "cubism.editor-history.semantic.keyform-grid-undo.after-grid",
                KeyFormGridCommitEntry.class,
                "afterGrid",
                "()L" + internal(KeyformGridDouble.class) + ";"));
        all.add(method(
                "cubism.editor-model.parameter-controllable.keyforms",
                MutableControllableMesh.class,
                "keyforms",
                "()Ljava/util/List;"));
        all.add(method(
                "cubism.editor-model.parameter-controllable.keyform-grid",
                MutableControllableMesh.class,
                "keyformGrid",
                "()L" + internal(KeyformGridDouble.class) + ";"));
        all.add(method(
                "cubism.editor-model.keyform-grid.bindings",
                KeyformGridDouble.class,
                "bindings",
                "()Ljava/util/List;"));
        return TestVerifiedResolvers.create(
                "5.3.05",
                "adapter.editor-model.readwrite",
                Set.of("cubism.editor-history.read", "cubism.editor-history.semantic-read"),
                all,
                NativeEditIngressTest.class.getClassLoader());
    }

    private static VerifiedMemberResolver deformerToolUndoResolver() {
        final Set<String> overridden = Set.of(
                "cubism.editor-model.warp-source.class",
                "cubism.editor-model.parameter-controllable-source.id",
                "cubism.editor-model.parameter-controllable-source.local-name",
                "cubism.editor-model.id.value");
        final List<StaticSelector> all = new ArrayList<>();
        for (final StaticSelector s : selectors()) {
            if (!overridden.contains(s.alias())) {
                all.add(s);
            }
        }
        all.add(StaticSelector.classSelector(
                "cubism.editor-history.semantic.auto-face-slider.class", internal(MutableAutoFaceEntry.class)));
        all.add(method(
                "cubism.editor-history.semantic.auto-face-slider.before",
                MutableAutoFaceEntry.class,
                "getBeforeValue",
                "()I"));
        all.add(method(
                "cubism.editor-history.semantic.auto-face-slider.after",
                MutableAutoFaceEntry.class,
                "getAfterValue",
                "()Ljava/lang/Integer;"));
        all.add(method(
                "cubism.editor-history.semantic.auto-face-slider.obj",
                MutableAutoFaceEntry.class,
                "getObj",
                "()L" + internal(MutableAutoFaceObj.class) + ";"));
        all.add(method(
                "cubism.editor-history.semantic.auto-face-slider.slider",
                MutableAutoFaceObj.class,
                "b",
                "()L" + internal(MutableSliderControl.class) + ";"));
        all.add(method(
                "cubism.editor-history.semantic.auto-face-slider.slider-value",
                MutableSliderControl.class,
                "getValue",
                "()I"));
        all.add(StaticSelector.classSelector(
                "cubism.editor-history.semantic.deformer-original-shape.class",
                internal(MutableOriginalShapeEntry.class)));
        all.add(method(
                "cubism.editor-history.semantic.deformer-original-shape.deformer",
                MutableOriginalShapeEntry.class,
                "getTargetDeformerSource",
                "()L" + internal(MutableDeformerWithExt.class) + ";"));
        all.add(StaticSelector.field(
                "cubism.editor-history.semantic.deformer-original-shape.undo-backup",
                internal(MutableOriginalShapeEntry.class),
                "backUp_forUndo",
                "L" + internal(OriginalShapeSnapshot.class) + ";",
                2));
        all.add(StaticSelector.field(
                "cubism.editor-history.semantic.deformer-original-shape.redo-backup",
                internal(MutableOriginalShapeEntry.class),
                "backUp_forRedo",
                "L" + internal(OriginalShapeSnapshot.class) + ";",
                2));
        all.add(method(
                "cubism.editor-history.semantic.deformer-original-shape.backup-positions",
                OriginalShapeSnapshot.class,
                "getPositions",
                "()[F"));
        all.add(method(
                "cubism.editor-history.semantic.deformer-original-shape.backup-auto-refresh",
                OriginalShapeSnapshot.class,
                "getAutoRefreshIsAvailable",
                "()Z"));
        all.add(method(
                "cubism.editor-history.semantic.deformer-original-shape.backup-available",
                OriginalShapeSnapshot.class,
                "isAvailable",
                "()Z"));
        all.add(method(
                "cubism.editor-model.parameter-controllable-source.extensions",
                MutableDeformerWithExt.class,
                "getExtensions",
                "()Ljava/util/List;"));
        all.add(StaticSelector.classSelector(
                "cubism.editor-history.semantic.deformer-original-shape.extension-class",
                internal(MutableOriginalShapeExtension.class)));
        all.add(method(
                "cubism.editor-history.semantic.deformer-original-shape.extension-original-shape",
                MutableOriginalShapeExtension.class,
                "getOriginalShape",
                "()L" + internal(OriginalShapeSnapshot.class) + ";"));
        all.add(method(
                "cubism.editor-history.semantic.undoable.can-redo",
                MutableOriginalShapeEntry.class,
                "canRedo",
                "()Z"));
        all.add(StaticSelector.classSelector(
                "cubism.editor-history.semantic.group.class", internal(GroupBasicDataEntry.class)));
        all.add(method(
                "cubism.editor-history.semantic.group.edits",
                GroupBasicDataEntry.class,
                "getEdits",
                "()Ljava/util/List;"));
        all.add(method("cubism.editor-history.semantic.group.count", GroupBasicDataEntry.class, "getCount", "()I"));
        all.add(StaticSelector.classSelector(
                "cubism.editor-model.warp-source.class", internal(MutableDeformerWithExt.class)));
        all.add(method(
                "cubism.editor-model.parameter-controllable-source.id",
                MutableDeformerWithExt.class,
                "id",
                "()L" + internal(SourceId.class) + ";"));
        all.add(method(
                "cubism.editor-model.parameter-controllable-source.local-name",
                MutableDeformerWithExt.class,
                "getLocalName",
                "()Ljava/lang/String;"));
        all.add(method("cubism.editor-model.id.value", SourceId.class, "value", "()Ljava/lang/String;"));
        return TestVerifiedResolvers.create(
                "5.3.05",
                "adapter.editor-model.readwrite",
                Set.of("cubism.editor-history.read", "cubism.editor-history.semantic-read"),
                all,
                NativeEditIngressTest.class.getClassLoader());
    }

    public record KeyformGridDouble(List<Object> bindings) {}

    public static final class MutableControllableMesh extends ControllableSource {
        private final SourceId id;
        List<Object> keyforms;
        KeyformGridDouble keyformGrid;

        MutableControllableMesh(
                final String id,
                final String localName,
                final List<Object> keyforms,
                final KeyformGridDouble keyformGrid) {
            super(localName);
            this.id = new SourceId(id);
            this.keyforms = keyforms;
            this.keyformGrid = keyformGrid;
        }

        @Override
        public SourceId id() {
            return id;
        }

        public List<Object> keyforms() {
            return keyforms;
        }

        public KeyformGridDouble keyformGrid() {
            return keyformGrid;
        }
    }

    public static final class KeyFormGridCommitEntry extends NativeUndoIngressObserverTest.Entry {
        private final Object target;
        private final List<Object> before;
        private final List<Object> after;
        private final KeyformGridDouble beforeGrid;
        private final KeyformGridDouble afterGrid;

        KeyFormGridCommitEntry(
                final String name,
                final Object target,
                final List<Object> before,
                final List<Object> after,
                final KeyformGridDouble beforeGrid,
                final KeyformGridDouble afterGrid) {
            super(name);
            this.target = target;
            this.before = before;
            this.after = after;
            this.beforeGrid = beforeGrid;
            this.afterGrid = afterGrid;
        }

        public Object target() {
            return target;
        }

        public List<Object> before() {
            return before;
        }

        public List<Object> after() {
            return after;
        }

        public KeyformGridDouble beforeGrid() {
            return beforeGrid;
        }

        public KeyformGridDouble afterGrid() {
            return afterGrid;
        }
    }

    public static final class MutableAutoFaceEntry extends NativeUndoIngressObserverTest.Entry {
        private final int beforeValue;
        Integer afterValue;
        private final MutableAutoFaceObj obj;

        MutableAutoFaceEntry(final String name, final int beforeValue, final MutableAutoFaceObj obj) {
            super(name);
            this.beforeValue = beforeValue;
            this.obj = obj;
        }

        public int getBeforeValue() {
            return beforeValue;
        }

        public Integer getAfterValue() {
            return afterValue;
        }

        public MutableAutoFaceObj getObj() {
            return obj;
        }
    }

    public static final class MutableAutoFaceObj {
        private final MutableSliderControl slider;

        MutableAutoFaceObj(final MutableSliderControl slider) {
            this.slider = slider;
        }

        public MutableSliderControl b() {
            return slider;
        }
    }

    public static final class MutableSliderControl {
        int value;

        MutableSliderControl(final int value) {
            this.value = value;
        }

        public int getValue() {
            return value;
        }
    }

    public static final class OriginalShapeSnapshot {
        private final boolean available;
        private final boolean autoRefresh;
        private final float[] positions;

        OriginalShapeSnapshot(final boolean available, final boolean autoRefresh, final float[] positions) {
            this.available = available;
            this.autoRefresh = autoRefresh;
            this.positions = positions;
        }

        public boolean isAvailable() {
            return available;
        }

        public boolean getAutoRefreshIsAvailable() {
            return autoRefresh;
        }

        public float[] getPositions() {
            return positions;
        }
    }

    public static final class MutableOriginalShapeExtension {
        OriginalShapeSnapshot originalShape;

        MutableOriginalShapeExtension(final OriginalShapeSnapshot originalShape) {
            this.originalShape = originalShape;
        }

        public OriginalShapeSnapshot getOriginalShape() {
            return originalShape;
        }
    }

    public static final class MutableDeformerWithExt {
        private final SourceId id;
        private final String localName;
        private final List<Object> extensions;

        MutableDeformerWithExt(final String id, final String localName, final OriginalShapeSnapshot liveShape) {
            this.id = new SourceId(id);
            this.localName = localName;
            this.extensions = List.of(new MutableOriginalShapeExtension(liveShape));
        }

        public SourceId id() {
            return id;
        }

        public String getLocalName() {
            return localName;
        }

        public List<Object> getExtensions() {
            return extensions;
        }
    }

    public static final class MutableOriginalShapeEntry extends NativeUndoIngressObserverTest.Entry {
        private final MutableDeformerWithExt deformer;
        boolean canRedo;

        @SuppressWarnings("unused")
        private final OriginalShapeSnapshot backUp_forUndo;

        @SuppressWarnings("unused")
        private OriginalShapeSnapshot backUp_forRedo;

        MutableOriginalShapeEntry(
                final String name, final MutableDeformerWithExt deformer, final OriginalShapeSnapshot undoBackup) {
            super(name);
            this.deformer = deformer;
            this.backUp_forUndo = undoBackup;
        }

        public MutableDeformerWithExt getTargetDeformerSource() {
            return deformer;
        }

        public boolean canRedo() {
            return canRedo;
        }
    }

    private static VerifiedMemberResolver groupedBrushUndoResolver() {
        final ArrayList<StaticSelector> all = new ArrayList<>(selectors());
        all.add(StaticSelector.classSelector(
                "cubism.editor-history.semantic.group.class", internal(GroupBasicDataEntry.class)));
        all.add(method(
                "cubism.editor-history.semantic.group.edits",
                GroupBasicDataEntry.class,
                "getEdits",
                "()Ljava/util/List;"));
        all.add(method("cubism.editor-history.semantic.group.count", GroupBasicDataEntry.class, "getCount", "()I"));
        all.add(StaticSelector.classSelector(
                "cubism.editor-history.semantic.simple.class", internal(SimpleBasicDataEntry.class)));
        all.add(method(
                "cubism.editor-history.semantic.simple.target",
                SimpleBasicDataEntry.class,
                "getTarget",
                "()Ljava/lang/Object;"));
        all.add(method(
                "cubism.editor-history.semantic.simple.undo",
                SimpleBasicDataEntry.class,
                "getUndoData",
                "()Ljava/lang/Object;"));
        all.add(method(
                "cubism.editor-history.semantic.simple.redo",
                SimpleBasicDataEntry.class,
                "getRedoData",
                "()Ljava/lang/Object;"));
        all.add(StaticSelector.classSelector(
                "cubism.editor-history.semantic.art-path-brush-undo.class", internal(BrushUndoPayload.class)));
        final int pf = java.lang.reflect.Modifier.PUBLIC | java.lang.reflect.Modifier.FINAL;
        all.add(StaticSelector.field(
                "cubism.editor-history.semantic.art-path-brush-undo.original",
                internal(BrushUndoPayload.class),
                "original",
                "Ljava/lang/Object;",
                pf));
        all.add(StaticSelector.field(
                "cubism.editor-history.semantic.art-path-brush-undo.name",
                internal(BrushUndoPayload.class),
                "name",
                "Ljava/lang/String;",
                pf));
        all.add(StaticSelector.field(
                "cubism.editor-history.semantic.art-path-brush-undo.drawing-curve-type",
                internal(BrushUndoPayload.class),
                "drawingCurveType",
                "Ljava/lang/Object;",
                pf));
        all.add(StaticSelector.field(
                "cubism.editor-history.semantic.art-path-brush-undo.width-coefficient",
                internal(BrushUndoPayload.class),
                "widthCoefficient",
                "F",
                pf));
        all.add(StaticSelector.classSelector(
                "cubism.editor-model.art-path-brush.class", internal(MutableBrushDouble.class)));
        all.add(method(
                "cubism.editor-model.art-path-brush.id",
                MutableBrushDouble.class,
                "getId",
                "()L" + internal(SourceId.class) + ";"));
        all.add(method(
                "cubism.editor-model.art-path-brush.guid",
                MutableBrushDouble.class,
                "getGuid",
                "()L" + internal(SourceId.class) + ";"));
        all.add(method(
                "cubism.editor-model.art-path-brush.name",
                MutableBrushDouble.class,
                "getName",
                "()Ljava/lang/String;"));
        all.add(method(
                "cubism.editor-model.art-path-brush.drawing-curve-type",
                MutableBrushDouble.class,
                "getDrawingCurveType",
                "()Ljava/lang/Object;"));
        all.add(method(
                "cubism.editor-model.art-path-brush.width-coefficient",
                MutableBrushDouble.class,
                "getWidthCoefficient",
                "()F"));
        all.add(method("cubism.editor-model.guid.value", SourceId.class, "value", "()Ljava/lang/String;"));
        return TestVerifiedResolvers.create(
                "5.3.02",
                "adapter.editor-model.readwrite",
                Set.of("cubism.editor-history.read", "cubism.editor-history.semantic-read"),
                all,
                NativeEditIngressTest.class.getClassLoader());
    }

    public static final class GroupBasicDataEntry extends NativeUndoIngressObserverTest.Entry {
        private final List<Object> edits;

        GroupBasicDataEntry(final String name, final List<Object> edits) {
            super(name);
            this.edits = List.copyOf(edits);
        }

        public List<Object> getEdits() {
            return edits;
        }

        public int getCount() {
            return edits.size();
        }
    }
}
