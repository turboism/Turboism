package dev.turboism.plugin.acp.session;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.sdk.cubism.history.CubismHistory;
import dev.turboism.sdk.cubism.history.HistoryEntry;
import dev.turboism.sdk.cubism.history.HistoryEntryId;
import dev.turboism.sdk.cubism.history.HistoryMoveResult;
import dev.turboism.sdk.cubism.history.HistorySnapshot;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

final class TurnCheckpointTest {

    @Test
    void captureRecordsEntriesAndSummarizesDistinctLabels() {
        final List<HistoryEntry> beforeEntries = List.of(entry(0, "Init", "e0"));
        final List<HistoryEntry> afterEntries = List.of(
                entry(0, "Init", "e0"),
                entry(1, "Set Parameter", "e1"),
                entry(2, "Move Deformer", "e2"),
                entry(3, "Set Parameter", "e3"),
                entry(4, "Edit Mesh", "e4"),
                entry(5, "Bind ArtMesh", "e5"));
        final HistorySnapshot before = snapshot(1, 1, 1, beforeEntries, "doc-1", "mgr-1");
        final HistorySnapshot after = snapshot(1, 6, 6, afterEntries, "doc-1", "mgr-1");
        final CubismHistory history = bindingHistory("doc-1", "mgr-1");

        final TurnCheckpoint checkpoint =
                TurnCheckpoint.capture(history, before, after).orElseThrow();
        assertEquals(1, checkpoint.startPosition());
        assertEquals(6, checkpoint.endPosition());
        assertEquals(5, checkpoint.stepCount());
        assertEquals("Set Parameter, Move Deformer, Edit Mesh…", checkpoint.labelsSummary(3));
        assertTrue(checkpoint.hasStableEntryIds());
        assertEquals("e0", checkpoint.anchorEntryId());
        assertEquals(List.of("e1", "e2", "e3", "e4", "e5"), checkpoint.expectedEntryIds());
    }

    @Test
    void unstableEntryIdsFailClosedAndRejectRollback() {
        final List<HistoryEntry> beforeEntries = List.of(entryWithoutId(0, "Init"));
        final List<HistoryEntry> afterEntries = List.of(entryWithoutId(0, "Init"), entryWithoutId(1, "Set Parameter"));
        final HistorySnapshot before = snapshot(1, 1, 1, beforeEntries, "doc-1", "mgr-1");
        final HistorySnapshot after = snapshot(1, 2, 2, afterEntries, "doc-1", "mgr-1");
        final CubismHistory history = bindingHistory("doc-1", "mgr-1");

        final TurnCheckpoint checkpoint =
                TurnCheckpoint.capture(history, before, after).orElseThrow();
        assertFalse(checkpoint.hasStableEntryIds());
        assertFalse(checkpoint.matchesEntrySequence(after));
        final TurnCheckpointState state = checkpoint.evaluate(history, after, false);
        assertEquals(TurnCheckpointState.Status.INVALIDATED, state.status());
        assertEquals(TurnCheckpointState.InvalidationReason.DIVERGED, state.invalidationReason());
        assertFalse(state.actionable());
    }

    @Test
    void anchorEntryMismatchFailsClosed() {
        final List<HistoryEntry> beforeEntries = List.of(entry(0, "Base", "e0"));
        final List<HistoryEntry> afterEntries = List.of(entry(0, "Base", "e0"), entry(1, "Edit", "e1"));
        final HistorySnapshot before = snapshot(1, 1, 1, beforeEntries, "doc-1", "mgr-1");
        final HistorySnapshot after = snapshot(1, 2, 2, afterEntries, "doc-1", "mgr-1");
        final CubismHistory history = bindingHistory("doc-1", "mgr-1");
        final TurnCheckpoint checkpoint =
                TurnCheckpoint.capture(history, before, after).orElseThrow();

        final HistorySnapshot shiftedAnchor = snapshot(
                1, 3, 2, List.of(entry(0, "Other Base", "e0-other"), entry(1, "Edit", "e1")), "doc-1", "mgr-1");
        assertFalse(checkpoint.matchesEntrySequence(shiftedAnchor));
        final TurnCheckpointState state = checkpoint.evaluate(history, shiftedAnchor, false);
        assertEquals(TurnCheckpointState.Status.INVALIDATED, state.status());
        assertEquals(TurnCheckpointState.InvalidationReason.DIVERGED, state.invalidationReason());
    }

