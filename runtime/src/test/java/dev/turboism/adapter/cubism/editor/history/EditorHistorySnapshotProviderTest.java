package dev.turboism.adapter.cubism.editor.history;

import static dev.turboism.adapter.cubism.editor.EditorTestFixtures.desc;
import static dev.turboism.adapter.cubism.editor.EditorTestFixtures.internal;
import static dev.turboism.adapter.cubism.editor.EditorTestFixtures.method;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.editor.history.decoder.NativeHistoryDecodeResult;
import dev.turboism.adapter.cubism.editor.history.decoder.NativeHistoryDecoderRegistry;
import dev.turboism.adapter.cubism.editor.history.decoder.SwingUndoDecoderRegistry;
import dev.turboism.mapping.verification.EditorSwingHistorySliceLoader;
import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.contract.ReviewedHostArtifacts;
import dev.turboism.mapping.verification.contract.StaticSelector;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.history.HistoryAction;
import dev.turboism.sdk.cubism.history.HistoryChange;
import dev.turboism.sdk.cubism.history.HistoryEditContext;
import dev.turboism.sdk.cubism.history.HistoryEntryDetail;
import dev.turboism.sdk.cubism.history.HistoryGroup;
import dev.turboism.sdk.cubism.history.HistoryMoveResult;
import dev.turboism.sdk.cubism.history.HistoryOrigin;
import dev.turboism.sdk.cubism.history.HistorySnapshot;
import dev.turboism.sdk.cubism.history.HistoryTarget;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import javax.swing.undo.AbstractUndoableEdit;
import javax.swing.undo.UndoManager;
import javax.swing.undo.UndoableEdit;
import org.junit.jupiter.api.Test;

class EditorHistorySnapshotProviderTest {

    @Test
    void projectsImmutableHistoryAndAdvancesRevisionOnlyWhenStateChanges() {
        final Manager manager = new Manager();
        manager.entries.add(new Entry("Set Parameter", true));
        manager.position = 1;
        Host.document = new Document(manager);
        final AtomicLong generation = new AtomicLong(4);
        final EditorHistorySnapshotProvider provider =
                new EditorHistorySnapshotProvider(() -> Optional.of(resolver()), generation::get);

        final HistorySnapshot first = provider.snapshot();
        final HistorySnapshot same = provider.snapshot();
        manager.position = 0;
        final HistorySnapshot undone = provider.snapshot();

        assertEquals(HistorySnapshot.Availability.AVAILABLE, first.availability());
        assertEquals(4, first.generation());
        assertEquals(1, first.position());
        assertEquals("Set Parameter", first.entries().get(0).label());
        assertTrue(first.canUndo());
        assertFalse(first.canRedo());
        assertFalse(first.documentBindingId().isBlank());
        assertFalse(first.managerBindingId().isBlank());
        assertTrue(provider.isCurrentBinding(first));
        assertEquals(first.revision(), same.revision());
        assertSame(first, same, "unchanged history should reuse its immutable projection");
        assertEquals(first.revision() + 1, undone.revision());
        assertFalse(undone.canUndo());
        assertTrue(undone.canRedo());
    }

    @Test
    void enrichesOnlyEntriesRegisteredByTurboism() {
        final Manager manager = new Manager();
        final Entry nativeEntry = new Entry("Native edit", true);
        final Entry turboismEntry = new Entry("Turboism: Set Parameter Value", true);
        manager.entries.add(nativeEntry);
        manager.entries.add(turboismEntry);
        manager.position = 2;
        Host.document = new Document(manager);
        EditorHistoryMetadataRegistry.register(
                turboismEntry,
                new HistoryAction(
                        HistoryAction.Kind.SET_PARAMETER_VALUE,
                        "PARAMETER",
                        "ParamAngleX",
                        "value",
                        Optional.of("0.0"),
                        Optional.of("-19.8"),
                        HistoryAction.DetailLevel.FULL));
        final EditorHistorySnapshotProvider provider =
                new EditorHistorySnapshotProvider(() -> Optional.of(resolver()), () -> 6);

        final HistorySnapshot snapshot = provider.snapshot();

        assertEquals(
                HistoryAction.DetailLevel.LABEL_ONLY, snapshot.entries().get(0).detailLevel());
        assertEquals(HistoryAction.DetailLevel.FULL, snapshot.entries().get(1).detailLevel());
        assertEquals(
                "ParamAngleX", snapshot.entries().get(1).action().orElseThrow().targetId());
    }

    @Test
    void authoritativeSemanticMetadataWinsBeforeAnyNativeFallback() {
        final Manager manager = new Manager();
        final Entry entry = new Entry("Host label", true);
        manager.entries.add(entry);
        manager.position = 1;
        Host.document = new Document(manager);
        EditorHistoryMetadataRegistry.registerDetail(
                entry,
                HistoryEntryDetail.labelOnly(
                        "Captured semantic summary",
                        HistoryOrigin.turboism("test-plugin", "operation-1"),
                        "history.detail.captured-label-only"));
        final EditorHistorySnapshotProvider provider =
                new EditorHistorySnapshotProvider(() -> Optional.of(resolver()), () -> 6);

        final var projected = provider.snapshot().entries().get(0).detail();
        assertEquals("Captured semantic summary", projected.summary());
        assertEquals(HistoryOrigin.Kind.TURBOISM, projected.origin().kind());
        assertEquals(
                "history.detail.captured-label-only",
                projected.degradationCode().orElseThrow());
    }

    @Test
    void observedDetailFillsEntriesThatHaveNoAuthoritativeMetadata() {
        final Manager manager = new Manager();
        final Entry entry = new Entry("Native edit", true);
        manager.entries.add(entry);
        manager.position = 1;
        Host.document = new Document(manager);
        EditorHistoryMetadataRegistry.registerObserved(
                entry,
                HistoryEntryDetail.labelOnly(
                        "Observed at commit", HistoryOrigin.hostUnattributed(), "history.detail.native-decoded"));
        final EditorHistorySnapshotProvider provider =
                new EditorHistorySnapshotProvider(() -> Optional.of(resolver()), () -> 6);

        final var projected = provider.snapshot().entries().get(0).detail();

        assertEquals("Observed at commit", projected.summary());
        assertEquals(HistoryOrigin.Kind.HOST_UNATTRIBUTED, projected.origin().kind());
        assertFalse(
                EditorHistoryMetadataRegistry.claimsProvenance(entry),
                "reading an observed detail must not claim the entry");
    }

    @Test
    void anObservedGroupThatGrewAfterCommitIsDecodedAgain() {
        final Manager manager = new Manager();
        final Entry entry = new Entry("Grouped edit", true);
        entry.groupCount = 2;
        manager.entries.add(entry);
        manager.position = 1;
        Host.document = new Document(manager);
        EditorHistoryMetadataRegistry.registerObserved(
                entry,
                new HistoryEntryDetail(
                        "Observed while open",
                        HistoryAction.DetailLevel.PARTIAL,
                        HistoryOrigin.hostUnattributed(),
                        List.of(),
                        List.of(),
                        Optional.of(new HistoryGroup(
                                Optional.empty(),
                                1,
                                List.of(HistoryEntryDetail.labelOnly(
                                        "child", HistoryOrigin.hostUnattributed(), "history.detail.native-decoded")),
                                false)),
                        Optional.of("history.detail.group-partial")));
        final EditorHistorySnapshotProvider provider =
                new EditorHistorySnapshotProvider(() -> Optional.of(resolver()), () -> 6);

        final var projected = provider.snapshot().entries().get(0).detail();

        assertNotEquals("Observed while open", projected.summary());
        assertTrue(projected.group().isEmpty(), "the stale group projection must be replaced");
    }

    @Test
    void containsPendingPostStateRecursesIntoNestedAndHoistedGroupsWithoutMatchingOtherCodes() {
        final HistoryEntryDetail pendingLeaf = HistoryEntryDetail.labelOnly(
                "Pending child", HistoryOrigin.hostUnattributed(), "history.detail.post-state-unavailable");
        final HistoryEntryDetail afterUnavailableLeaf = HistoryEntryDetail.labelOnly(
                "Normalized missing", HistoryOrigin.hostUnattributed(), "history.after-value-unavailable");
        final HistoryEntryDetail fullLeaf = HistoryEntryDetail.labelOnly(
                "Complete child", HistoryOrigin.hostUnattributed(), "history.detail.native-decoded");

        assertFalse(EditorHistorySnapshotSupport.containsPendingPostState(null));
        assertTrue(EditorHistorySnapshotSupport.containsPendingPostState(pendingLeaf));
        assertFalse(EditorHistorySnapshotSupport.containsPendingPostState(afterUnavailableLeaf));
        assertFalse(EditorHistorySnapshotSupport.containsPendingPostState(fullLeaf));

        final HistoryEntryDetail singleLevelGroup = new HistoryEntryDetail(
                "Group partial",
                HistoryAction.DetailLevel.PARTIAL,
                HistoryOrigin.hostUnattributed(),
                List.of(),
                List.of(),
                Optional.of(new HistoryGroup(Optional.empty(), 2, List.of(pendingLeaf, fullLeaf), false)),
                Optional.of("history.detail.group-partial"));
        assertTrue(EditorHistorySnapshotSupport.containsPendingPostState(singleLevelGroup));

        final HistoryEntryDetail hoistedScopeVaryGroup = new HistoryEntryDetail(
                "Hoisted scope vary",
                HistoryAction.DetailLevel.PARTIAL,
                HistoryOrigin.hostUnattributed(),
                List.of(),
                List.of(),
                Optional.of(new HistoryGroup(Optional.empty(), 2, List.of(fullLeaf, pendingLeaf), false)),
                Optional.of("history.detail.group-scope-vary"));
        assertTrue(EditorHistorySnapshotSupport.containsPendingPostState(hoistedScopeVaryGroup));

        final HistoryEntryDetail nestedGroup = new HistoryEntryDetail(
                "Outer group",
                HistoryAction.DetailLevel.PARTIAL,
                HistoryOrigin.hostUnattributed(),
                List.of(),
                List.of(),
                Optional.of(new HistoryGroup(Optional.empty(), 1, List.of(singleLevelGroup), false)),
                Optional.of("history.detail.group-partial"));
        assertTrue(EditorHistorySnapshotSupport.containsPendingPostState(nestedGroup));

        final HistoryEntryDetail nonPendingGroup = new HistoryEntryDetail(
                "Non-pending partial group",
                HistoryAction.DetailLevel.PARTIAL,
                HistoryOrigin.hostUnattributed(),
                List.of(),
                List.of(),
                Optional.of(new HistoryGroup(Optional.empty(), 2, List.of(afterUnavailableLeaf, fullLeaf), false)),
                Optional.of("history.detail.group-partial"));
        assertFalse(EditorHistorySnapshotSupport.containsPendingPostState(nonPendingGroup));
    }

    @Test
    void observedUsableRejectsGroupsContainingPendingPostStateDescendantsEvenWhenSettled() {
        final Entry entry = new Entry("Grouped edit", true);
        entry.groupCount = 2;
        final HistoryEntryDetail pendingLeaf = HistoryEntryDetail.labelOnly(
                "Pending child", HistoryOrigin.hostUnattributed(), "history.detail.post-state-unavailable");
        final HistoryEntryDetail completeLeaf = HistoryEntryDetail.labelOnly(
                "Complete child", HistoryOrigin.hostUnattributed(), "history.detail.native-decoded");
        final HistoryEntryDetail pendingGroup = new HistoryEntryDetail(
                "Grouped edit",
                HistoryAction.DetailLevel.PARTIAL,
                HistoryOrigin.hostUnattributed(),
                List.of(),
                List.of(),
                Optional.of(new HistoryGroup(Optional.empty(), 2, List.of(pendingLeaf, completeLeaf), false)),
                Optional.of("history.detail.group-values-vary"));
        final HistoryEntryDetail nestedPendingGroup = new HistoryEntryDetail(
                "Outer grouped edit",
                HistoryAction.DetailLevel.PARTIAL,
                HistoryOrigin.hostUnattributed(),
                List.of(),
                List.of(),
                Optional.of(new HistoryGroup(Optional.empty(), 1, List.of(pendingGroup), false)),
                Optional.of("history.detail.group-partial"));
        final HistoryEntryDetail stableGroup = new HistoryEntryDetail(
                "Stable grouped edit",
                HistoryAction.DetailLevel.PARTIAL,
                HistoryOrigin.hostUnattributed(),
                List.of(),
                List.of(),
                Optional.of(new HistoryGroup(Optional.empty(), 2, List.of(completeLeaf, completeLeaf), false)),
                Optional.of("history.detail.group-partial"));

        final VerifiedMemberResolver res = resolver();
        assertFalse(
                EditorHistorySnapshotSupport.observedUsable(
                        res, entry, Optional.of(pendingGroup), OptionalInt.of(2), true),
                "group with pending post-state child must not be reused even when settled");
        assertFalse(
                EditorHistorySnapshotSupport.observedUsable(
                        res, entry, Optional.of(nestedPendingGroup), OptionalInt.of(1), true),
                "nested group with pending post-state descendant must not be reused");
        assertTrue(
                EditorHistorySnapshotSupport.observedUsable(
                        res, entry, Optional.of(stableGroup), OptionalInt.of(2), true),
                "group without pending post-state descendants remains usable");
    }

    @Test
    void assignsStableEntryIdsAndProjectsRegisteredTransactionMetadata() {
        final Manager manager = new Manager();
        final Entry entry = new Entry("Adjust eye glues", true);
        manager.entries.add(entry);
        manager.position = 1;
        Host.document = new Document(manager);
        final EditorHistorySnapshotProvider provider =
                new EditorHistorySnapshotProvider(() -> Optional.of(resolver()), () -> 6);

        final HistorySnapshot first = provider.snapshot();
        final String entryId = first.entries().get(0).entryId().orElseThrow().value();
        EditorHistoryMetadataRegistry.registerTransaction(entry, "transaction-1");
        final HistorySnapshot enriched = provider.snapshot();

        assertTrue(entryId.startsWith("history-entry-"));
        assertEquals(entryId, enriched.entries().get(0).entryId().orElseThrow().value());
        assertEquals("transaction-1", enriched.entries().get(0).transactionId().orElseThrow());
    }

    @Test
    void mutableLabelsAndSameSizedHistoryReplacementStillAdvanceRevision() {
        final Manager manager = new Manager();
        final Entry entry = new Entry("Before", true);
        manager.entries.add(entry);
        manager.position = 1;
        Host.document = new Document(manager);
        final var provider = new EditorHistorySnapshotProvider(() -> Optional.of(resolver()), () -> 1);
        final var before = provider.snapshot();
        entry.label = "After";
        final var renamed = provider.snapshot();
        assertEquals("Before", before.entries().get(0).label());
        assertEquals("After", renamed.entries().get(0).label());
        assertEquals(before.revision() + 1, renamed.revision());
        manager.entries.set(0, new Entry("After", true));
        final var replaced = provider.snapshot();
        assertNotEquals(
                renamed.entries().get(0).entryId(), replaced.entries().get(0).entryId());
        assertEquals(renamed.revision() + 1, replaced.revision());
        assertSame(replaced, provider.snapshot());
    }

    @Test
    void metadataReusesImmutableValuesAndNeverUsesNativeEquality() {
        final Object first = new Object() {
            @Override
            public int hashCode() {
                throw new AssertionError("native hashCode");
            }

            @Override
            public boolean equals(final Object other) {
                throw new AssertionError("native equals");
            }
        };
        final Object second = new Object();
        final var original = EditorHistoryMetadataRegistry.metadata(first);
        assertSame(original, EditorHistoryMetadataRegistry.metadata(first));
        assertNotEquals(
                original.entryId(),
                EditorHistoryMetadataRegistry.metadata(second).entryId());
        EditorHistoryMetadataRegistry.registerTransaction(first, "transaction-updated");
        final var updated = EditorHistoryMetadataRegistry.metadata(first);
        assertEquals(original.entryId(), updated.entryId());
        assertEquals(Optional.empty(), original.transactionId());
        assertEquals(Optional.of("transaction-updated"), updated.transactionId());
        assertSame(updated, EditorHistoryMetadataRegistry.metadata(first));
    }

