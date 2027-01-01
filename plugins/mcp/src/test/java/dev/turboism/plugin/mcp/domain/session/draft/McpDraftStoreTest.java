package dev.turboism.plugin.mcp.domain.session.draft;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.plugin.mcp.domain.common.McpTransactionDomain;
import dev.turboism.plugin.mcp.support.McpExpectedState;
import dev.turboism.plugin.mcp.support.McpOperationEffect;
import dev.turboism.sdk.cubism.DocumentKind;
import dev.turboism.sdk.cubism.event.HistoryLifecycleEvent;
import dev.turboism.sdk.cubism.event.ProjectDocumentLifecycleEvent;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;

final class McpDraftStoreTest {

    private static final McpExpectedState.Snapshot BASE_STATE = new McpExpectedState.Snapshot("doc-1", "model-1", 1, 5);

    @Test
    void assignsMonotonicSequencesAndIsolatesDraftsBySession() {
        final McpDraftStore store = new McpDraftStore();
        final McpDraftStore.Draft first = store.create("session-a", BASE_STATE, "First", 128);
        final McpDraftStore.Draft second = store.create("session-b", BASE_STATE, "Second", 128);

        assertEquals(1L, first.draftSequence());
        assertEquals(2L, second.draftSequence());
        assertEquals(first.draftId(), store.get(first.draftId(), "session-a").draftId());
        assertThrows(NoSuchElementException.class, () -> store.get(first.draftId(), "session-b"));
        assertThrows(NoSuchElementException.class, () -> store.cancel(first.draftId(), "session-b"));
        assertFalse(store.removeIfPublished(first.draftId(), "session-b"));
    }

    @Test
    void prunesExpiredDraftsLazilyOnAccessAndReclaimsByteBudget() {
        final AtomicLong clock = new AtomicLong(1_000L);
        final McpDraftStore store = new McpDraftStore(clock::get);

        final McpDraftStore.Draft draft = store.create("session-a", BASE_STATE, "Trial", 512);
        assertEquals(1, store.size());
        assertEquals(512, store.totalBytes());

        clock.addAndGet(McpDraftStore.TTL_NANOS - 1L);
        assertEquals(draft.draftId(), store.get(draft.draftId(), "session-a").draftId());

        clock.addAndGet(1L);
        assertThrows(NoSuchElementException.class, () -> store.get(draft.draftId(), "session-a"));
        assertEquals(0, store.size());
        assertEquals(0, store.totalBytes());
    }

    @Test
    void enforcesPerSessionTotalStepAndByteBudgets() {
        final McpDraftStore store = new McpDraftStore();
        for (int i = 0; i < McpDraftStore.MAX_DRAFTS_PER_SESSION; i++) {
            store.create("session-a", BASE_STATE, "Draft " + i, 64);
        }
        assertThrows(
                McpDraftStore.BudgetExceededException.class,
                () -> store.create("session-a", BASE_STATE, "Overflow", 64));

        // Another session can still allocate until MAX_TOTAL_DRAFTS.
        final McpDraftStore.Draft draftB = store.create("session-b", BASE_STATE, "Draft B", 64);
        assertThrows(
                McpDraftStore.BudgetExceededException.class,
                () -> store.stage(
                        draftB.draftId(), "session-b", List.of(dummyStep("s1")), McpDraftStore.MAX_DRAFT_BYTES));

        final List<McpTransactionDomain.StepPlan> tooMany = java.util.stream.IntStream.range(
                        0, McpDraftStore.MAX_STEPS_PER_DRAFT + 1)
                .mapToObj(i -> dummyStep("s" + i))
                .toList();
        assertThrows(
                McpDraftStore.BudgetExceededException.class,
                () -> store.stage(draftB.draftId(), "session-b", tooMany, 128));
    }