    @Test
    void captureFailsClosedWhenUnavailableOrUnchangedOrMismatchedBinding() {
        final HistorySnapshot before = snapshot(1, 1, 1, List.of(entry(0, "Init", "e0")), "doc-1", "mgr-1");
        final HistorySnapshot samePos = snapshot(1, 2, 1, List.of(entry(0, "Init", "e0")), "doc-1", "mgr-1");
        final HistorySnapshot otherDoc =
                snapshot(1, 2, 2, List.of(entry(0, "Init", "e0"), entry(1, "Edit", "e1")), "doc-2", "mgr-2");
        final HistorySnapshot otherGen =
                snapshot(2, 2, 2, List.of(entry(0, "Init", "e0"), entry(1, "Edit", "e1")), "doc-1", "mgr-1");
        final HistorySnapshot validAfter =
                snapshot(1, 2, 2, List.of(entry(0, "Init", "e0"), entry(1, "Edit", "e1")), "doc-1", "mgr-1");

        assertTrue(TurnCheckpoint.capture(bindingHistory("doc-1", "mgr-1"), HistorySnapshot.unavailable(), validAfter)
                .isEmpty());
        assertTrue(TurnCheckpoint.capture(bindingHistory("doc-1", "mgr-1"), before, HistorySnapshot.unavailable())
                .isEmpty());
        assertTrue(TurnCheckpoint.capture(bindingHistory("doc-1", "mgr-1"), before, samePos)
                .isEmpty());
        assertTrue(TurnCheckpoint.capture(bindingHistory("doc-2", "mgr-2"), before, otherDoc)
                .isEmpty());
        assertTrue(TurnCheckpoint.capture(bindingHistory("doc-1", "mgr-1"), before, otherGen)
                .isEmpty());
        assertTrue(TurnCheckpoint.capture(bindingHistory("doc-other", "mgr-other"), before, validAfter)
                .isEmpty());
    }