    @Test
    void movesToRequestedPositionAndReturnsTheObservedSnapshot() {
        final Manager manager = new Manager();
        manager.entries.add(new Entry("First", true));
        manager.entries.add(new Entry("Second", true));
        manager.entries.add(new Entry("Third", true));
        manager.position = 3;
        Host.document = new Document(manager);
        final EditorHistorySnapshotProvider provider =
                new EditorHistorySnapshotProvider(() -> Optional.of(resolver()), () -> 7);
        final HistorySnapshot before = provider.snapshot();

        final HistoryMoveResult result = provider.moveTo(before, 1);

        assertEquals(HistoryMoveResult.Outcome.MOVED, result.outcome());
        assertEquals(1, result.snapshot().position());
        assertEquals(before.revision() + 1, result.snapshot().revision());
        assertTrue(result.diagnosticId().isEmpty());
    }

    @Test
    void moveToPublishesOrderedHistoryLifecycleStates() throws Exception {
        final dev.turboism.core.runtime.RuntimeScheduler scheduler = dev.turboism.testkit.RuntimeTestKit.scheduler();
        try {
            final Manager manager = new Manager();
            manager.entries.add(new Entry("First", true));
            manager.entries.add(new Entry("Second", true));
            manager.entries.add(new Entry("Third", true));
            manager.position = 3;
            Host.document = new Document(manager);
            final dev.turboism.core.event.RuntimeEventBroker broker =
                    new dev.turboism.core.event.RuntimeEventBroker(scheduler);
            final dev.turboism.core.event.RuntimeEventBroker.Owner observer = broker.admit("history-observer");
            final List<String> phases = new java.util.concurrent.CopyOnWriteArrayList<>();
            broker.subscribe(
                    observer.key(),
                    dev.turboism.sdk.cubism.event.HistoryLifecycleEvent.Before.class,
                    event -> phases.add("before:" + event.kind() + ":"
                            + event.targetPosition().orElse(-1)));
            broker.subscribe(
                    observer.key(),
                    dev.turboism.sdk.cubism.event.HistoryLifecycleEvent.On.class,
                    event -> phases.add("on:" + event.kind() + ":" + event.position() + "/" + event.entryCount()));
            broker.subscribe(
                    observer.key(),
                    dev.turboism.sdk.cubism.event.HistoryLifecycleEvent.After.class,
                    event -> phases.add("after:" + event.kind() + ":" + event.succeeded()));
            observer.activate();
            final EditorHistorySnapshotProvider provider =
                    new EditorHistorySnapshotProvider(() -> Optional.of(resolver()), () -> 7);
            provider.attachEventBroker(broker);
            final HistorySnapshot before = provider.snapshot();

            final HistoryMoveResult result = provider.moveTo(before, 1);

            assertEquals(HistoryMoveResult.Outcome.MOVED, result.outcome());
            final long deadline = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(2);
            while (phases.size() < 3 && System.nanoTime() < deadline) {
                Thread.sleep(10L);
            }
            assertEquals(List.of("before:MOVE_TO:1", "on:MOVE_TO:1/3", "after:MOVE_TO:true"), phases);
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void aBeforeVetoShortCircuitsTheMoveAndPublishesNoPhase() throws Exception {
        final dev.turboism.core.runtime.RuntimeScheduler scheduler = dev.turboism.testkit.RuntimeTestKit.scheduler();
        try {
            final Manager manager = new Manager();
            manager.entries.add(new Entry("First", true));
            manager.entries.add(new Entry("Second", true));
            manager.position = 2;
            Host.document = new Document(manager);
            final dev.turboism.core.event.RuntimeEventBroker broker =
                    new dev.turboism.core.event.RuntimeEventBroker(scheduler);
            final dev.turboism.core.event.RuntimeEventBroker.Owner observer = broker.admit("history-veto");
            final List<String> phases = new java.util.concurrent.CopyOnWriteArrayList<>();
            broker.subscribe(
                    observer.key(),
                    dev.turboism.sdk.cubism.event.HistoryLifecycleEvent.Before.class,
                    event -> phases.add("before"));
            broker.subscribe(
                    observer.key(),
                    dev.turboism.sdk.cubism.event.HistoryLifecycleEvent.On.class,
                    event -> phases.add("on"));
            broker.subscribe(
                    observer.key(),
                    dev.turboism.sdk.cubism.event.HistoryLifecycleEvent.After.class,
                    event -> phases.add("after"));
            final List<String> vetoes = new java.util.concurrent.CopyOnWriteArrayList<>();
            broker.subscribe(
                    observer.key(), dev.turboism.sdk.cubism.event.HistoryLifecycleEvent.BeforeVeto.class, event -> {
                        vetoes.add(event.kind() + ":" + event.targetPosition().orElse(-1));
                        event.cancel("history locked");
                    });
            observer.activate();
            final EditorHistorySnapshotProvider provider =
                    new EditorHistorySnapshotProvider(() -> Optional.of(resolver()), () -> 9);
            provider.attachEventBroker(broker);
            final HistorySnapshot before = provider.snapshot();

            final HistoryMoveResult result = provider.moveTo(before, 1);

            assertEquals(HistoryMoveResult.Outcome.NO_CHANGE, result.outcome());
            assertEquals("history.move.vetoed", result.diagnosticId().orElseThrow());
            assertEquals(List.of("MOVE_TO:1"), vetoes);
            assertEquals(2, manager.position, "a vetoed move must leave the host cursor untouched");
            assertEquals(List.of(), phases, "a vetoed move publishes no Before, On or After");
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void bindingIdentityRejectsDocumentAndManagerFocusDrift() {
        final Manager firstManager = managerAt(1);
        final Document firstDocument = new Document(firstManager);
        Host.document = firstDocument;
        final EditorHistorySnapshotProvider provider =
                new EditorHistorySnapshotProvider(() -> Optional.of(resolver()), () -> 8);
        final HistorySnapshot first = provider.snapshot();
        assertTrue(provider.isCurrentBinding(first));

        Host.document = new Document(new Manager());
        assertFalse(provider.isCurrentBinding(first));

        Host.document = new Document(firstManager);
        assertFalse(provider.isCurrentBinding(first));

        Host.document = firstDocument;
        assertTrue(provider.isCurrentBinding(first));
    }

    @Test
    void collectedBindingsAreRemovedWithoutChangingLiveBindingIdentity() {
        final Document firstDocument = new Document(managerAt(1));
        Host.document = firstDocument;
        final EditorHistorySnapshotProvider.BindingIdentityTracker documents =
                new EditorHistorySnapshotProvider.BindingIdentityTracker("history-document-");
        final EditorHistorySnapshotProvider.BindingIdentityTracker managers =
                new EditorHistorySnapshotProvider.BindingIdentityTracker("history-manager-");
        final EditorHistorySnapshotProvider provider =
                new EditorHistorySnapshotProvider(() -> Optional.of(resolver()), () -> 9, documents, managers);
        provider.snapshot();

        Host.document = new Document(managerAt(1));
        final HistorySnapshot replacement = provider.snapshot();
        assertEquals(4, provider.trackedBindingIdentityCount());
        assertTrue(provider.isCurrentBinding(replacement));

        documents.clearAndEnqueueForTesting(firstDocument);
        managers.clearAndEnqueueForTesting(firstDocument.manager);

        assertTrue(provider.isCurrentBinding(replacement));
        assertEquals(replacement.documentBindingId(), provider.snapshot().documentBindingId());
        assertEquals(replacement.managerBindingId(), provider.snapshot().managerBindingId());
        assertEquals(2, provider.trackedBindingIdentityCount());
    }

    @Test
    void boundMoveRejectsDocumentAndManagerFocusDriftBeforeCallingTheHost() {
        final Manager firstManager = managerAt(3);
        final Document firstDocument = new Document(firstManager);
        Host.document = firstDocument;
        final EditorHistorySnapshotProvider provider =
                new EditorHistorySnapshotProvider(() -> Optional.of(resolver()), () -> 9);
        final HistorySnapshot expected = provider.snapshot();

        Host.document = new Document(new Manager());
        assertEquals(
                HistoryMoveResult.Outcome.REJECTED_STALE,
                provider.moveTo(expected, 1).outcome());
        assertEquals(3, firstManager.position);
        assertEquals(0, firstManager.moveCalls);

        Host.document = new Document(firstManager);
        assertEquals(
                HistoryMoveResult.Outcome.REJECTED_STALE,
                provider.moveTo(expected, 1).outcome());
        assertEquals(3, firstManager.position);
        assertEquals(0, firstManager.moveCalls);

        Host.document = firstDocument;
        assertEquals(
                HistoryMoveResult.Outcome.MOVED, provider.moveTo(expected, 1).outcome());
        assertEquals(1, firstManager.position);
        assertEquals(1, firstManager.moveCalls);
    }

    @Test
    void undoAndRedoUseTheBindingAwareMoveAndFailClosedWhenFocusChangesAfterSnapshot() {
        final Manager firstManager = managerAt(3);
        final Document firstDocument = new Document(firstManager);
        Host.document = firstDocument;
        final EditorHistorySnapshotProvider provider =
                new EditorHistorySnapshotProvider(() -> Optional.of(resolver()), () -> 10);

        assertEquals(HistoryMoveResult.Outcome.MOVED, provider.undo(2).outcome());
        assertEquals(1, firstManager.position);
        assertEquals(1, firstManager.moveCalls);
        assertEquals(HistoryMoveResult.Outcome.MOVED, provider.redo(1).outcome());
        assertEquals(2, firstManager.position);
        assertEquals(2, firstManager.moveCalls);

        firstManager.afterCanUndo = () -> Host.document = new Document(new Manager());
        assertEquals(HistoryMoveResult.Outcome.REJECTED_STALE, provider.undo(1).outcome());
        assertEquals(2, firstManager.position);
        assertEquals(2, firstManager.moveCalls);
    }

    @Test
    void undoRedoAndMoveToExecuteAtMostTwoFullProjections() {
        final Manager manager = managerAt(3);
        Host.document = new Document(manager);
        final EditorHistorySnapshotProvider provider =
                new EditorHistorySnapshotProvider(() -> Optional.of(resolver()), () -> 12);

        final long beforeUndo = provider.nativeProjectCount();
        final HistoryMoveResult undone = provider.undo(2);
        final long undoProjects = provider.nativeProjectCount() - beforeUndo;
        assertEquals(HistoryMoveResult.Outcome.MOVED, undone.outcome());
        assertEquals(1, undone.snapshot().position());
        assertEquals(2L, undoProjects, "undo should project at most twice (before and after)");

        final long beforeRedo = provider.nativeProjectCount();
        final HistoryMoveResult redone = provider.redo(1);
        final long redoProjects = provider.nativeProjectCount() - beforeRedo;
        assertEquals(HistoryMoveResult.Outcome.MOVED, redone.outcome());
        assertEquals(2, redone.snapshot().position());
        assertEquals(2L, redoProjects, "redo should project at most twice (before and after)");

        final HistorySnapshot expected = redone.snapshot();
        final long beforeMoveTo = provider.nativeProjectCount();
        final HistoryMoveResult moved = provider.moveTo(expected, 0);
        final long moveToProjects = provider.nativeProjectCount() - beforeMoveTo;
        assertEquals(HistoryMoveResult.Outcome.MOVED, moved.outcome());
        assertEquals(0, moved.snapshot().position());
        assertEquals(2L, moveToProjects, "moveTo should project at most twice (before and after)");
    }

    @Test
    void swingSnapshotSkipsDecoderRegistryForCachedEditsAndMatchesUncachedFields() throws Exception {
        final class SwingLoader extends ClassLoader {
            SwingLoader() {
                super(EditorHistorySnapshotProviderTest.class.getClassLoader());
            }

            Class<?> define(final String name, final byte[] bytes) {
                return defineClass(name, bytes, 0, bytes.length);
            }
        }
        final String prevDir = System.getProperty("turboism.test.verificationDir");
        try {
            if (prevDir == null || prevDir.isBlank()) {
                java.nio.file.Path dir = java.nio.file.Path.of("build/generated/verification")
                        .toAbsolutePath()
                        .normalize();
                if (!java.nio.file.Files.isDirectory(dir)) {
                    dir = java.nio.file.Path.of("../build/generated/verification")
                            .toAbsolutePath()
                            .normalize();
                }
                System.setProperty("turboism.test.verificationDir", dir.toString());
            }
            final SwingLoader loader = new SwingLoader();
            final VerifiedMemberResolver swingResolver = EditorSwingHistorySliceLoader.loadForVersion("5.3.05", loader)
                    .orElseThrow();
            final String managerInternal = swingResolver
                    .verifiedSelector(EditorSwingHistorySliceLoader.MANAGER_CLASS_ALIAS)
                    .ownerInternalName();
            final Class<?> managerClass = loader.define(
                    managerInternal.replace('/', '.'),
                    SwingUndoTransformerTest.generateSwingUndoManagerClass(managerInternal));
            final UndoManager swingManager =
                    (UndoManager) managerClass.getDeclaredConstructor().newInstance();

            final AtomicInteger labelCalls = new AtomicInteger();
            final UndoableEdit cachedEdit = new AbstractUndoableEdit() {
                @Override
                public String getPresentationName() {
                    labelCalls.incrementAndGet();
                    return "Cached Physics Edit";
                }

                @Override
                public boolean isSignificant() {
                    return false;
                }
            };
            final SwingUndoDecoderRegistry.SwingDecodeResult expectedDecode =
                    new SwingUndoDecoderRegistry().decode(swingResolver, cachedEdit);
            EditorHistoryMetadataRegistry.registerObservedSwing(cachedEdit, expectedDecode);
            final int labelCallsAfterIngress = labelCalls.get();

            swingManager.addEdit(cachedEdit);
            final EditorHistorySnapshotProvider provider =
                    new EditorHistorySnapshotProvider(Optional::empty, () -> 15L);

            final HistorySnapshot snap = provider.swingSnapshot(swingManager, swingResolver);
            assertEquals(HistorySnapshot.Availability.AVAILABLE, snap.availability());
            assertEquals(
                    0L, provider.swingDecodeCount(), "cached Swing edit must skip SwingUndoDecoderRegistry.decode");
            assertEquals(labelCallsAfterIngress, labelCalls.get(), "cached edit presentation name must not be re-read");
            assertEquals(1, snap.entries().size());
            assertEquals(expectedDecode.label(), snap.entries().get(0).label());
            assertEquals(expectedDecode.significant(), snap.entries().get(0).significant());
            assertEquals(expectedDecode.detail(), snap.entries().get(0).detail());

            // Uncached edit should decode once and then hit cache on subsequent projections
            final UndoableEdit uncachedEdit = new AbstractUndoableEdit() {
                @Override
                public String getPresentationName() {
                    return "Uncached Edit";
                }
            };
            swingManager.addEdit(uncachedEdit);
            final HistorySnapshot second = provider.swingSnapshot(swingManager, swingResolver);
            assertEquals(1L, provider.swingDecodeCount(), "only the newly added uncached edit should decode");
            assertEquals(2, second.entries().size());
            assertEquals("SWING.UNKNOWN", second.entries().get(1).label());

            provider.swingSnapshot(swingManager, swingResolver);
            assertEquals(1L, provider.swingDecodeCount(), "subsequent projection must reuse cached decode");
        } finally {
            if (prevDir == null) {
                System.clearProperty("turboism.test.verificationDir");
            } else {
                System.setProperty("turboism.test.verificationDir", prevDir);
            }
        }
    }

    @Test
    void swingSnapshotPreservesCursorDuringActiveGroupTransactionIncludingEmptyGroup() throws Exception {
        final class SwingLoader extends ClassLoader {
            SwingLoader() {
                super(EditorHistorySnapshotProviderTest.class.getClassLoader());
            }

            Class<?> define(final String name, final byte[] bytes) {
                return defineClass(name, bytes, 0, bytes.length);
            }
        }
        final String prevDir = System.getProperty("turboism.test.verificationDir");
        try {
            if (prevDir == null || prevDir.isBlank()) {
                java.nio.file.Path dir = java.nio.file.Path.of("build/generated/verification")
                        .toAbsolutePath()
                        .normalize();
                if (!java.nio.file.Files.isDirectory(dir)) {
                    dir = java.nio.file.Path.of("../build/generated/verification")
                            .toAbsolutePath()
                            .normalize();
                }
                System.setProperty("turboism.test.verificationDir", dir.toString());
            }
            final SwingLoader loader = new SwingLoader();
            final VerifiedMemberResolver swingResolver = EditorSwingHistorySliceLoader.loadForVersion("5.3.05", loader)
                    .orElseThrow();
            final String managerInternal = swingResolver
                    .verifiedSelector(EditorSwingHistorySliceLoader.MANAGER_CLASS_ALIAS)
                    .ownerInternalName();
            final String groupActiveFieldName = swingResolver
                    .verifiedSelector(EditorSwingHistorySliceLoader.MANAGER_GROUP_ACTIVE_ALIAS)
                    .memberName();
            final Class<?> managerClass = loader.define(
                    managerInternal.replace('/', '.'),
                    SwingUndoTransformerTest.generateSwingUndoManagerClass(managerInternal));
            final UndoManager swingManager =
                    (UndoManager) managerClass.getDeclaredConstructor().newInstance();
            final java.lang.reflect.Field groupActiveField = managerClass.getDeclaredField(groupActiveFieldName);
            groupActiveField.setAccessible(true);

            final EditorHistorySnapshotProvider provider =
                    new EditorHistorySnapshotProvider(Optional::empty, () -> 21L);

            swingManager.addEdit(new AbstractUndoableEdit() {});
            final HistorySnapshot beforeGroup = provider.swingSnapshot(swingManager, swingResolver);
            assertEquals(1, beforeGroup.position());
            assertTrue(beforeGroup.canUndo());

            // Enter group with an empty group edit (canUndo() == false when empty, true once children are added,
            // matching host jp.noids.ui.l.a)
            final List<UndoableEdit> groupChildren = new ArrayList<>();
            final UndoableEdit groupEdit = new AbstractUndoableEdit() {
                @Override
                public boolean addEdit(final UndoableEdit anEdit) {
                    return groupChildren.add(anEdit);
                }

                @Override
                public boolean canUndo() {
                    return !groupChildren.isEmpty() && super.canUndo();
                }
            };
            swingManager.addEdit(groupEdit);
            groupActiveField.setBoolean(swingManager, true);

            final HistorySnapshot emptyGroupSnap = provider.swingSnapshot(swingManager, swingResolver);
            assertFalse(emptyGroupSnap.canUndo());
            assertFalse(emptyGroupSnap.canRedo());
            assertEquals(2, emptyGroupSnap.entries().size());
            assertEquals(1, emptyGroupSnap.position(), "empty group must stop cursor at existing undoable prefix");

            // Add a child edit to the open group -> groupEdit.canUndo() becomes true
            groupEdit.addEdit(new AbstractUndoableEdit() {});
            final HistorySnapshot populatedGroupSnap = provider.swingSnapshot(swingManager, swingResolver);
            assertFalse(populatedGroupSnap.canUndo());
            assertEquals(2, populatedGroupSnap.position(), "populated open group must advance cursor to 2");

            // Commit group (a = false) -> canUndo restored and cursor remains 2
            groupActiveField.setBoolean(swingManager, false);
            final HistorySnapshot committedSnap = provider.swingSnapshot(swingManager, swingResolver);
            assertTrue(committedSnap.canUndo());
            assertEquals(2, committedSnap.position());
        } finally {
            if (prevDir == null) {
                System.clearProperty("turboism.test.verificationDir");
            } else {
                System.setProperty("turboism.test.verificationDir", prevDir);
            }
        }
    }

    @Test
    void rejectsStaleAndInvalidRequestsBeforeCallingTheHost() {
        final Manager manager = managerAt(3);
        Host.document = new Document(manager);
        final EditorHistorySnapshotProvider provider =
                new EditorHistorySnapshotProvider(() -> Optional.of(resolver()), () -> 9);
        final HistorySnapshot before = provider.snapshot();

        assertEquals(
                HistoryMoveResult.Outcome.REJECTED_STALE,
                provider.moveTo(9, before.revision() + 1, 1).outcome());
        assertEquals(
                HistoryMoveResult.Outcome.INVALID_POSITION,
                provider.moveTo(9, before.revision(), 4).outcome());
        assertEquals(3, manager.position);
        assertEquals(0, manager.moveCalls);
    }

    @Test
    void unchangedHistoryReusesTheDecodedDetailWithoutDecodingAgain() {
        final Manager manager = new Manager();
        final GroupEntry settled = groupedEntry("Settled edit");
        final GroupEntry tip = groupedEntry("Open edit");
        manager.entries.add(settled);
        manager.entries.add(tip);
        manager.position = 2;
        Host.document = new Document(manager);
        final VerifiedMemberResolver resolver = groupDecodingResolver();
        final EditorHistorySnapshotProvider provider =
                new EditorHistorySnapshotProvider(() -> Optional.of(resolver), () -> 3);

        final HistorySnapshot first = provider.snapshot();
        assertEquals(HistoryAction.DetailLevel.PARTIAL, first.entries().get(0).detailLevel());
        assertEquals(1, settled.decodeReads(), "the first projection decodes the entry");
        assertEquals(1, provider.memoizedDetailCount(), "only the entry below the tip is memoized");

        final long projectsBeforeSecond = provider.nativeProjectCount();
        final HistorySnapshot same = provider.snapshot();

        assertSame(first, same, "unchanged history reuses its immutable projection");
        assertEquals(projectsBeforeSecond, provider.nativeProjectCount(), "clean fast path skips full projection");
        assertEquals(1, settled.decodeReads(), "an unchanged entry below the tip is not decoded again");
        assertEquals(1, settled.labelReads(), "clean fast path does not re-read settled labels");
        assertEquals(1, tip.decodeReads(), "clean fast path does not re-decode an unchanged tip");
        assertEquals(3, same.generation());
        assertEquals(1, same.revision());
    }

    @Test
    void aGroupThatIsStillReceivingChildrenIsDecodedAgain() {
        final Manager manager = new Manager();
        final GroupEntry openTip = groupedEntry("Open edit");
        manager.entries.add(groupedEntry("Settled edit"));
        manager.entries.add(openTip);
        manager.position = 2;
        Host.document = new Document(manager);
        final VerifiedMemberResolver resolver = groupDecodingResolver();
        final EditorHistorySnapshotProvider provider =
                new EditorHistorySnapshotProvider(() -> Optional.of(resolver), () -> 3);
        final HistorySnapshot first = provider.snapshot();
        assertEquals(1, openTip.decodeReads());

        openTip.children.add(new Entry("Later child", true));
        final HistorySnapshot grown = provider.snapshot();

        assertEquals(2, openTip.decodeReads(), "an open tip group that grew after the projection is decoded again");
        assertEquals(
                2,
                grown.entries().get(1).detail().group().orElseThrow().children().size());
        assertEquals(first.revision() + 1, grown.revision());
    }

    @Test
    void aRenamedEntryDropsItsMemoizedDetail() {
        final Manager manager = new Manager();
        final GroupEntry tip = groupedEntry("Before");
        manager.entries.add(groupedEntry("Settled edit"));
        manager.entries.add(tip);
        manager.position = 2;
        Host.document = new Document(manager);
        final VerifiedMemberResolver resolver = groupDecodingResolver();
        final EditorHistorySnapshotProvider provider =
                new EditorHistorySnapshotProvider(() -> Optional.of(resolver), () -> 3);
        final HistorySnapshot before = provider.snapshot();
        assertEquals("Before", before.entries().get(1).detail().summary());

        ((Entry) tip).label = "After";
        final HistorySnapshot renamed = provider.snapshot();
        assertEquals("After", renamed.entries().get(1).label());
        assertEquals("After", renamed.entries().get(1).detail().summary(), "the detail follows the renamed entry");
        assertEquals(2, tip.decodeReads(), "a renamed entry is decoded again");
        assertEquals(before.revision() + 1, renamed.revision());
    }

    @Test
    void metadataRegisteredAfterTheProjectionReplacesTheMemoizedDetail() {
        final Manager manager = new Manager();
        final GroupEntry settled = groupedEntry("Grouped edit");
        manager.entries.add(settled);
        manager.entries.add(groupedEntry("Open edit"));
        manager.position = 2;
        Host.document = new Document(manager);
        final VerifiedMemberResolver resolver = groupDecodingResolver();
        final EditorHistorySnapshotProvider provider =
                new EditorHistorySnapshotProvider(() -> Optional.of(resolver), () -> 3);
        final HistorySnapshot decoded = provider.snapshot();

        EditorHistoryMetadataRegistry.registerDetail(
                settled,
                HistoryEntryDetail.labelOnly(
                        "Captured semantic summary", HistoryOrigin.hostUnattributed(), "history.detail.captured"));
        final HistorySnapshot captured = provider.snapshot();

        assertEquals(
                "Captured semantic summary", captured.entries().get(0).detail().summary());
        assertEquals(
                decoded.entries().get(0).entryId(), captured.entries().get(0).entryId());
        assertEquals(decoded.revision() + 1, captured.revision());
    }

    @Test
    void appendingEntriesDecodesOnlyTheNewOnes() {
        final Manager manager = new Manager();
        final GroupEntry first = groupedEntry("First");
        final GroupEntry second = groupedEntry("Second");
        final GroupEntry third = groupedEntry("Third");
        manager.entries.add(first);
        manager.entries.add(second);
        manager.entries.add(third);
        manager.position = 3;
        Host.document = new Document(manager);
        final VerifiedMemberResolver resolver = groupDecodingResolver();
        final EditorHistorySnapshotProvider provider =
                new EditorHistorySnapshotProvider(() -> Optional.of(resolver), () -> 4);
        provider.snapshot();
        assertEquals(1, first.decodeReads());
        assertEquals(1, second.decodeReads());

        final GroupEntry fourth = groupedEntry("Fourth");
        manager.entries.add(fourth);
        manager.position = 4;
        final HistorySnapshot appended = provider.snapshot();

        assertEquals(4, appended.entries().size());
        assertEquals(1, first.decodeReads(), "an append keeps the settled prefix memoized");
        assertEquals(1, second.decodeReads(), "an append keeps the settled prefix memoized");
        assertEquals(2, third.decodeReads(), "only the entry that stopped being the tip is decoded again");
        assertEquals(1, fourth.decodeReads(), "the new tip is decoded");
        assertEquals(2, appended.revision());

        final GroupEntry fifth = groupedEntry("Fifth");
        manager.entries.add(fifth);
        manager.position = 5;
        final HistorySnapshot appendedAgain = provider.snapshot();

        assertEquals(1, first.decodeReads());
        assertEquals(1, second.decodeReads());
        assertEquals(2, third.decodeReads(), "the previous tip is memoized once it is settled");
        assertEquals(2, fourth.decodeReads());
        assertEquals(1, fifth.decodeReads());
        assertEquals(3, appendedAgain.revision());
    }

    @Test
    void aCursorMoveKeepsSettledMemosAndReprojectsTheTail() {
        final Manager manager = new Manager();
        final GroupEntry first = groupedEntry("First");
        final GroupEntry second = groupedEntry("Second");
        final GroupEntry third = groupedEntry("Third");
        final GroupEntry fourth = groupedEntry("Fourth");
        manager.entries.add(first);
        manager.entries.add(second);
        manager.entries.add(third);
        manager.entries.add(fourth);
        manager.position = 4;
        Host.document = new Document(manager);
        final VerifiedMemberResolver resolver = groupDecodingResolver();
        final EditorHistorySnapshotProvider provider =
                new EditorHistorySnapshotProvider(() -> Optional.of(resolver), () -> 4);
        final HistorySnapshot applied = provider.snapshot();
        assertEquals(1, first.decodeReads());

        manager.position = 2;
        final HistorySnapshot undone = provider.snapshot();

        assertEquals(2, undone.position());
        assertEquals(applied.revision() + 1, undone.revision());
        assertEquals(1, first.decodeReads(), "the entry below the new cursor keeps its memo");
        assertEquals(2, second.decodeReads(), "the entry under the cursor is projected again");
        assertEquals(2, third.decodeReads(), "the redo tail is projected again");
    }

    @Test
    void aTruncatedRedoTailIsPruned() {
        final Manager manager = new Manager();
        final GroupEntry first = groupedEntry("First");
        final GroupEntry second = groupedEntry("Second");
        final GroupEntry third = groupedEntry("Third");
        manager.entries.add(first);
        manager.entries.add(second);
        manager.entries.add(third);
        manager.position = 3;
        Host.document = new Document(manager);
        final VerifiedMemberResolver resolver = groupDecodingResolver();
        final EditorHistorySnapshotProvider provider =
                new EditorHistorySnapshotProvider(() -> Optional.of(resolver), () -> 4);
        provider.snapshot();
        assertEquals(2, provider.memoizedDetailCount());

        manager.entries.subList(1, manager.entries.size()).clear();
        manager.entries.add(groupedEntry("After undo"));
        manager.position = 2;
        final HistorySnapshot truncated = provider.snapshot();

        assertEquals(2, truncated.entries().size());
        assertEquals(1, first.decodeReads(), "the surviving settled entry keeps its memo");
        assertEquals(1, provider.memoizedDetailCount(), "the memos of the dropped redo tail are pruned");
    }

    @Test
    void generationRevisionAndBindingTrackEveryChangeWithMemoizedDetails() {
        final Manager manager = new Manager();
        final GroupEntry first = groupedEntry("First");
        manager.entries.add(first);
        manager.entries.add(groupedEntry("Second"));
        manager.position = 2;
        Host.document = new Document(manager);
        final AtomicLong generation = new AtomicLong(5);
        final VerifiedMemberResolver resolver = groupDecodingResolver();
        final EditorHistorySnapshotProvider provider =
                new EditorHistorySnapshotProvider(() -> Optional.of(resolver), generation::get);

        final HistorySnapshot initial = provider.snapshot();
        assertEquals(5, initial.generation());
        assertEquals(1, initial.revision());
        assertSame(initial, provider.snapshot());
        assertEquals(1, provider.snapshot().revision());
        assertEquals(1, first.decodeReads());

        manager.position = 0;
        final HistorySnapshot undone = provider.snapshot();
        assertEquals(5, undone.generation());
        assertEquals(2, undone.revision());
        assertEquals(0, undone.position());
        assertFalse(undone.canUndo());
        assertEquals(2, first.decodeReads(), "a fully undone history has no settled entry to reuse");

        final GroupEntry appended = groupedEntry("Third");
        manager.entries.add(appended);
        manager.position = 3;
        final HistorySnapshot grown = provider.snapshot();
        assertEquals(3, grown.revision());
        assertEquals(3, grown.entries().size());
        assertEquals(1, appended.decodeReads());
        assertEquals(3, first.decodeReads());

        Host.document = new Document(manager);
        final HistorySnapshot rebound = provider.snapshot();
        assertEquals(4, rebound.revision());
        assertNotEquals(grown.documentBindingId(), rebound.documentBindingId());
        assertEquals(grown.managerBindingId(), rebound.managerBindingId());
        assertEquals(4, first.decodeReads(), "a document switch drops every memoized detail");

        generation.set(6);
        final HistorySnapshot next = provider.snapshot();
        assertEquals(6, next.generation());
        assertEquals(1, next.revision(), "a new generation restarts the revision sequence");
        assertEquals(5, first.decodeReads());
    }

    @Test
    void standaloneNativeSnapshotUsesIsolatedPerManagerMemoWithoutClobberingPrimaryCache() {
        final Manager primaryManager = new Manager();
        final GroupEntry primaryFirst = groupedEntry("Primary 1");
        final GroupEntry primarySecond = groupedEntry("Primary 2");
        final GroupEntry primaryThird = groupedEntry("Primary 3");
        primaryManager.entries.add(primaryFirst);
        primaryManager.entries.add(primarySecond);
        primaryManager.entries.add(primaryThird);
        primaryManager.position = 3;
        Host.document = new Document(primaryManager);

        final Manager standaloneManager = new Manager();
        final GroupEntry subFirst = groupedEntry("Sub 1");
        final GroupEntry subSecond = groupedEntry("Sub 2");
        final GroupEntry subThird = groupedEntry("Sub 3");
        standaloneManager.entries.add(subFirst);
        standaloneManager.entries.add(subSecond);
        standaloneManager.entries.add(subThird);
        standaloneManager.position = 3;

        final VerifiedMemberResolver resolver = groupDecodingResolver();
        final EditorHistorySnapshotProvider provider =
                new EditorHistorySnapshotProvider(() -> Optional.of(resolver), () -> 4);

        // Prime primary document cache
        provider.snapshot();
        assertEquals(2, provider.memoizedDetailCount());
        assertEquals(1, primaryFirst.decodeReads());
        assertEquals(1, primarySecond.decodeReads());

        // First explicit standalone snapshot decodes all 3 and memoizes settled prefix (indices 0, 1)
        final HistorySnapshot subSnap1 = provider.standaloneNativeSnapshot(standaloneManager, resolver);
        assertEquals(HistorySnapshot.Availability.AVAILABLE, subSnap1.availability());
        assertEquals(1L, provider.standaloneNativeProjectCount());
        assertEquals(1, subFirst.decodeReads());
        assertEquals(1, subSecond.decodeReads());
        assertEquals(1, subThird.decodeReads());

        // Unchanged explicit read hits clean cache without re-projecting
        final HistorySnapshot subSnap2 = provider.standaloneNativeSnapshot(standaloneManager, resolver);
        assertSame(subSnap1, subSnap2);
        assertEquals(1L, provider.standaloneNativeProjectCount());

        // Append a 4th entry and observe via lightweight push path -> zero projection during push
        final GroupEntry subFourth = groupedEntry("Sub 4");
        standaloneManager.entries.add(subFourth);
        standaloneManager.position = 4;
        provider.observeStandaloneNative(
                standaloneManager, resolver, dev.turboism.sdk.cubism.event.HistoryLifecycleEvent.Kind.RECORD);
        assertEquals(1L, provider.standaloneNativeProjectCount());

        // Explicit snapshot reuses isolated settled memos for indices 0 and 1
        final HistorySnapshot subSnap3 = provider.standaloneNativeSnapshot(standaloneManager, resolver);
        assertEquals(2L, provider.standaloneNativeProjectCount());
        assertEquals(subSnap1.revision() + 1, subSnap3.revision());
        assertEquals(1, subFirst.decodeReads(), "settled standalone entry must hit per-manager memo");
        assertEquals(1, subSecond.decodeReads(), "settled standalone entry must hit per-manager memo");
        assertEquals(2, subThird.decodeReads(), "previous tip is decoded once as it becomes settled");
        assertEquals(1, subFourth.decodeReads(), "new tip is decoded fresh");

        // Primary document memo must remain completely intact
        provider.snapshot();
        assertEquals(2, provider.memoizedDetailCount());
        assertEquals(1, primaryFirst.decodeReads(), "standalone projection must not clobber primary memo");
        assertEquals(1, primarySecond.decodeReads(), "standalone projection must not clobber primary memo");
    }

    @Test
    void settledSwingCompoundEditsSkipReflectionCheckWhileActiveGroupDetectsGrowth() {
        final VerifiedMemberResolver swingResolver = TestVerifiedResolvers.create(
                "5.3.05",
                EditorSwingHistorySliceLoader.ADAPTER_SLICE_ID,
                Set.of(EditorSwingHistorySliceLoader.CAPABILITY_SWING_INGRESS),
                List.of(
                        StaticSelector.classSelector(
                                EditorSwingHistorySliceLoader.MANAGER_CLASS_ALIAS,
                                internal(CountingCompoundManager.class)),
                        method(
                                EditorSwingHistorySliceLoader.MANAGER_EDITS_ALIAS,
                                CountingCompoundManager.class,
                                "hostEdits",
                                "()Ljava/util/List;"),
                        method(
                                EditorSwingHistorySliceLoader.MANAGER_CAN_UNDO_ALIAS,
                                CountingCompoundManager.class,
                                "canUndo",
                                "()Z"),
                        method(
                                EditorSwingHistorySliceLoader.MANAGER_CAN_REDO_ALIAS,
                                CountingCompoundManager.class,
                                "canRedo",
                                "()Z"),
                        StaticSelector.field(
                                EditorSwingHistorySliceLoader.MANAGER_GROUP_ACTIVE_ALIAS,
                                internal(CountingCompoundManager.class),
                                "groupActive",
                                "Z",
                                StaticSelector.ACCESS_PUBLIC)),
                CountingCompoundManager.class.getClassLoader());

        final CountingCompoundManager rootManager = new CountingCompoundManager();
        final CountingCompoundManager settledCompound = new CountingCompoundManager();
        settledCompound.addEdit(new AbstractUndoableEdit() {});
        final CountingCompoundManager openCompound = new CountingCompoundManager();
        openCompound.addEdit(new AbstractUndoableEdit() {});

        final HistoryEntryDetail childDetail = HistoryEntryDetail.labelOnly("SWING.UNKNOWN");
        final HistoryEntryDetail settledGroupDetail = new HistoryEntryDetail(
                "SWING.MANAGER",
                HistoryAction.DetailLevel.PARTIAL,
                HistoryOrigin.hostUnattributed(),
                List.of(),
                List.of(),
                Optional.of(new HistoryGroup(Optional.empty(), 1, List.of(childDetail), false)),
                Optional.of("history.swing.compound-partial"));
        final HistoryEntryDetail openGroupDetail = new HistoryEntryDetail(
                "SWING.MANAGER",
                HistoryAction.DetailLevel.PARTIAL,
                HistoryOrigin.hostUnattributed(),
                List.of(),
                List.of(),
                Optional.of(new HistoryGroup(Optional.empty(), 1, List.of(childDetail), false)),
                Optional.of("history.swing.compound-partial"));
        EditorHistoryMetadataRegistry.registerObservedSwing(
                settledCompound,
                new SwingUndoDecoderRegistry.SwingDecodeResult(
                        "SWING.MANAGER", true, "SWING.MANAGER", settledGroupDetail, true));
        EditorHistoryMetadataRegistry.registerObservedSwing(
                openCompound,
                new SwingUndoDecoderRegistry.SwingDecodeResult(
                        "SWING.MANAGER", true, "SWING.MANAGER", openGroupDetail, true));

        rootManager.addEdit(settledCompound);
        rootManager.addEdit(openCompound);

        final EditorHistorySnapshotProvider provider = new EditorHistorySnapshotProvider(Optional::empty, () -> 12L);
        final HistorySnapshot first = provider.swingSnapshot(rootManager, swingResolver);
        assertEquals(2, first.entries().size());
        assertEquals(2, first.position());
        assertEquals(
                0,
                settledCompound.editsReads.get(),
                "settled compound edit (index 0 < position - 1) must not trigger MANAGER_EDITS_ALIAS reflection");
        assertEquals(
                1,
                openCompound.editsReads.get(),
                "tip compound edit (index 1 == position - 1) must still check for child growth");

        // Add a 3rd edit so both index 0 and index 1 are settled; mark dirty and re-project
        rootManager.addEdit(new AbstractUndoableEdit() {});
        provider.observeSwing(
                rootManager, swingResolver, dev.turboism.sdk.cubism.event.HistoryLifecycleEvent.Kind.RECORD);
        final HistorySnapshot second = provider.swingSnapshot(rootManager, swingResolver);
        assertEquals(3, second.entries().size());
        assertEquals(0, settledCompound.editsReads.get(), "settled compound at index 0 must still skip reflection");
        assertEquals(1, openCompound.editsReads.get(), "newly settled compound at index 1 must now skip reflection");

        // During an active group transaction (groupActive == true), child growth MUST still be detected
        rootManager.groupActive = true;
        openCompound.addEdit(new AbstractUndoableEdit() {});
        final long decodesBeforeGroupGrowth = provider.swingDecodeCount();
        provider.swingSnapshot(rootManager, swingResolver);
        assertTrue(
                openCompound.editsReads.get() > 1,
                "active group transaction must inspect compound edits for dynamic child growth");
        assertTrue(
                provider.swingDecodeCount() > decodesBeforeGroupGrowth,
                "growing compound edit during active group must invalidate cached decode and re-decode");
    }

    @Test
    void groupUndoWithNoChangeChildrenHitsObservedDetailAndMemoUntilNativeCountGrows() {
        final VerifiedMemberResolver resolver = groupDecodingWithNoChangeResolver();
        final NativeHistoryDecoderRegistry decoders = new NativeHistoryDecoderRegistry();

        // 1) Commit-time observedDetail with filtered NO_CHANGE child must be reused until native count grows
        final GroupEntry observedGroup = new GroupEntry("Move with no-op");
        observedGroup.children.add(new Entry("Real child", true));
        observedGroup.children.add(new NoChangeEntry("CustomEmptyUndo"));
        final NativeHistoryDecodeResult commitDecode = decoders.decode(resolver, observedGroup, "Move with no-op");
        assertEquals(OptionalInt.of(2), commitDecode.observedNativeGroupCount());
        assertEquals(
                1, commitDecode.detail().orElseThrow().group().orElseThrow().observedChildCount());
        final HistoryEntryDetail commitObservedDetail = new HistoryEntryDetail(
                "Commit-time enriched summary",
                commitDecode.detail().orElseThrow().detailLevel(),
                HistoryOrigin.hostUnattributed(),
                List.of(),
                List.of(),
                commitDecode.detail().orElseThrow().group(),
                commitDecode.detail().orElseThrow().degradationCode());
        EditorHistoryMetadataRegistry.registerObserved(
                observedGroup, commitObservedDetail, commitDecode.observedNativeGroupCount());

        final Manager manager = new Manager();
        manager.entries.add(observedGroup);
        manager.position = 1;
        Host.document = new Document(manager);
        final EditorHistorySnapshotProvider provider =
                new EditorHistorySnapshotProvider(() -> Optional.of(resolver), () -> 15L);

        final int readsBeforeObservedProjection = observedGroup.decodeReads();
        final HistorySnapshot first = provider.snapshot();
        assertEquals(
                "Commit-time enriched summary",
                first.entries().get(0).detail().summary(),
                "commit-time observed detail must be reused when native group count matches observedNativeGroupCount");
        assertEquals(
                readsBeforeObservedProjection,
                observedGroup.decodeReads(),
                "reusing commit-time observed detail must not re-decode the group");

        // Growing the native group beyond observedNativeGroupCount must invalidate and re-decode
        observedGroup.children.add(new Entry("Appended child", true));
        final HistorySnapshot afterGrowth = provider.snapshot();
        assertEquals("Move with no-op", afterGrowth.entries().get(0).detail().summary());
        assertEquals(
                2, afterGrowth.entries().get(0).detail().group().orElseThrow().observedChildCount());
        assertEquals(readsBeforeObservedProjection + 1, observedGroup.decodeReads());

        // 2) Settled GroupUndo without commit-time observedDetail must hit DecodedDetailMemo across projections
        final GroupEntry memoGroup = new GroupEntry("Settled group with no-op");
        memoGroup.children.add(new Entry("Real child", true));
        memoGroup.children.add(new NoChangeEntry("CustomEmptyUndo"));
        final Entry tipEntry = new Entry("Tip", true);
        final Manager memoManager = new Manager();
        memoManager.entries.add(memoGroup);
        memoManager.entries.add(tipEntry);
        memoManager.position = 2;
        Host.document = new Document(memoManager);

        final HistorySnapshot memoFirst = provider.snapshot();
        assertEquals(
                1, memoFirst.entries().get(0).detail().group().orElseThrow().observedChildCount());
        assertEquals(1, memoGroup.decodeReads());

        // Trigger a fresh projection by renaming the tip; settled memoGroup must hit DecodedDetailMemo
        tipEntry.label = "Tip renamed";
        final HistorySnapshot memoSecond = provider.snapshot();
        assertEquals(
                1, memoSecond.entries().get(0).detail().group().orElseThrow().observedChildCount());
        assertEquals(
                1,
                memoGroup.decodeReads(),
                "settled GroupUndo with NO_CHANGE children must hit DecodedDetailMemo instead of re-decoding");

        // When cursor moves back so memoGroup becomes the undo tip again, growing children re-decodes
        memoManager.position = 1;
        memoGroup.children.add(new Entry("Later child", true));
        final HistorySnapshot memoGrown = provider.snapshot();
        assertEquals(
                2, memoGrown.entries().get(0).detail().group().orElseThrow().observedChildCount());
        assertEquals(2, memoGroup.decodeReads());
    }

    @Test
    void initiallyEmptyCompoundEditInvalidatesStaleTier1CacheWhenChildrenAreAppended() {
        final VerifiedMemberResolver swingResolver = TestVerifiedResolvers.create(
                "5.3.02",
                EditorSwingHistorySliceLoader.ADAPTER_SLICE_ID,
                Set.of(
                        EditorSwingHistorySliceLoader.CAPABILITY_SWING_INGRESS,
                        EditorSwingHistorySliceLoader.CAPABILITY_SWING_SEMANTIC_READ),
                List.of(
                        StaticSelector.classSelector(
                                EditorSwingHistorySliceLoader.MANAGER_CLASS_ALIAS,
                                internal(CountingCompoundManager.class)),
                        method(
                                EditorSwingHistorySliceLoader.MANAGER_EDITS_ALIAS,
                                CountingCompoundManager.class,
                                "hostEdits",
                                "()Ljava/util/List;"),
                        method(
                                EditorSwingHistorySliceLoader.MANAGER_CAN_UNDO_ALIAS,
                                CountingCompoundManager.class,
                                "canUndo",
                                "()Z"),
                        method(
                                EditorSwingHistorySliceLoader.MANAGER_CAN_REDO_ALIAS,
                                CountingCompoundManager.class,
                                "canRedo",
                                "()Z"),
                        StaticSelector.field(
                                EditorSwingHistorySliceLoader.MANAGER_GROUP_ACTIVE_ALIAS,
                                internal(CountingCompoundManager.class),
                                "groupActive",
                                "Z",
                                StaticSelector.ACCESS_PUBLIC),
                        StaticSelector.classSelector(
                                EditorSwingHistorySliceLoader.COMPOUND_EDIT_CLASS_ALIAS,
                                internal(TestCompoundEdit.class)),
                        StaticSelector.field(
                                EditorSwingHistorySliceLoader.COMPOUND_EDIT_EDITS_FIELD_ALIAS,
                                internal(TestCompoundEdit.class),
                                "edits",
                                "Ljava/util/List;",
                                StaticSelector.ACCESS_PUBLIC)),
                TestCompoundEdit.class.getClassLoader());

        final SwingUndoDecoderRegistry decoders = new SwingUndoDecoderRegistry();
        final CountingCompoundManager rootManager = new CountingCompoundManager();

        // 1) Unsettled initially-empty CompoundEdit cached via registerObservedSwing as Tier-1
        final TestCompoundEdit unsettledCompound = new TestCompoundEdit();
        final SwingUndoDecoderRegistry.SwingDecodeResult initialUnsettled =
                decoders.decode(swingResolver, unsettledCompound);
        assertTrue(initialUnsettled.detail().group().isEmpty());
        assertEquals(
                "history.swing.tier1-projected",
                initialUnsettled.detail().degradationCode().orElseThrow());
        EditorHistoryMetadataRegistry.registerObservedSwing(unsettledCompound, initialUnsettled);
        rootManager.addEdit(unsettledCompound);

        final EditorHistorySnapshotProvider provider = new EditorHistorySnapshotProvider(Optional::empty, () -> 16L);
        final HistorySnapshot whileEmpty = provider.swingSnapshot(rootManager, swingResolver);
        assertEquals(0L, provider.swingDecodeCount(), "empty CompoundEdit must reuse cached Tier-1 while still empty");
        assertTrue(whileEmpty.entries().get(0).detail().group().isEmpty());

        // Append child edit to the unsettled CompoundEdit -> must invalidate Tier-1 cache and project group
        unsettledCompound.edits.add(new AbstractUndoableEdit() {});
        provider.observeSwing(
                rootManager, swingResolver, dev.turboism.sdk.cubism.event.HistoryLifecycleEvent.Kind.RECORD);
        final HistorySnapshot afterUnsettledAppend = provider.swingSnapshot(rootManager, swingResolver);
        assertEquals(1L, provider.swingDecodeCount());
        final HistoryGroup unsettledGroup =
                afterUnsettledAppend.entries().get(0).detail().group().orElseThrow();
        assertEquals(1, unsettledGroup.observedChildCount());
        assertEquals(1, unsettledGroup.children().size());

        // 2) Settled initially-empty CompoundEdit cached via registerObservedSwing as Tier-1
        final TestCompoundEdit settledCompound = new TestCompoundEdit();
        final SwingUndoDecoderRegistry.SwingDecodeResult initialSettled =
                decoders.decode(swingResolver, settledCompound);
        assertTrue(initialSettled.detail().group().isEmpty());
        EditorHistoryMetadataRegistry.registerObservedSwing(settledCompound, initialSettled);
        rootManager.addEdit(settledCompound);
        rootManager.addEdit(new AbstractUndoableEdit() {}); // makes settledCompound settled (index 1 < position - 1)
        provider.observeSwing(
                rootManager, swingResolver, dev.turboism.sdk.cubism.event.HistoryLifecycleEvent.Kind.RECORD);
        final HistorySnapshot beforeSettledAppend = provider.swingSnapshot(rootManager, swingResolver);
        assertEquals(3, beforeSettledAppend.entries().size());
        assertTrue(beforeSettledAppend.entries().get(1).detail().group().isEmpty());

        // Append child edit to the settled CompoundEdit -> must still invalidate stale Tier-1 cache
        settledCompound.edits.add(new AbstractUndoableEdit() {});
        provider.observeSwing(
                rootManager, swingResolver, dev.turboism.sdk.cubism.event.HistoryLifecycleEvent.Kind.RECORD);
        final long decodesBeforeSettledRefresh = provider.swingDecodeCount();
        final HistorySnapshot afterSettledAppend = provider.swingSnapshot(rootManager, swingResolver);
        assertEquals(decodesBeforeSettledRefresh + 1L, provider.swingDecodeCount());
        final HistoryGroup settledGroup =
                afterSettledAppend.entries().get(1).detail().group().orElseThrow();
        assertEquals(1, settledGroup.observedChildCount());
        assertEquals(1, settledGroup.children().size());
        assertEquals(
                afterSettledAppend.entries().get(1).detail(),
                EditorHistoryMetadataRegistry.observed(settledCompound).orElseThrow());
    }

    @Test
    void lightweightPushObservationsStayConstantTimeWithoutFullStackProjectionAcrossDepths() {
        final VerifiedMemberResolver nativeResolver = groupDecodingResolver();
        final EditorHistorySnapshotProvider provider =
                new EditorHistorySnapshotProvider(() -> Optional.of(nativeResolver), () -> 9L);

        // 1) Pure push observation for 1000 standalone native edits must never traverse entries or project snapshots
        final Manager standalone = new Manager();
        final List<GroupEntry> entries1000 = new ArrayList<>(1000);
        for (int i = 0; i < 1000; i++) {
            final GroupEntry entry = groupedEntry("Edit " + i);
            entries1000.add(entry);
            standalone.entries.add(entry);
            standalone.position = standalone.entries.size();
            provider.observeStandaloneNative(
                    standalone, nativeResolver, dev.turboism.sdk.cubism.event.HistoryLifecycleEvent.Kind.RECORD);
        }
        assertEquals(1000L, provider.standaloneNativeObservationCount());
        assertEquals(0L, provider.standaloneNativeProjectCount());
        for (final GroupEntry entry : entries1000) {
            assertEquals(0, entry.labelReads(), "push observation must never read entry labels");
            assertEquals(0, entry.decodeReads(), "push observation must never decode entries");
        }

        // 2) Benchmark N = 100 vs N = 2000 for standalone native push observation (O(1) constant-time check)
        final Manager shallow = new Manager();
        for (int i = 0; i < 100; i++) {
            shallow.entries.add(groupedEntry("Shallow " + i));
        }
        shallow.position = 100;

        final Manager deep = new Manager();
        for (int i = 0; i < 2000; i++) {
            deep.entries.add(groupedEntry("Deep " + i));
        }
        deep.position = 2000;

        // Warm up JIT
        for (int i = 0; i < 200; i++) {
            provider.observeStandaloneNative(
                    shallow, nativeResolver, dev.turboism.sdk.cubism.event.HistoryLifecycleEvent.Kind.RECORD);
            provider.observeStandaloneNative(
                    deep, nativeResolver, dev.turboism.sdk.cubism.event.HistoryLifecycleEvent.Kind.RECORD);
        }

        final int iterations = 1000;
        final long startShallow = System.nanoTime();
        for (int i = 0; i < iterations; i++) {
            provider.observeStandaloneNative(
                    shallow, nativeResolver, dev.turboism.sdk.cubism.event.HistoryLifecycleEvent.Kind.RECORD);
        }
        final long shallowNanos = System.nanoTime() - startShallow;

        final long startDeep = System.nanoTime();
        for (int i = 0; i < iterations; i++) {
            provider.observeStandaloneNative(
                    deep, nativeResolver, dev.turboism.sdk.cubism.event.HistoryLifecycleEvent.Kind.RECORD);
        }
        final long deepNanos = System.nanoTime() - startDeep;

        assertEquals(0L, provider.standaloneNativeProjectCount());
        assertEquals(0, deep.entries.get(0).labelReads());
        assertEquals(0, deep.entries.get(1999).labelReads());
        // With O(N) projection, 2000 entries vs 100 entries would be ~20x slower; O(1) stays within a tight bound.
        assertTrue(
                deepNanos < Math.max(shallowNanos * 6L, 50_000_000L),
                "Expected O(1) standalone push observation (shallow=" + shallowNanos + "ns, deep=" + deepNanos + "ns)");
    }

    private static GroupEntry groupedEntry(final String label) {
        final GroupEntry entry = new GroupEntry(label);
        entry.children.add(new Entry("Unknown child", true));
        return entry;
    }

    private static Manager managerAt(final int position) {
        final Manager manager = new Manager();
        manager.entries.add(new Entry("First", true));
        manager.entries.add(new Entry("Second", true));
        manager.entries.add(new Entry("Third", true));
        manager.position = position;
        return manager;
    }

    @Test
    void mergesTrailingNativeEntriesIntoOneUndoGroup() {
        final Manager manager = new Manager();
        manager.entries.add(new Entry("Before", true));
        manager.position = 1;
        Host.document = new Document(manager);
        final EditorHistorySnapshotProvider provider =
                new EditorHistorySnapshotProvider(() -> Optional.of(mergeResolver()), () -> 9);
        final HistorySnapshot before = provider.snapshot();
        manager.entries.add(new Entry("Paste", true));
        manager.entries.add(new Entry("Placement", true));
        manager.position = 3;

        assertTrue(provider.mergeEntriesSince(before, "Turboism: Paste in Place"));

        assertEquals(2, manager.entries.size());
        assertEquals(2, manager.position);
        final MergeGroup group = (MergeGroup) manager.entries.get(1);
        assertEquals("Turboism: Paste in Place", group.presentationName());
        assertEquals(2, group.children().size());
    }

    @Test
    void mergeEntriesSinceCompensatesWhenHostPrunesTrailingInsignificantEntries() {
        final Manager manager = new Manager();
        manager.entries.add(new Entry("Select A", false));
        manager.entries.add(new Entry("Select B", false));
        manager.entries.add(new Entry("Select C", false));
        manager.entries.add(new Entry("Select D", false));
        manager.position = 4;
        Host.document = new Document(manager);

        final EditorHistorySnapshotProvider provider =
                new EditorHistorySnapshotProvider(() -> Optional.of(mergeResolver()), () -> 11);
        final HistorySnapshot before = provider.snapshot();
        assertEquals(4, before.position());

        manager.addEditEntry(new Entry("Paste", true));
        manager.addEditEntry(new Entry("Reparent", true));
        manager.addEditEntry(new Entry("Delete TemporaryDeformer", true));
        assertEquals(3, manager.position);

        assertTrue(provider.mergeEntriesSince(before, "Turboism: Paste to Targets"));

        assertEquals(1, manager.entries.size());
        assertEquals(1, manager.position);
        final MergeGroup group = (MergeGroup) manager.entries.get(0);
        assertEquals("Turboism: Paste to Targets", group.presentationName());
        assertEquals(3, group.children().size());
    }

    private static VerifiedMemberResolver mergeResolver() {
        return TestVerifiedResolvers.create(
                "5.3.02",
                "adapter.editor-model.readwrite",
                Set.of("cubism.editor-model.read", "cubism.editor-history.read", "cubism.editor-history.move"),
                List.of(
                        StaticSelector.classSelector("cubism.editor-model.app-controller.class", internal(Host.class)),
                        StaticSelector.staticMethod(
                                "cubism.editor-model.app-controller.instance",
                                internal(Host.class),
                                "instance",
                                desc(Host.class),
                                StaticSelector.ACCESS_PUBLIC | StaticSelector.ACCESS_STATIC),
                        method(
                                "cubism.editor-model.app-controller.current-document",
                                Host.class,
                                "currentDocument",
                                desc(Document.class)),
                        StaticSelector.classSelector(
                                "cubism.editor-model.modeling-document.class", internal(Document.class)),
                        method(
                                "cubism.editor-history.document.undo-manager",
                                Document.class,
                                "undoManager",
                                desc(Manager.class)),
                        StaticSelector.classSelector("cubism.editor-history.manager.class", internal(Manager.class)),
                        method("cubism.editor-history.manager.entries", Manager.class, "entries", "()Ljava/util/List;"),
                        method("cubism.editor-history.manager.position", Manager.class, "position", "()I"),
                        method("cubism.editor-history.manager.set-position", Manager.class, "setCurrentPos", "(I)V"),
                        method("cubism.editor-history.manager.can-undo", Manager.class, "canUndo", "()Z"),
                        method("cubism.editor-history.manager.can-redo", Manager.class, "canRedo", "()Z"),
                        method(
                                "cubism.editor-history.manager.add-edit",
                                Manager.class,
                                "addEditEntry",
                                "(L" + internal(Entry.class) + ";)Z"),
                        StaticSelector.classSelector("cubism.editor-history.entry.class", internal(Entry.class)),
                        method(
                                "cubism.editor-history.entry.presentation-name",
                                Entry.class,
                                "presentationName",
                                "()Ljava/lang/String;"),
                        method("cubism.editor-history.entry.significant", Entry.class, "significant", "()Z"),
                        StaticSelector.constructor(
                                "cubism.editor-model.group-undo.create",
                                internal(MergeGroup.class),
                                "(Ljava/lang/String;)V",
                                StaticSelector.ACCESS_PUBLIC),
                        method(
                                "cubism.editor-model.undo.add",
                                MergeGroup.class,
                                "addUndo",
                                "(L" + internal(Entry.class) + ";Z)Z"),
                        StaticSelector.classSelector("cubism.editor-model.undo.class", internal(MergeGroup.class))),
                Host.class.getClassLoader());
    }

    @Test
    void exact5303RuntimeAuthorizationFailsClosedWithoutHistoryCapabilityOrSelectors() {
        final VerifiedMemberResolver resolver5303 = TestVerifiedResolvers.create(
                "5.3.03",
                "adapter.editor-model.readwrite",
                Set.of("cubism.editor-model.read", "cubism.editor-model.texture.read"),
                List.of(StaticSelector.classSelector("cubism.editor-model.app-controller.class", internal(Host.class))),
                Host.class.getClassLoader());
        final EditorHistorySnapshotProvider provider =
                new EditorHistorySnapshotProvider(() -> Optional.of(resolver5303), () -> 11);

        assertEquals(
                HistorySnapshot.Availability.UNAVAILABLE, provider.snapshot().availability());
        assertEquals(
                HistoryMoveResult.Outcome.UNAVAILABLE, provider.moveTo(11, 0, 0).outcome());
        assertTrue(ReviewedHostArtifacts.admitsFullRuntime("5.3.03"));
    }

    @Test
    void generationReplacementAndMissingDocumentFailClosed() {
        final AtomicLong generation = new AtomicLong(0);
        final EditorHistorySnapshotProvider provider =
                new EditorHistorySnapshotProvider(() -> Optional.of(resolver()), generation::get);

        assertEquals(
                HistorySnapshot.Availability.UNAVAILABLE, provider.snapshot().availability());
        generation.set(2);
        Host.document = null;
        assertEquals(
                HistorySnapshot.Availability.UNAVAILABLE, provider.snapshot().availability());
        assertEquals(
                HistoryMoveResult.Outcome.UNAVAILABLE, provider.moveTo(2, 0, 0).outcome());
        assertEquals(
                "history.move.unavailable",
                provider.moveTo(2, 0, 0).diagnosticId().orElseThrow());
    }

    private static VerifiedMemberResolver resolver() {
        return historyResolver(
                Set.of("cubism.editor-model.read", "cubism.editor-history.read", "cubism.editor-history.move"),
                List.of());
    }

    /** Admits the exact semantic-group family so a projection actually decodes a native entry. */
    private static VerifiedMemberResolver groupDecodingResolver() {
        return historyResolver(
                Set.of(
                        "cubism.editor-model.read",
                        "cubism.editor-history.read",
                        "cubism.editor-history.move",
                        "cubism.editor-history.semantic-read"),
                List.of(
                        StaticSelector.classSelector(
                                "cubism.editor-history.semantic.group.class", internal(GroupEntry.class)),
                        method(
                                "cubism.editor-history.semantic.group.edits",
                                GroupEntry.class,
                                "edits",
                                "()Ljava/util/List;")));
    }

    /** Admits semantic-group plus custom-empty-undo (NO_CHANGE) for native count cache tests. */
    private static VerifiedMemberResolver groupDecodingWithNoChangeResolver() {
        return historyResolver(
                Set.of(
                        "cubism.editor-model.read",
                        "cubism.editor-history.read",
                        "cubism.editor-history.move",
                        "cubism.editor-history.semantic-read"),
                List.of(
                        StaticSelector.classSelector(
                                "cubism.editor-history.semantic.group.class", internal(GroupEntry.class)),
                        method(
                                "cubism.editor-history.semantic.group.edits",
                                GroupEntry.class,
                                "edits",
                                "()Ljava/util/List;"),
                        StaticSelector.classSelector(
                                "cubism.editor-history.semantic.custom-empty-undo.class",
                                internal(NoChangeEntry.class)),
                        method(
                                "cubism.editor-history.semantic.custom-empty-undo.custom-id",
                                NoChangeEntry.class,
                                "customId",
                                "()Ljava/lang/String;")));
    }

    private static VerifiedMemberResolver historyResolver(
            final Set<String> capabilities, final List<StaticSelector> extraSelectors) {
        final ArrayList<StaticSelector> selectors = new ArrayList<>(List.of(
                StaticSelector.classSelector("cubism.editor-model.app-controller.class", internal(Host.class)),
                StaticSelector.staticMethod(
                        "cubism.editor-model.app-controller.instance",
                        internal(Host.class),
                        "instance",
                        desc(Host.class),
                        StaticSelector.ACCESS_PUBLIC | StaticSelector.ACCESS_STATIC),
                method(
                        "cubism.editor-model.app-controller.current-document",
                        Host.class,
                        "currentDocument",
                        desc(Document.class)),
                StaticSelector.classSelector("cubism.editor-model.modeling-document.class", internal(Document.class)),
                method(
                        "cubism.editor-history.document.undo-manager",
                        Document.class,
                        "undoManager",
                        desc(Manager.class)),
                StaticSelector.classSelector("cubism.editor-history.manager.class", internal(Manager.class)),
                method("cubism.editor-history.manager.entries", Manager.class, "entries", "()Ljava/util/List;"),
                method("cubism.editor-history.manager.position", Manager.class, "position", "()I"),
                method("cubism.editor-history.manager.can-undo", Manager.class, "canUndo", "()Z"),
                method("cubism.editor-history.manager.can-redo", Manager.class, "canRedo", "()Z"),
                method("cubism.editor-history.manager.move-to", Manager.class, "moveTo", "(I)V"),
                StaticSelector.classSelector("cubism.editor-history.entry.class", internal(Entry.class)),
                method(
                        "cubism.editor-history.entry.presentation-name",
                        Entry.class,
                        "presentationName",
                        "()Ljava/lang/String;"),
                method("cubism.editor-history.entry.significant", Entry.class, "significant", "()Z"),
                method("cubism.editor-history.semantic.group.count", Entry.class, "count", "()I")));
        selectors.addAll(extraSelectors);
        return TestVerifiedResolvers.create(
                "5.3.02", "adapter.editor-model.readwrite", capabilities, selectors, Host.class.getClassLoader());
    }

    public static final class Host {
        private static Document document;

        public static Host instance() {
            return new Host();
        }

        public Document currentDocument() {
            return document;
        }
    }

    public static final class Document {
        private final Manager manager;

        Document(final Manager manager) {
            this.manager = manager;
        }

        public Manager undoManager() {
            return manager;
        }
    }

    public static final class Manager {
        private final List<Entry> entries = new ArrayList<>();
        private final List<NativeUndoIngressObserverTest.Listener> listeners = new ArrayList<>();
        private int position;
        private int moveCalls;
        private Runnable afterCanUndo = () -> {};

        public List<Entry> entries() {
            return entries;
        }

        public int position() {
            return position;
        }

        public void addUndoStateChangeListener(final NativeUndoIngressObserverTest.Listener listener) {
            listeners.add(listener);
        }

        public void removeUndoStateChangeListener(final NativeUndoIngressObserverTest.Listener listener) {
            listeners.remove(listener);
        }

        public boolean canUndo() {
            final boolean result = position > 0;
            afterCanUndo.run();
            afterCanUndo = () -> {};
            return result;
        }

        public boolean canRedo() {
            return position < entries.size();
        }

        public void moveTo(final int target) {
            moveCalls++;
            position = target;
            fire();
        }

        public void clearHistory() {
            entries.clear();
            position = 0;
            fire();
        }

        private void fire() {
            for (final NativeUndoIngressObserverTest.Listener listener : List.copyOf(listeners)) {
                listener.onStateChanged(new Object());
            }
        }

        public void setCurrentPos(final int target) {
            position = target;
        }

        public boolean addEditEntry(final Entry entry) {
            if (entry.significant() && position > 1) {
                for (int index = position - 1; index >= 0; index--) {
                    if (!entries.get(index).significant()) {
                        entries.remove(index);
                        position--;
                    } else {
                        break;
                    }
                }
            }
            while (entries.size() > position) {
                entries.remove(entries.size() - 1);
            }
            entries.add(entry);
            position++;
            return true;
        }
    }

    /** Fake native GroupUndo carrying merged entries. */
    public static final class MergeGroup extends Entry {
        private final List<Entry> children = new ArrayList<>();

        public MergeGroup(final String label) {
            super(label, true);
        }

        public boolean addUndo(final Entry entry, final boolean force) {
            children.add(entry);
            return true;
        }

        List<Entry> children() {
            return children;
        }
    }

    public static class Entry {
        private String label;
        private final boolean significant;
        private int groupCount;
        private int labelReads;

        Entry(final String label, final boolean significant) {
            this.label = label;
            this.significant = significant;
        }

        public String presentationName() {
            labelReads++;
            return label;
        }

        public boolean significant() {
            return significant;
        }

        public int count() {
            return groupCount;
        }

        int labelReads() {
            return labelReads;
        }
    }

    /** Exact-class native group whose children are appended after the first projection. */
    public static final class GroupEntry extends Entry {
        private final List<Entry> children = new ArrayList<>();
        private int decodeReads;

        GroupEntry(final String label) {
            super(label, true);
        }

        public List<Entry> edits() {
            decodeReads++;
            return children;
        }

        @Override
        public int count() {
            return children.size();
        }

        int decodeReads() {
            return decodeReads;
        }
    }

    public static final class CountingCompoundManager extends UndoManager {
        private final List<UndoableEdit> trackedEdits = new ArrayList<>();
        private final AtomicInteger editsReads = new AtomicInteger();
        public boolean groupActive;

        @Override
        public synchronized boolean addEdit(final UndoableEdit anEdit) {
            trackedEdits.add(anEdit);
            return super.addEdit(anEdit);
        }

        public List<UndoableEdit> hostEdits() {
            editsReads.incrementAndGet();
            return trackedEdits;
        }

        @Override
        public synchronized boolean canUndo() {
            return !groupActive && super.canUndo();
        }

        @Override
        public synchronized boolean canRedo() {
            return super.canRedo();
        }
    }

    /** Exact-class NO_CHANGE child stand-in for CustomEmptyUndo. */
    public static final class NoChangeEntry extends Entry {
        NoChangeEntry(final String label) {
            super(label, true);
        }

        public String customId() {
            return "noop";
        }
    }

    @Test
    void unchangedLongHistoryHitsConstantTimeFastPathWithoutIncrementingNativeProjectCount() {
        final Manager manager = new Manager();
        final List<Entry> nativeEntries = new ArrayList<>(500);
        for (int index = 0; index < 500; index++) {
            final Entry entry = new Entry("Edit " + index, true);
            nativeEntries.add(entry);
            manager.entries.add(entry);
        }
        manager.position = 500;
        Host.document = new Document(manager);
        final VerifiedMemberResolver resolver = resolver();
        final EditorHistorySnapshotProvider provider =
                new EditorHistorySnapshotProvider(() -> Optional.of(resolver), () -> 21L);

        final HistorySnapshot initial = provider.snapshot();
        assertEquals(500, initial.entries().size());
        assertEquals(1L, provider.nativeProjectCount());
        assertEquals(1, nativeEntries.get(0).labelReads());
        assertEquals(1, nativeEntries.get(250).labelReads());

        for (int call = 0; call < 50; call++) {
            final HistorySnapshot repeated = provider.snapshot();
            assertSame(initial, repeated, "unchanged history must hit O(1) fast path");
        }
        assertEquals(1L, provider.nativeProjectCount(), "unchanged snapshots must not increment nativeProjectCount");
        assertEquals(1, nativeEntries.get(0).labelReads(), "settled entries must not be re-read on fast-path hits");
        assertEquals(1, nativeEntries.get(250).labelReads(), "settled entries must not be re-read on fast-path hits");
    }

    @Test
    void appendingAndCursorMovesReuseSettledPrefixWithoutReflectionOrGroupCountReads() {
        final Manager manager = new Manager();
        final List<GroupEntry> settledGroups = new ArrayList<>();
        for (int index = 0; index < 200; index++) {
            final GroupEntry group = groupedEntry("Group " + index);
            settledGroups.add(group);
            manager.entries.add(group);
        }
        manager.position = 200;
        Host.document = new Document(manager);
        final VerifiedMemberResolver resolver = groupDecodingResolver();
        final EditorHistorySnapshotProvider provider =
                new EditorHistorySnapshotProvider(() -> Optional.of(resolver), () -> 22L);

        final HistorySnapshot first = provider.snapshot();
        assertEquals(200, first.entries().size());
        assertEquals(1L, provider.nativeProjectCount());

        // Append 1 new entry -> settled prefix [0..198] must be reused by reference with zero reflection
        final GroupEntry appended = groupedEntry("Appended tip");
        manager.entries.add(appended);
        manager.position = 201;
        provider.markPrimaryDirty();
        final HistorySnapshot second = provider.snapshot();
        assertEquals(201, second.entries().size());
        assertEquals(2L, provider.nativeProjectCount());
        for (int index = 0; index < 199; index++) {
            assertSame(
                    first.entries().get(index),
                    second.entries().get(index),
                    "settled prefix entry " + index + " must be reused by reference");
            assertEquals(1, settledGroups.get(index).labelReads(), "no label reflection on settled prefix");
            assertEquals(1, settledGroups.get(index).decodeReads(), "no decode/group.count on settled prefix");
        }

        // Undo 1 step -> settled prefix [0..198] still reused
        manager.position = 200;
        provider.markPrimaryDirty();
        final HistorySnapshot undone = provider.snapshot();
        assertEquals(200, undone.position());
        for (int index = 0; index < 199; index++) {
            assertSame(second.entries().get(index), undone.entries().get(index));
            assertEquals(1, settledGroups.get(index).labelReads());
            assertEquals(1, settledGroups.get(index).decodeReads());
        }

        // Metadata registration invalidates fast path immediately
        EditorHistoryMetadataRegistry.registerTransaction(appended, "tx-22");
        final HistorySnapshot afterMetadata = provider.snapshot();
        assertEquals("tx-22", afterMetadata.entries().get(200).transactionId().orElseThrow());
    }

    @Test
    void undoneLazyPostStateSwingEditPreservesPrimaryNativeFastPathAndSettledPrefix() throws Exception {
        final String prevDir = configureVerificationDirForSwingTest();
        try {
            final class SwingLoader extends ClassLoader {
                SwingLoader() {
                    super(EditorHistorySnapshotProviderTest.class.getClassLoader());
                }

                Class<?> define(final String name, final byte[] bytes) {
                    return defineClass(name, bytes, 0, bytes.length);
                }
            }
            final SwingLoader loader = new SwingLoader();
            final VerifiedMemberResolver swingResolver = EditorSwingHistorySliceLoader.loadForVersion("5.3.05", loader)
                    .orElseThrow();
            final String managerInternal = swingResolver
                    .verifiedSelector(EditorSwingHistorySliceLoader.MANAGER_CLASS_ALIAS)
                    .ownerInternalName();
            final Class<?> managerClass = loader.define(
                    managerInternal.replace('/', '.'),
                    SwingUndoTransformerTest.generateSwingUndoManagerClass(managerInternal));
            final UndoManager swingManager =
                    (UndoManager) managerClass.getDeclaredConstructor().newInstance();

            final UndoableEdit lazyEdit = new AbstractUndoableEdit() {
                @Override
                public String getPresentationName() {
                    return "Null Clear Table Edit";
                }
            };
            final HistoryEntryDetail lazyPartialDetail = new HistoryEntryDetail(
                    "Clear cell to null",
                    HistoryAction.DetailLevel.PARTIAL,
                    HistoryOrigin.hostUnattributed(),
                    List.of(new HistoryTarget("TABLE_CELL", Optional.of("R0C0"), Optional.empty())),
                    List.of(new HistoryChange(
                            HistoryChange.Operation.SET,
                            Optional.of(0),
                            Optional.of("value"),
                            Optional.of("old"),
                            Optional.empty(),
                            new HistoryEditContext(HistoryEditContext.Kind.OBJECT, Optional.empty(), List.of()))),
                    Optional.empty(),
                    Optional.of("history.swing.ui-core.table-cell-partial"));
            final SwingUndoDecoderRegistry.SwingDecodeResult lazyPartial =
                    new SwingUndoDecoderRegistry.SwingDecodeResult(
                            "SWING.UI_CORE", true, "SWING.UI_CORE", lazyPartialDetail, true, true);
            swingManager.addEdit(lazyEdit);

            // Set up primary native history with 50 settled group entries
            final Manager nativeManager = new Manager();
            final List<GroupEntry> settledGroups = new ArrayList<>();
            for (int index = 0; index < 50; index++) {
                final GroupEntry group = groupedEntry("Native Group " + index);
                settledGroups.add(group);
                nativeManager.entries.add(group);
            }
            nativeManager.position = 50;
            Host.document = new Document(nativeManager);
            final VerifiedMemberResolver nativeResolver = groupDecodingResolver();
            final EditorHistorySnapshotProvider provider =
                    new EditorHistorySnapshotProvider(() -> Optional.of(nativeResolver), () -> 23L);

            // Cache PARTIAL(lazyPostStatePending=true) at CAN_UNDO, undo() to CAN_REDO, and record the post-undo
            // unchanged PARTIAL watermark (mirroring a null-clear edit that retains lazyPostStatePending=true)
            EditorHistoryMetadataRegistry.cacheSwingDecode(lazyEdit, lazyPartial);
            swingManager.undo();
            final long epochBeforePostUndoNoOp = EditorHistoryMetadataRegistry.metadataEpoch();
            EditorHistoryMetadataRegistry.cacheSwingDecode(lazyEdit, lazyPartial);
            assertEquals(
                    epochBeforePostUndoNoOp,
                    EditorHistoryMetadataRegistry.metadataEpoch(),
                    "unchanged post-undo write-back must not increment METADATA_EPOCH");

            // Prime primary native snapshot once
            final HistorySnapshot primaryInitial = provider.snapshot();
            assertEquals(50, primaryInitial.entries().size());
            assertEquals(1L, provider.nativeProjectCount());
            final long epochAfterPrime = EditorHistoryMetadataRegistry.metadataEpoch();

            // Repeated interleaved Swing + primary native projections must reuse caches without bumping epoch or count
            for (int i = 0; i < 10; i++) {
                provider.swingSnapshot(swingManager, swingResolver);
                final HistorySnapshot repeatedNative = provider.snapshot();
                assertSame(
                        primaryInitial,
                        repeatedNative,
                        "cleanPrimarySnapshotIfUnchanged must stay hot alongside undone lazy Swing edit");
            }
            assertEquals(
                    0L,
                    provider.swingDecodeCount(),
                    "undone lazy Swing edit must not re-decode on repeated projections");
            assertEquals(
                    epochAfterPrime,
                    EditorHistoryMetadataRegistry.metadataEpoch(),
                    "METADATA_EPOCH must remain stable across repeated projections");
            assertEquals(
                    1L,
                    provider.nativeProjectCount(),
                    "nativeProjectCount must not grow when primary native history is unchanged");

            // Appending one native edit after interleaved Swing projection must still hit canReuseSettledPrefix
            final GroupEntry appended = groupedEntry("Appended Native Group");
            nativeManager.entries.add(appended);
            nativeManager.position = 51;
            provider.markPrimaryDirty();
            provider.swingSnapshot(swingManager, swingResolver);
            final HistorySnapshot primaryAppended = provider.snapshot();
            assertEquals(51, primaryAppended.entries().size());
            assertEquals(2L, provider.nativeProjectCount());
            for (int index = 0; index < 49; index++) {
                assertSame(
                        primaryInitial.entries().get(index),
                        primaryAppended.entries().get(index),
                        "settled prefix entry " + index + " must be reused by reference");
                assertEquals(1, settledGroups.get(index).labelReads());
                assertEquals(1, settledGroups.get(index).decodeReads());
            }
        } finally {
            if (prevDir == null) {
                System.clearProperty("turboism.test.verificationDir");
            } else {
                System.setProperty("turboism.test.verificationDir", prevDir);
            }
        }
    }

    /** Exact-class CompoundEdit stand-in with mutable child edits list. */
    public static final class TestCompoundEdit extends AbstractUndoableEdit {
        public final List<UndoableEdit> edits = new ArrayList<>();
    }

    @Test
    void standardSwingShadowStackHandlesAbsorbAndReplaceMergesWithoutDuplicates() {
        final String prevDir = configureVerificationDirForSwingTest();
        try {
            final VerifiedMemberResolver swingResolver = EditorSwingHistorySliceLoader.loadForVersion(
                            "5.3.05", EditorHistorySnapshotProviderTest.class.getClassLoader())
                    .orElseThrow();
            final EditorHistorySnapshotProvider provider =
                    new EditorHistorySnapshotProvider(Optional::empty, () -> 31L);

            // 1. Absorption merge: lastEdit.addEdit(anEdit) returns true and calls anEdit.die()
            final UndoManager absorbManager = new UndoManager();
            final UndoableEdit absorbedSecond = new AbstractUndoableEdit() {
                @Override
                public String getPresentationName() {
                    return "Absorbed Delta";
                }
            };
            final UndoableEdit absorbingFirst = new AbstractUndoableEdit() {
                @Override
                public boolean addEdit(final UndoableEdit anEdit) {
                    if (anEdit == absorbedSecond) {
                        anEdit.die();
                        return true;
                    }
                    return false;
                }

                @Override
                public String getPresentationName() {
                    return "Absorb Base";
                }
            };
            final UndoableEdit separateThird = new AbstractUndoableEdit() {
                @Override
                public String getPresentationName() {
                    return "After Absorb";
                }
            };
            EditorHistoryMetadataRegistry.registerTransaction(absorbingFirst, "tx-absorb-base");
            EditorHistoryMetadataRegistry.registerTransaction(absorbedSecond, "tx-absorbed-delta");
            EditorHistoryMetadataRegistry.registerTransaction(separateThird, "tx-after-absorb");

            absorbManager.addEdit(absorbingFirst);
            provider.recordShadowSwingAddEdit(absorbManager, absorbingFirst);
            absorbManager.addEdit(absorbedSecond);
            provider.recordShadowSwingAddEdit(absorbManager, absorbedSecond);
            absorbManager.addEdit(separateThird);
            provider.recordShadowSwingAddEdit(absorbManager, separateThird);

            final HistorySnapshot absorbSnap = provider.swingSnapshot(absorbManager, swingResolver);
            assertEquals(HistorySnapshot.Availability.AVAILABLE, absorbSnap.availability());
            assertEquals(2, absorbSnap.entries().size(), "absorbed edit must not create duplicate shadow entry");
            assertEquals(2, absorbSnap.position());
            assertEquals(absorbManager.canUndo(), absorbSnap.canUndo());
            assertEquals(absorbManager.canRedo(), absorbSnap.canRedo());
            assertEquals(
                    Optional.of("tx-absorb-base"), absorbSnap.entries().get(0).transactionId());
            assertEquals(
                    Optional.of("tx-after-absorb"), absorbSnap.entries().get(1).transactionId());

            // 2. Replacement merge: anEdit.replaceEdit(lastEdit) returns true and calls lastEdit.die()
            final UndoManager replaceManager = new UndoManager();
            final UndoableEdit replaceableFirst = new AbstractUndoableEdit() {
                @Override
                public String getPresentationName() {
                    return "Replaced Old";
                }
            };
            final UndoableEdit replacingSecond = new AbstractUndoableEdit() {
                @Override
                public boolean replaceEdit(final UndoableEdit anEdit) {
                    if (anEdit == replaceableFirst) {
                        anEdit.die();
                        return true;
                    }
                    return false;
                }

                @Override
                public String getPresentationName() {
                    return "Replacing New";
                }
            };
            final UndoableEdit afterReplace = new AbstractUndoableEdit() {
                @Override
                public String getPresentationName() {
                    return "After Replace";
                }
            };
            EditorHistoryMetadataRegistry.registerTransaction(replaceableFirst, "tx-replaced-old");
            EditorHistoryMetadataRegistry.registerTransaction(replacingSecond, "tx-replacing-new");
            EditorHistoryMetadataRegistry.registerTransaction(afterReplace, "tx-after-replace");

            replaceManager.addEdit(replaceableFirst);
            provider.recordShadowSwingAddEdit(replaceManager, replaceableFirst);
            replaceManager.addEdit(replacingSecond);
            provider.recordShadowSwingAddEdit(replaceManager, replacingSecond);
            replaceManager.addEdit(afterReplace);
            provider.recordShadowSwingAddEdit(replaceManager, afterReplace);

            final HistorySnapshot replaceSnap = provider.swingSnapshot(replaceManager, swingResolver);
            assertEquals(HistorySnapshot.Availability.AVAILABLE, replaceSnap.availability());
            assertEquals(2, replaceSnap.entries().size(), "replaced edit must replace tail in place");
            assertEquals(2, replaceSnap.position());
            assertEquals(replaceManager.canUndo(), replaceSnap.canUndo());
            assertEquals(replaceManager.canRedo(), replaceSnap.canRedo());
            assertEquals(
                    Optional.of("tx-replacing-new"),
                    replaceSnap.entries().get(0).transactionId());
            assertEquals(
                    Optional.of("tx-after-replace"),
                    replaceSnap.entries().get(1).transactionId());
        } finally {
            restoreVerificationDirForSwingTest(prevDir);
        }
    }

    @Test
    void standardSwingShadowStackEnforcesDynamicUndoManagerLimit() {
        final String prevDir = configureVerificationDirForSwingTest();
        try {
            final VerifiedMemberResolver swingResolver = EditorSwingHistorySliceLoader.loadForVersion(
                            "5.3.05", EditorHistorySnapshotProviderTest.class.getClassLoader())
                    .orElseThrow();
            final EditorHistorySnapshotProvider provider =
                    new EditorHistorySnapshotProvider(Optional::empty, () -> 32L);

            // 1. Default limit (100): push 120 edits
            final UndoManager defaultLimitManager = new UndoManager();
            assertEquals(100, defaultLimitManager.getLimit());
            for (int i = 0; i < 120; i++) {
                final String name = "Edit " + i;
                final UndoableEdit edit = new AbstractUndoableEdit() {
                    @Override
                    public String getPresentationName() {
                        return name;
                    }
                };
                EditorHistoryMetadataRegistry.registerTransaction(edit, "tx-default-" + i);
                defaultLimitManager.addEdit(edit);
                provider.recordShadowSwingAddEdit(defaultLimitManager, edit);
            }
            final HistorySnapshot defaultSnap = provider.swingSnapshot(defaultLimitManager, swingResolver);
            assertEquals(100, defaultSnap.entries().size());
            assertEquals(100, defaultSnap.position());
            assertEquals(defaultLimitManager.canUndo(), defaultSnap.canUndo());
            assertEquals(defaultLimitManager.canRedo(), defaultSnap.canRedo());
            assertEquals(
                    Optional.of("tx-default-20"), defaultSnap.entries().get(0).transactionId());
            assertEquals(
                    Optional.of("tx-default-119"), defaultSnap.entries().get(99).transactionId());

            // 2. Custom positive limit (10): push 15 edits
            final UndoManager smallLimitManager = new UndoManager();
            smallLimitManager.setLimit(10);
            for (int i = 0; i < 15; i++) {
                final String name = "Small " + i;
                final UndoableEdit edit = new AbstractUndoableEdit() {
                    @Override
                    public String getPresentationName() {
                        return name;
                    }
                };
                EditorHistoryMetadataRegistry.registerTransaction(edit, "tx-small-" + i);
                smallLimitManager.addEdit(edit);
                provider.recordShadowSwingAddEdit(smallLimitManager, edit);
            }
            final HistorySnapshot smallSnap = provider.swingSnapshot(smallLimitManager, swingResolver);
            assertEquals(10, smallSnap.entries().size());
            assertEquals(10, smallSnap.position());
            assertEquals(smallLimitManager.canUndo(), smallSnap.canUndo());
            assertEquals(smallLimitManager.canRedo(), smallSnap.canRedo());
            assertEquals(Optional.of("tx-small-5"), smallSnap.entries().get(0).transactionId());
            assertEquals(Optional.of("tx-small-14"), smallSnap.entries().get(9).transactionId());

            // 3. Zero limit (0): clears shadow entries
            final UndoManager zeroLimitManager = new UndoManager();
            zeroLimitManager.setLimit(0);
            for (int i = 0; i < 3; i++) {
                final UndoableEdit edit = new AbstractUndoableEdit() {};
                zeroLimitManager.addEdit(edit);
                provider.recordShadowSwingAddEdit(zeroLimitManager, edit);
            }
            final HistorySnapshot zeroSnap = provider.swingSnapshot(zeroLimitManager, swingResolver);
            assertEquals(0, zeroSnap.entries().size());
            assertEquals(0, zeroSnap.position());
            assertFalse(zeroSnap.canUndo());
            assertFalse(zeroSnap.canRedo());

            // 4. Negative limit (-1, unlimited): enforces safety memory cap (256)
            final UndoManager unboundedManager = new UndoManager();
            unboundedManager.setLimit(-1);
            for (int i = 0; i < 270; i++) {
                final UndoableEdit edit = new AbstractUndoableEdit() {};
                unboundedManager.addEdit(edit);
                provider.recordShadowSwingAddEdit(unboundedManager, edit);
            }
            final HistorySnapshot unboundedSnap = provider.swingSnapshot(unboundedManager, swingResolver);
            assertEquals(256, unboundedSnap.entries().size());
            assertEquals(256, unboundedSnap.position());
            assertTrue(unboundedSnap.canUndo());
            assertFalse(unboundedSnap.canRedo());
        } finally {
            restoreVerificationDirForSwingTest(prevDir);
        }
    }

    @Test
    void standardSwingShadowStackSkipsInsignificantEditsAcrossUndoRedoAndUndoOrRedo() {
        final String prevDir = configureVerificationDirForSwingTest();
        try {
            final VerifiedMemberResolver swingResolver = EditorSwingHistorySliceLoader.loadForVersion(
                            "5.3.05", EditorHistorySnapshotProviderTest.class.getClassLoader())
                    .orElseThrow();
            final EditorHistorySnapshotProvider provider =
                    new EditorHistorySnapshotProvider(Optional::empty, () -> 33L);
            final UndoManager manager = new UndoManager();

            final UndoableEdit sig0 = swingNamedEdit("Sig 0", true);
            final UndoableEdit insig1 = swingNamedEdit("Insig 1", false);
            final UndoableEdit sig2 = swingNamedEdit("Sig 2", true);
            final UndoableEdit insig3 = swingNamedEdit("Insig 3", false);
            for (final UndoableEdit edit : List.of(sig0, insig1, sig2, insig3)) {
                manager.addEdit(edit);
                provider.recordShadowSwingAddEdit(manager, edit);
            }

            // Undo skips insig3 and undoes sig2 -> position 2
            manager.undo();
            provider.recordShadowSwingUndo(manager);
            final HistorySnapshot afterFirstUndo = provider.swingSnapshot(manager, swingResolver);
            assertEquals(2, afterFirstUndo.position());
            assertTrue(afterFirstUndo.canUndo());
            assertTrue(afterFirstUndo.canRedo());

            // Undo skips insig1 and undoes sig0 -> position 0
            manager.undo();
            provider.recordShadowSwingUndo(manager);
            final HistorySnapshot afterSecondUndo = provider.swingSnapshot(manager, swingResolver);
            assertEquals(0, afterSecondUndo.position());
            assertFalse(afterSecondUndo.canUndo());
            assertTrue(afterSecondUndo.canRedo());

            // Redo redoes sig0 -> position 1
            manager.redo();
            provider.recordShadowSwingRedo(manager);
            final HistorySnapshot afterFirstRedo = provider.swingSnapshot(manager, swingResolver);
            assertEquals(1, afterFirstRedo.position());
            assertTrue(afterFirstRedo.canUndo());
            assertTrue(afterFirstRedo.canRedo());

            // undoOrRedo from position 1 (< 4) skips insig1 and redoes sig2 -> position 3
            manager.undoOrRedo();
            final int delta = provider.recordShadowSwingUndoOrRedo(manager);
            assertTrue(delta > 0, "undoOrRedo from mid-stack must advance cursor");
            final HistorySnapshot afterUndoOrRedo = provider.swingSnapshot(manager, swingResolver);
            assertEquals(3, afterUndoOrRedo.position());
            assertEquals(manager.canUndo(), afterUndoOrRedo.canUndo());
            assertEquals(manager.canRedo(), afterUndoOrRedo.canRedo());
        } finally {
            restoreVerificationDirForSwingTest(prevDir);
        }
    }

    @Test
    void standardSwingShadowStackHandlesHostileEditsAndBoundsDriftPresentationLookupsToLinear() {
        final String prevDir = configureVerificationDirForSwingTest();
        try {
            final VerifiedMemberResolver swingResolver = EditorSwingHistorySliceLoader.loadForVersion(
                            "5.3.05", EditorHistorySnapshotProviderTest.class.getClassLoader())
                    .orElseThrow();
            final EditorHistorySnapshotProvider provider =
                    new EditorHistorySnapshotProvider(Optional::empty, () -> 34L);
            final UndoManager manager = new UndoManager();

            // 1. Hostile edit throwing on canUndo/canRedo/getUndoPresentationName must not corrupt shadow stack
            final UndoableEdit safeEdit = swingNamedEdit("Safe 1", true);
            final java.util.concurrent.atomic.AtomicBoolean throwOnLiveness =
                    new java.util.concurrent.atomic.AtomicBoolean(true);
            final UndoableEdit hostileEdit = new AbstractUndoableEdit() {
                @Override
                public boolean canUndo() {
                    if (throwOnLiveness.get()) {
                        throw new IllegalStateException("hostile canUndo");
                    }
                    return super.canUndo();
                }

                @Override
                public boolean canRedo() {
                    if (throwOnLiveness.get()) {
                        throw new IllegalStateException("hostile canRedo");
                    }
                    return super.canRedo();
                }

                @Override
                public String getUndoPresentationName() {
                    if (throwOnLiveness.get()) {
                        throw new IllegalStateException("hostile presentation");
                    }
                    return super.getUndoPresentationName();
                }
            };
            manager.addEdit(safeEdit);
            provider.recordShadowSwingAddEdit(manager, safeEdit);
            manager.addEdit(hostileEdit);
            provider.recordShadowSwingAddEdit(manager, hostileEdit);

            throwOnLiveness.set(false);
            final HistorySnapshot afterHostile = provider.swingSnapshot(manager, swingResolver);
            assertEquals(2, afterHostile.entries().size());
            assertEquals(2, afterHostile.position());

            // 2. Drift reconciliation calls each edit's getUndoPresentationName at most once (O(N), not O(N^2))
            final UndoManager driftManager = new UndoManager();
            final java.util.concurrent.atomic.AtomicInteger[] undoNameCalls =
                    new java.util.concurrent.atomic.AtomicInteger[12];
            for (int i = 0; i < undoNameCalls.length; i++) {
                final int index = i;
                undoNameCalls[i] = new java.util.concurrent.atomic.AtomicInteger();
                final UndoableEdit edit = new AbstractUndoableEdit() {
                    @Override
                    public String getPresentationName() {
                        return "Drift " + index;
                    }

                    @Override
                    public String getUndoPresentationName() {
                        undoNameCalls[index].incrementAndGet();
                        return "Undo Drift " + index;
                    }
                };
                driftManager.addEdit(edit);
                provider.recordShadowSwingAddEdit(driftManager, edit);
            }
            // Move real manager far away from shadow cursor without notifying shadow, then trigger undoOrRedo drift
            for (int i = 0; i < 9; i++) {
                driftManager.undo();
            }
            for (final java.util.concurrent.atomic.AtomicInteger counter : undoNameCalls) {
                counter.set(0);
            }
            driftManager.undoOrRedo(); // redoes from 3 -> 4
            provider.recordShadowSwingUndoOrRedo(driftManager);

            final HistorySnapshot reconciled = provider.swingSnapshot(driftManager, swingResolver);
            assertEquals(4, reconciled.position());
            for (int i = 0; i < undoNameCalls.length; i++) {
                assertTrue(
                        undoNameCalls[i].get() <= 2,
                        "Expected at most O(1) presentation name lookups per edit during drift, saw "
                                + undoNameCalls[i].get()
                                + " for edit "
                                + i);
            }
        } finally {
            restoreVerificationDirForSwingTest(prevDir);
        }
    }

    @Test
    void sdkMoveToSuppressesDuplicateNativeIngressLifecycleEventsWhileNativeUndoStillPublishes() throws Exception {
        final dev.turboism.core.runtime.RuntimeScheduler scheduler = dev.turboism.testkit.RuntimeTestKit.scheduler();
        try {
            final Manager manager = new Manager();
            manager.entries.add(new Entry("First", true));
            manager.entries.add(new Entry("Second", true));
            manager.entries.add(new Entry("Third", true));
            manager.position = 3;
            Host.document = new Document(manager);

            final VerifiedMemberResolver ingressResolver = historyResolver(
                    Set.of("cubism.editor-model.read", "cubism.editor-history.read", "cubism.editor-history.move"),
                    List.of(
                            StaticSelector.classSelector(
                                    NativeUndoIngressObserver.LISTENER_CLASS_ALIAS,
                                    internal(NativeUndoIngressObserverTest.Listener.class)),
                            method(
                                    NativeUndoIngressObserver.LISTENER_ADD_ALIAS,
                                    Manager.class,
                                    "addUndoStateChangeListener",
                                    "(L" + internal(NativeUndoIngressObserverTest.Listener.class) + ";)V"),
                            method(
                                    NativeUndoIngressObserver.LISTENER_REMOVE_ALIAS,
                                    Manager.class,
                                    "removeUndoStateChangeListener",
                                    "(L" + internal(NativeUndoIngressObserverTest.Listener.class) + ";)V")));

            final dev.turboism.core.event.RuntimeEventBroker broker =
                    new dev.turboism.core.event.RuntimeEventBroker(scheduler);
            final dev.turboism.core.event.RuntimeEventBroker.Owner observer = broker.admit("dedup-observer");
            final List<String> phases = new java.util.concurrent.CopyOnWriteArrayList<>();
            broker.subscribe(
                    observer.key(),
                    dev.turboism.sdk.cubism.event.HistoryLifecycleEvent.Before.class,
                    event -> phases.add("before:" + event.kind()));
            broker.subscribe(
                    observer.key(),
                    dev.turboism.sdk.cubism.event.HistoryLifecycleEvent.On.class,
                    event -> phases.add("on:" + event.kind() + ":" + event.position() + "/" + event.entryCount()));
            broker.subscribe(
                    observer.key(),
                    dev.turboism.sdk.cubism.event.HistoryLifecycleEvent.After.class,
                    event -> phases.add("after:" + event.kind() + ":" + event.succeeded()));
            observer.activate();

            final EditorHistorySnapshotProvider provider =
                    new EditorHistorySnapshotProvider(() -> Optional.of(ingressResolver), () -> 41L);
            provider.attachEventBroker(broker);

            final HistoryLifecycleEvents sharedIngressEvents = new HistoryLifecycleEvents();
            sharedIngressEvents.attachEventBroker(broker);
            final List<Runnable> deferredDrains = new ArrayList<>();
            final NativeEditIngress ingress = new NativeEditIngress(
                    ingressResolver,
                    manager,
                    (o, r, s, l) -> {},
                    () -> deferredDrains.add(() -> {}),
                    sharedIngressEvents);
            ingress.attach();

            try {
                // 1. SDK undo(1) with deferred native drain: must emit exactly 1 Before + 1 On + 1 After (no
                // duplicates)
                final HistoryMoveResult result = provider.undo(1);
                assertEquals(HistoryMoveResult.Outcome.MOVED, result.outcome());
                assertEquals(1, ingress.drain(), "native observer still drains the state change");

                final long deadline1 = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(2);
                while (phases.size() < 3 && System.nanoTime() < deadline1) {
                    Thread.sleep(10L);
                }
                Thread.sleep(50L);
                assertEquals(
                        List.of("before:UNDO", "on:UNDO:2/3", "after:UNDO:true"),
                        phases,
                        "SDK undo must not emit duplicate HistoryLifecycleEvent via NativeEditIngress");

                // 2. Subsequent native undo (e.g. Ctrl+Z) must still emit paired On(UNDO) + After(UNDO)
                phases.clear();
                manager.moveTo(1);
                assertEquals(1, ingress.drain());
                final long deadline2 = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(2);
                while (phases.size() < 2 && System.nanoTime() < deadline2) {
                    Thread.sleep(10L);
                }
                assertEquals(
                        List.of("on:UNDO:1/3", "after:UNDO:true"),
                        phases,
                        "native undo after SDK move must still publish paired On/After lifecycle events");
            } finally {
                ingress.close();
            }
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void observeStandaloneNativeSuppressesNoOpAndInvalidatesCacheAfterGroupClear() throws Exception {
        final dev.turboism.core.runtime.RuntimeScheduler scheduler = dev.turboism.testkit.RuntimeTestKit.scheduler();
        try {
            final Manager primary = new Manager();
            Host.document = new Document(primary);

            final Manager standalone = new Manager();
            standalone.entries.add(new Entry("Mesh Vertex Edit 1", true));
            standalone.entries.add(new Entry("Mesh Vertex Edit 2", true));
            standalone.position = 2;

            final dev.turboism.core.event.RuntimeEventBroker broker =
                    new dev.turboism.core.event.RuntimeEventBroker(scheduler);
            final dev.turboism.core.event.RuntimeEventBroker.Owner observer = broker.admit("standalone-observer");
            final List<String> phases = new java.util.concurrent.CopyOnWriteArrayList<>();
            broker.subscribe(
                    observer.key(),
                    dev.turboism.sdk.cubism.event.HistoryLifecycleEvent.On.class,
                    event -> phases.add("on:" + event.kind() + ":" + event.position() + "/" + event.entryCount()));
            broker.subscribe(
                    observer.key(),
                    dev.turboism.sdk.cubism.event.HistoryLifecycleEvent.After.class,
                    event -> phases.add("after:" + event.kind() + ":" + event.succeeded()));
            observer.activate();

            final VerifiedMemberResolver res = resolver();
            final EditorHistorySnapshotProvider provider =
                    new EditorHistorySnapshotProvider(() -> Optional.of(res), () -> 42L);
            provider.attachEventBroker(broker);

            // First observation records (2, 2) and publishes lifecycle events
            provider.observeStandaloneNative(
                    standalone, res, dev.turboism.sdk.cubism.event.HistoryLifecycleEvent.Kind.RECORD);
            final long deadline1 = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(2);
            while (phases.size() < 2 && System.nanoTime() < deadline1) {
                Thread.sleep(10L);
            }
            assertEquals(List.of("on:RECORD:2/2", "after:RECORD:true"), phases);
            final List<HistorySnapshot> beforeClear = provider.subEditorSnapshots();
            assertEquals(1, beforeClear.size());
            assertEquals(2, beforeClear.get(0).entries().size());
            assertEquals(2, beforeClear.get(0).position());

            // Unchanged no-op observation must be suppressed (no duplicate lifecycle events, no cache invalidation)
            phases.clear();
            final long observationsBeforeNoOp = provider.standaloneNativeObservationCount();
            provider.observeStandaloneNative(
                    standalone, res, dev.turboism.sdk.cubism.event.HistoryLifecycleEvent.Kind.UNDO);
            Thread.sleep(50L);
            assertTrue(
                    phases.isEmpty(), "unchanged standalone manager state must not publish phantom lifecycle events");
            assertEquals(observationsBeforeNoOp, provider.standaloneNativeObservationCount());

            // Simulate createGroupUndoForAllHistory clearing the standalone manager -> (0, 0)
            standalone.clearHistory();
            provider.observeStandaloneNative(
                    standalone, res, dev.turboism.sdk.cubism.event.HistoryLifecycleEvent.Kind.MOVE_TO);
            final long deadline2 = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(2);
            while (phases.size() < 2 && System.nanoTime() < deadline2) {
                Thread.sleep(10L);
            }
            assertEquals(List.of("on:MOVE_TO:0/0", "after:MOVE_TO:true"), phases);

            final List<HistorySnapshot> afterClear = provider.subEditorSnapshots();
            assertEquals(1, afterClear.size());
            assertEquals(0, afterClear.get(0).entries().size(), "stale standalone snapshot must be invalidated");
            assertEquals(0, afterClear.get(0).position());
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void standaloneNativeSnapshotInvalidatesOnMetadataEpochChangeAndHitsWhenUnchanged() {
        final Manager primary = new Manager();
        Host.document = new Document(primary);

        final Manager standalone = new Manager();
        final Entry entry = new Entry("Standalone Mesh Edit", true);
        standalone.entries.add(entry);
        standalone.position = 1;

        final VerifiedMemberResolver res = resolver();
        final EditorHistorySnapshotProvider provider =
                new EditorHistorySnapshotProvider(() -> Optional.of(res), () -> 43L);

        final HistorySnapshot first = provider.standaloneNativeSnapshot(standalone, res);
        assertEquals(HistorySnapshot.Availability.AVAILABLE, first.availability());
        assertEquals(1L, provider.standaloneNativeProjectCount());
        assertEquals(
                HistoryAction.DetailLevel.LABEL_ONLY, first.entries().get(0).detailLevel());

        // Unchanged metadata epoch hits cache without re-projecting
        final HistorySnapshot hit1 = provider.standaloneNativeSnapshot(standalone, res);
        assertSame(first, hit1);
        assertEquals(1L, provider.standaloneNativeProjectCount());

        // Registering an action bumps metadataEpoch without changing stack pointers -> must invalidate and upgrade
        final HistoryAction action = new HistoryAction(
                HistoryAction.Kind.SET_PARAMETER_VALUE,
                "PARAMETER",
                "ParamStandaloneX",
                "value",
                Optional.of("0.0"),
                Optional.of("1.0"),
                HistoryAction.DetailLevel.FULL);
        EditorHistoryMetadataRegistry.register(entry, action);

        final HistorySnapshot afterRegister = provider.standaloneNativeSnapshot(standalone, res);
        assertEquals(2L, provider.standaloneNativeProjectCount());
        assertEquals(first.revision() + 1, afterRegister.revision());
        assertEquals(
                HistoryAction.DetailLevel.FULL, afterRegister.entries().get(0).detailLevel());
        assertEquals(Optional.of(action), afterRegister.entries().get(0).action());

        // Subsequent read at same metadataEpoch hits cache again
        final HistorySnapshot hit2 = provider.standaloneNativeSnapshot(standalone, res);
        assertSame(afterRegister, hit2);
        assertEquals(2L, provider.standaloneNativeProjectCount());

        // Registering authoritative detail bumps metadataEpoch without changing stack pointers -> must invalidate
        final HistoryEntryDetail authoritativeDetail = new HistoryEntryDetail(
                "Authoritative Standalone Detail",
                HistoryAction.DetailLevel.FULL,
                HistoryOrigin.turboism("test-plugin", "standalone-op"),
                List.of(new HistoryTarget("PARAMETER", Optional.of("ParamStandaloneX"), Optional.empty())),
                List.of(HistoryChange.set(0, "value", "0.0", "1.0")),
                Optional.empty(),
                Optional.empty());
        EditorHistoryMetadataRegistry.registerDetail(entry, authoritativeDetail);

        final HistorySnapshot afterDetail = provider.standaloneNativeSnapshot(standalone, res);
        assertEquals(3L, provider.standaloneNativeProjectCount());
        assertEquals(afterRegister.revision() + 1, afterDetail.revision());
        assertEquals(
                "Authoritative Standalone Detail",
                afterDetail.entries().get(0).detail().summary());

        // Unrelated metadata update triggers lightweight re-projection without bumping revision
        EditorHistoryMetadataRegistry.register(new Entry("Unrelated", true), action);
        final HistorySnapshot afterUnrelated = provider.standaloneNativeSnapshot(standalone, res);
        assertEquals(4L, provider.standaloneNativeProjectCount());
        assertSame(afterDetail, afterUnrelated, "unchanged entries must preserve previous snapshot and revision");

        // Next read after re-syncing metadataEpoch hits cache cleanly
        final HistorySnapshot hitAfterUnrelated = provider.standaloneNativeSnapshot(standalone, res);
        assertSame(afterDetail, hitAfterUnrelated);
        assertEquals(4L, provider.standaloneNativeProjectCount());
    }

    @Test
    void swingSnapshotsAcrossAllThreeManagerBranchesInvalidateOnMetadataEpochChangeAndHitWhenUnchanged() {
        final String prevDir = configureVerificationDirForSwingTest();
        try {
            final VerifiedMemberResolver interfaceResolver = TestVerifiedResolvers.create(
                    "5.3.05",
                    EditorSwingHistorySliceLoader.ADAPTER_SLICE_ID,
                    Set.of(EditorSwingHistorySliceLoader.CAPABILITY_SWING_INGRESS),
                    List.of(
                            StaticSelector.classSelector(
                                    EditorSwingHistorySliceLoader.MANAGER_INTERFACE_CLASS_ALIAS,
                                    internal(CountingCompoundManager.class)),
                            method(
                                    EditorSwingHistorySliceLoader.MANAGER_INTERFACE_EDITS_ALIAS,
                                    CountingCompoundManager.class,
                                    "hostEdits",
                                    "()Ljava/util/List;"),
                            method(
                                    EditorSwingHistorySliceLoader.MANAGER_INTERFACE_CAN_UNDO_ALIAS,
                                    CountingCompoundManager.class,
                                    "canUndo",
                                    "()Z"),
                            method(
                                    EditorSwingHistorySliceLoader.MANAGER_INTERFACE_CAN_REDO_ALIAS,
                                    CountingCompoundManager.class,
                                    "canRedo",
                                    "()Z")),
                    CountingCompoundManager.class.getClassLoader());
            final CountingCompoundManager interfaceManager = new CountingCompoundManager();
            final UndoableEdit interfaceEdit = swingNamedEdit("Interface Edit", true);
            interfaceManager.addEdit(interfaceEdit);
            assertSwingMetadataEpochInvalidationAndHit(interfaceManager, interfaceEdit, interfaceResolver, false);

            final VerifiedMemberResolver legacyResolver = TestVerifiedResolvers.create(
                    "5.3.05",
                    EditorSwingHistorySliceLoader.ADAPTER_SLICE_ID,
                    Set.of(EditorSwingHistorySliceLoader.CAPABILITY_SWING_INGRESS),
                    List.of(
                            StaticSelector.classSelector(
                                    EditorSwingHistorySliceLoader.MANAGER_CLASS_ALIAS,
                                    internal(CountingCompoundManager.class)),
                            method(
                                    EditorSwingHistorySliceLoader.MANAGER_EDITS_ALIAS,
                                    CountingCompoundManager.class,
                                    "hostEdits",
                                    "()Ljava/util/List;"),
                            method(
                                    EditorSwingHistorySliceLoader.MANAGER_CAN_UNDO_ALIAS,
                                    CountingCompoundManager.class,
                                    "canUndo",
                                    "()Z"),
                            method(
                                    EditorSwingHistorySliceLoader.MANAGER_CAN_REDO_ALIAS,
                                    CountingCompoundManager.class,
                                    "canRedo",
                                    "()Z")),
                    CountingCompoundManager.class.getClassLoader());
            final CountingCompoundManager legacyManager = new CountingCompoundManager();
            final UndoableEdit legacyEdit = swingNamedEdit("Legacy Edit", true);
            legacyManager.addEdit(legacyEdit);
            assertSwingMetadataEpochInvalidationAndHit(legacyManager, legacyEdit, legacyResolver, false);

            final VerifiedMemberResolver standardResolver = EditorSwingHistorySliceLoader.loadForVersion(
                            "5.3.05", EditorHistorySnapshotProviderTest.class.getClassLoader())
                    .orElseThrow();
            final UndoManager standardManager = new UndoManager();
            final UndoableEdit standardEdit = swingNamedEdit("Standard Edit", true);
            standardManager.addEdit(standardEdit);
            assertSwingMetadataEpochInvalidationAndHit(standardManager, standardEdit, standardResolver, true);
        } finally {
            restoreVerificationDirForSwingTest(prevDir);
        }
    }

    private static void assertSwingMetadataEpochInvalidationAndHit(
            final Object manager,
            final UndoableEdit edit,
            final VerifiedMemberResolver swingResolver,
            final boolean recordShadow) {
        final HistoryAction action = new HistoryAction(
                HistoryAction.Kind.SET_PARAMETER_VALUE,
                "PARAMETER",
                "ParamSwingX",
                "value",
                Optional.of("1.0"),
                Optional.of("2.0"),
                HistoryAction.DetailLevel.FULL);
        final SwingUndoDecoderRegistry.SwingDecodeResult initialDecode = new SwingUndoDecoderRegistry.SwingDecodeResult(
                "SWING.TEST",
                true,
                "SWING.TEST",
                HistoryEntryDetail.fromAction("SWING.TEST", action, HistoryOrigin.hostUnattributed()),
                true,
                false);
        EditorHistoryMetadataRegistry.registerObservedSwing(edit, initialDecode);

        final EditorHistorySnapshotProvider provider = new EditorHistorySnapshotProvider(Optional::empty, () -> 44L);
        if (recordShadow) {
            provider.recordShadowSwingAddEdit(manager, edit);
        }

        // First projection populates cache
        final HistorySnapshot first = provider.swingSnapshot(manager, swingResolver);
        assertEquals(HistorySnapshot.Availability.AVAILABLE, first.availability());
        assertEquals(1, first.entries().size());
        assertEquals(1L, provider.swingProjectCount());
        assertTrue(first.entries().get(0).action().isEmpty());

        // Unchanged metadata epoch hits cache
        final HistorySnapshot hit1 = provider.swingSnapshot(manager, swingResolver);
        assertSame(first, hit1);
        assertEquals(1L, provider.swingProjectCount());

        // register() bumps metadataEpoch with unchanged stack pointers -> must invalidate and expose action
        EditorHistoryMetadataRegistry.register(edit, action);

        final HistorySnapshot afterRegister = provider.swingSnapshot(manager, swingResolver);
        assertEquals(HistorySnapshot.Availability.AVAILABLE, afterRegister.availability());
        assertEquals(2L, provider.swingProjectCount());
        assertEquals(first.revision() + 1, afterRegister.revision());
        assertEquals(Optional.of(action), afterRegister.entries().get(0).action());

        // Unchanged metadata epoch hits cache again
        final HistorySnapshot hit2 = provider.swingSnapshot(manager, swingResolver);
        assertSame(afterRegister, hit2);
        assertEquals(2L, provider.swingProjectCount());

        // registerDetail() bumps metadataEpoch -> invalidates cache, preserves revision when entries unchanged
        EditorHistoryMetadataRegistry.registerDetail(
                edit, HistoryEntryDetail.labelOnly("Detail Note", HistoryOrigin.hostUnattributed(), "test.detail"));
        final HistorySnapshot afterDetail = provider.swingSnapshot(manager, swingResolver);
        assertEquals(3L, provider.swingProjectCount());
        assertSame(afterRegister, afterDetail);

        // Cache hits again after metadataEpoch re-sync
        final HistorySnapshot hit3 = provider.swingSnapshot(manager, swingResolver);
        assertSame(afterRegister, hit3);
        assertEquals(3L, provider.swingProjectCount());

        // recordSwingUndoTransition() bumps metadataEpoch -> invalidates cache
        EditorHistoryMetadataRegistry.recordSwingUndoTransition();
        final HistorySnapshot afterTransition = provider.swingSnapshot(manager, swingResolver);
        assertEquals(4L, provider.swingProjectCount());
        assertSame(afterRegister, afterTransition);

        // Cache hits again once metadataEpoch is stable
        final HistorySnapshot hit4 = provider.swingSnapshot(manager, swingResolver);
        assertSame(afterRegister, hit4);
        assertEquals(4L, provider.swingProjectCount());
    }

    private static UndoableEdit swingNamedEdit(final String name, final boolean significant) {
        return new AbstractUndoableEdit() {
            @Override
            public String getPresentationName() {
                return name;
            }

            @Override
            public boolean isSignificant() {
                return significant;
            }
        };
    }

    private static String configureVerificationDirForSwingTest() {
        final String prevDir = System.getProperty("turboism.test.verificationDir");
        if (prevDir == null || prevDir.isBlank()) {
            java.nio.file.Path dir = java.nio.file.Path.of("build/generated/verification")
                    .toAbsolutePath()
                    .normalize();
            if (!java.nio.file.Files.isDirectory(dir)) {
                dir = java.nio.file.Path.of("../build/generated/verification")
                        .toAbsolutePath()
                        .normalize();
            }
            System.setProperty("turboism.test.verificationDir", dir.toString());
        }
        return prevDir;
    }

    private static void restoreVerificationDirForSwingTest(final String prevDir) {
        if (prevDir == null) {
            System.clearProperty("turboism.test.verificationDir");
        } else {
            System.setProperty("turboism.test.verificationDir", prevDir);
        }
    }
}