    @Test
    void dropSessionReleasesOnlyTargetSessionDrafts() {
        final McpDraftStore store = new McpDraftStore();
        final McpDraftStore.Draft a1 = store.create("session-a", BASE_STATE, "A1", 200);
        store.create("session-a", BASE_STATE, "A2", 300);
        final McpDraftStore.Draft b1 = store.create("session-b", BASE_STATE, "B1", 400);

        assertEquals(3, store.size());
        assertEquals(900, store.totalBytes());

        store.dropSession("session-a");

        assertEquals(1, store.size());
        assertEquals(400, store.totalBytes());
        assertThrows(NoSuchElementException.class, () -> store.get(a1.draftId(), "session-a"));
        assertEquals(b1.draftId(), store.get(b1.draftId(), "session-b").draftId());
    }

    @Test
    void historyLifecycleEventsInvalidateOpenDraftsExceptActivePublisher() {
        final McpDraftStore store = new McpDraftStore();
        final McpDraftStore.Draft publishing = store.create("session-a", BASE_STATE, "Publishing", 64);
        final McpDraftStore.Draft bystander = store.create("session-b", BASE_STATE, "Bystander", 64);

        // Before and failed After do not mark stale.
        store.onHistoryLifecycle(new HistoryLifecycleEvent.Before(HistoryLifecycleEvent.Kind.RECORD, Optional.empty()));
        store.onHistoryLifecycle(new HistoryLifecycleEvent.After(HistoryLifecycleEvent.Kind.UNDO, false, 5, 5));
        assertFalse(store.get(publishing.draftId(), "session-a").stale());
        assertFalse(store.get(bystander.draftId(), "session-b").stale());

        // Active publisher is exempted from its own transaction event; bystander becomes stale.
        store.beginPublish(publishing.draftId());
        try {
            store.onHistoryLifecycle(new HistoryLifecycleEvent.On(HistoryLifecycleEvent.Kind.TRANSACTION, 6, 6));
        } finally {
            store.endPublish(publishing.draftId());
        }
        assertFalse(store.get(publishing.draftId(), "session-a").stale());
        assertTrue(store.get(bystander.draftId(), "session-b").stale());

        // Subsequent external Undo invalidates remaining open drafts.
        store.onHistoryLifecycle(new HistoryLifecycleEvent.After(HistoryLifecycleEvent.Kind.UNDO, true, 6, 5));
        assertTrue(store.get(publishing.draftId(), "session-a").stale());
        assertThrows(
                McpDraftStore.StaleDraftException.class,
                () -> store.stage(publishing.draftId(), "session-a", List.of(dummyStep("s1")), 32));
    }

    @Test
    void documentLifecycleEventsInvalidateMatchingDraftsOnSwitchAndCloseButNotSave() {
        final McpDraftStore store = new McpDraftStore();
        final McpDraftStore.Draft doc1 = store.create("session-a", BASE_STATE, "Doc1", 64);
        final McpDraftStore.Draft doc2 =
                store.create("session-a", new McpExpectedState.Snapshot("doc-2", "model-2", 1, 0), "Doc2", 64);

        // SAVE does not invalidate drafts.
        store.onProjectDocumentLifecycle(new ProjectDocumentLifecycleEvent.After(
                ProjectDocumentLifecycleEvent.Operation.SAVE,
                true,
                Optional.of("doc-1"),
                Optional.of(DocumentKind.MODEL)));
        assertFalse(store.get(doc1.draftId(), "session-a").stale());
        assertFalse(store.get(doc2.draftId(), "session-a").stale());

        // SWITCH_ACTIVE to doc-1 invalidates doc-2, leaving doc-1 fresh.
        store.onProjectDocumentLifecycle(new ProjectDocumentLifecycleEvent.On(
                ProjectDocumentLifecycleEvent.Operation.SWITCH_ACTIVE,
                Optional.of("doc-1"),
                Optional.of(DocumentKind.MODEL)));
        assertFalse(store.get(doc1.draftId(), "session-a").stale());
        assertTrue(store.get(doc2.draftId(), "session-a").stale());

        // CLOSE of doc-1 invalidates doc-1.
        store.onProjectDocumentLifecycle(new ProjectDocumentLifecycleEvent.After(
                ProjectDocumentLifecycleEvent.Operation.CLOSE,
                true,
                Optional.of("doc-1"),
                Optional.of(DocumentKind.MODEL)));
        assertTrue(store.get(doc1.draftId(), "session-a").stale());
    }