    @Test
    void evaluateTransitionsAcrossReadyRolledBackSubsequentEditsAndInvalidationReasons() {
        final List<HistoryEntry> base = List.of(entry(0, "Base", "e0"));
        final List<HistoryEntry> afterTurn =
                List.of(entry(0, "Base", "e0"), entry(1, "Edit A", "e1"), entry(2, "Edit B", "e2"));
        final HistorySnapshot before = snapshot(1, 1, 1, base, "doc-1", "mgr-1");
        final HistorySnapshot after = snapshot(1, 3, 3, afterTurn, "doc-1", "mgr-1");
        final CubismHistory history = bindingHistory("doc-1", "mgr-1");
        final TurnCheckpoint checkpoint =
                TurnCheckpoint.capture(history, before, after).orElseThrow();

        final TurnCheckpointState ready = checkpoint.evaluate(history, after, false);
        assertEquals(TurnCheckpointState.Status.READY, ready.status());
        assertTrue(ready.actionable());

        final TurnCheckpointState busy = checkpoint.evaluate(history, after, true);
        assertEquals(TurnCheckpointState.Status.READY, busy.status());
        assertFalse(busy.actionable());

        final HistorySnapshot undone = snapshot(1, 4, 1, afterTurn, "doc-1", "mgr-1");
        final TurnCheckpointState rolledBack = checkpoint.evaluate(history, undone, false);
        assertEquals(TurnCheckpointState.Status.ROLLED_BACK, rolledBack.status());
        assertTrue(rolledBack.actionable());

        final List<HistoryEntry> withManual = new ArrayList<>(afterTurn);
        withManual.add(entry(3, "Manual 1", "e3"));
        withManual.add(entry(4, "Manual 2", "e4"));
        final HistorySnapshot afterManual = snapshot(1, 5, 5, withManual, "doc-1", "mgr-1");
        final TurnCheckpointState subsequent = checkpoint.evaluate(history, afterManual, false);
        assertEquals(TurnCheckpointState.Status.SUBSEQUENT_EDITS, subsequent.status());
        assertEquals(2, subsequent.subsequentSteps());
        assertTrue(subsequent.actionable());

        final List<HistoryEntry> forked =
                List.of(entry(0, "Base", "e0"), entry(1, "Edit A", "e1"), entry(2, "Forked Edit", "e2-forked"));
        final TurnCheckpointState diverged =
                checkpoint.evaluate(history, snapshot(1, 6, 3, forked, "doc-1", "mgr-1"), false);
        assertEquals(TurnCheckpointState.Status.INVALIDATED, diverged.status());
        assertEquals(TurnCheckpointState.InvalidationReason.DIVERGED, diverged.invalidationReason());
        assertFalse(diverged.actionable());

        final TurnCheckpointState cursorBefore =
                checkpoint.evaluate(history, snapshot(1, 7, 0, afterTurn, "doc-1", "mgr-1"), false);
        assertEquals(TurnCheckpointState.Status.INVALIDATED, cursorBefore.status());
        assertEquals(TurnCheckpointState.InvalidationReason.CURSOR_BEFORE_TURN, cursorBefore.invalidationReason());

        final TurnCheckpointState docChanged = checkpoint.evaluate(
                bindingHistory("doc-2", "mgr-2"), snapshot(1, 3, 3, afterTurn, "doc-2", "mgr-2"), false);
        assertEquals(TurnCheckpointState.Status.INVALIDATED, docChanged.status());
        assertEquals(TurnCheckpointState.InvalidationReason.DOCUMENT_CHANGED, docChanged.invalidationReason());

        final TurnCheckpointState unavailable = checkpoint.evaluate(history, HistorySnapshot.unavailable(), false);
        assertEquals(TurnCheckpointState.Status.INVALIDATED, unavailable.status());
        assertEquals(TurnCheckpointState.InvalidationReason.UNAVAILABLE, unavailable.invalidationReason());
    }

    private static HistoryEntry entry(final int index, final String label, final String id) {
        return new HistoryEntry(
                index, label, true, Optional.empty(), Optional.of(new HistoryEntryId(id)), Optional.empty());
    }

    private static HistoryEntry entryWithoutId(final int index, final String label) {
        return new HistoryEntry(index, label, true, Optional.empty(), Optional.empty(), Optional.empty());
    }

    private static HistorySnapshot snapshot(
            final long generation,
            final long revision,
            final int position,
            final List<HistoryEntry> entries,
            final String docId,
            final String mgrId) {
        return new HistorySnapshot(
                HistorySnapshot.Availability.AVAILABLE,
                generation,
                revision,
                position,
                entries,
                position > 0,
                position < entries.size(),
                docId,
                mgrId);
    }

    private static CubismHistory bindingHistory(final String docId, final String mgrId) {
        return new CubismHistory() {
            @Override
            public HistorySnapshot snapshot() {
                return HistorySnapshot.unavailable();
            }

            @Override
            public HistoryMoveResult moveTo(
                    final long expectedGeneration, final long expectedRevision, final int position) {
                return new HistoryMoveResult(HistoryMoveResult.Outcome.UNAVAILABLE, snapshot(), Optional.empty());
            }

            @Override
            public boolean isCurrentBinding(final HistorySnapshot snapshot) {
                return snapshot != null
                        && snapshot.availability() == HistorySnapshot.Availability.AVAILABLE
                        && docId.equals(snapshot.documentBindingId())
                        && mgrId.equals(snapshot.managerBindingId());
            }
        };
    }
}