    @Test
    void draftSequenceIncrementsPerStageAndResetAndEnforcesCas() {
        final McpDraftStore store = new McpDraftStore();
        final McpDraftStore.Draft created = store.create("session-a", BASE_STATE, "CAS Draft", 64);
        final long seq0 = created.draftSequence();

        final McpDraftStore.Draft staged1 =
                store.stage(created.draftId(), "session-a", List.of(dummyStep("s1")), 32, seq0);
        assertEquals(seq0 + 1, staged1.draftSequence());
        assertEquals(1, staged1.steps().size());

        // Mismatched expectedDraftSequence rejects without mutating the draft.
        final McpDraftStore.StaleDraftSequenceException stageMismatch = assertThrows(
                McpDraftStore.StaleDraftSequenceException.class,
                () -> store.stage(created.draftId(), "session-a", List.of(dummyStep("s2")), 32, seq0));
        assertEquals(seq0, stageMismatch.expectedSequence());
        assertEquals(seq0 + 1, stageMismatch.actualSequence());
        assertEquals(1, store.get(created.draftId(), "session-a").steps().size());

        // resetFromBaseline clears steps and increments draftSequence.
        final McpDraftStore.Draft cleared =
                store.resetFromBaseline(created.draftId(), "session-a", List.of(), 0, seq0 + 1);
        assertEquals(seq0 + 2, cleared.draftSequence());
        assertTrue(cleared.steps().isEmpty());
        assertEquals(64, store.totalBytes());

        // resetFromBaseline with replacement steps replaces atomically and increments draftSequence.
        final McpDraftStore.Draft replaced = store.resetFromBaseline(
                created.draftId(), "session-a", List.of(dummyStep("r1"), dummyStep("r2")), 80, seq0 + 2);
        assertEquals(seq0 + 3, replaced.draftSequence());
        assertEquals(2, replaced.steps().size());
        assertEquals(144, store.totalBytes());

        // get() with mismatched expectedDraftSequence throws StaleDraftSequenceException.
        final McpDraftStore.StaleDraftSequenceException getMismatch = assertThrows(
                McpDraftStore.StaleDraftSequenceException.class,
                () -> store.get(created.draftId(), "session-a", seq0 + 2));
        assertEquals(seq0 + 3, getMismatch.actualSequence());
    }

    @Test
    void beginPreviewSuppressesTransientHistoryEventsWithoutMarkingDraftsStale() {
        final McpDraftStore store = new McpDraftStore();
        final McpDraftStore.Draft previewing = store.create("session-a", BASE_STATE, "Previewing", 64);
        final McpDraftStore.Draft sibling = store.create("session-b", BASE_STATE, "Sibling", 64);

        store.beginPreview(previewing.draftId());
        try {
            store.onHistoryLifecycle(new HistoryLifecycleEvent.On(HistoryLifecycleEvent.Kind.TRANSACTION, 6, 6));
            store.onHistoryLifecycle(new HistoryLifecycleEvent.After(HistoryLifecycleEvent.Kind.UNDO, true, 6, 5));
        } finally {
            store.endPreview(previewing.draftId());
        }
        assertFalse(store.get(previewing.draftId(), "session-a").stale());
        assertFalse(store.get(sibling.draftId(), "session-b").stale());

        // After preview ends, real external history events mark drafts stale.
        store.onHistoryLifecycle(new HistoryLifecycleEvent.After(HistoryLifecycleEvent.Kind.UNDO, true, 5, 4));
        assertTrue(store.get(previewing.draftId(), "session-a").stale());
        assertTrue(store.get(sibling.draftId(), "session-b").stale());
    }

    private static McpTransactionDomain.StepPlan dummyStep(final String id) {
        return new McpTransactionDomain.StepPlan(
                id,
                "turboism.fixture.write",
                Map.of(),
                new McpTransactionDomain.ToolDescriptor(McpOperationEffect.UNDOABLE_WRITE, true, Map.of(), Map.of()));
    }
}
