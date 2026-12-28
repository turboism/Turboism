package dev.turboism.adapter.cubism.editor.history;

import java.util.List;
import javax.swing.undo.UndoableEdit;

/**
 * Event-driven weak-reference shadow edit stack for standard {@link javax.swing.undo.UndoManager}
 * instances so snapshot projection requires zero reflection on JDK {@code CompoundEdit.edits}.
 */
final class HistoryShadowUndoStack {
    record ShadowSummary(int entryCount, int position, Object tip) {}

    record ShadowSnapshot(List<Object> edits, int position) {}

    private final SwingUndoShadowStack stack = new SwingUndoShadowStack(true);

    void onAddEdit(final Object edit, final int limit, final SwingUndoBridge.EventState eventState) {
        stack.pruneExpiredIfNeeded();
        if (limit == 0) {
            onDiscardAll();
            return;
        }
        // Evaluate external liveness before mutating the redo tail or cursor so hostile edits
        // cannot leave the shadow stack in a partially mutated state.
        final Object tail = stack.peekTail();
        final Boolean incomingAlive = resolveIncomingAlive(edit, eventState);
        final Boolean tailAlive = (edit instanceof UndoableEdit && tail instanceof UndoableEdit last && last != edit)
                ? resolveTailAlive(last, eventState)
                : null;
        stack.applyAddEdit(edit, tail, incomingAlive, tailAlive, limit);
    }

    void onUndo(final int limit, final boolean pruneDead) {
        stack.onUndo(limit, pruneDead);
    }

    void onRedo(final int limit, final boolean pruneDead) {
        stack.onRedo(limit, pruneDead);
    }

    int onUndoOrRedo(
            final int limit,
            final boolean canUndo,
            final boolean canRedo,
            final String undoPresentationName,
            final String redoPresentationName,
            final boolean pruneDead) {
        return stack.onUndoOrRedo(limit, canUndo, canRedo, undoPresentationName, redoPresentationName, pruneDead);
    }

    void onDiscardAll() {
        stack.clear();
    }

    ShadowSummary summary(final boolean canUndo, final boolean canRedo, final int limit, final boolean pruneDead) {
        stack.pruneExpiredIfNeeded();
        if (pruneDead) {
            stack.pruneDeadPreviouslyAliveEntries();
        }
        stack.trimForLimit(limit);
        final int size = stack.size();
        final int pos = stack.reconcileCursor(canUndo, canRedo);
        final Object tip = pos > 0 && pos <= size ? stack.editAt(pos - 1) : null;
        return new ShadowSummary(size, pos, tip);
    }

    ShadowSnapshot snapshot(final boolean canUndo, final boolean canRedo, final int limit, final boolean pruneDead) {
        stack.drainQueueAndPruneExpired();
        if (pruneDead) {
            stack.pruneDeadPreviouslyAliveEntries();
        }
        stack.trimForLimit(limit);
        final List<Object> live = stack.liveEdits();
        final int pos = reconcileLivePosition(live, stack.cursor(), canUndo, canRedo);
        stack.setCursor(pos);
        return new ShadowSnapshot(List.copyOf(live), pos);
    }

    private static int reconcileLivePosition(
            final List<Object> live, final int currentCursor, final boolean canUndo, final boolean canRedo) {
        final int size = live.size();
        if (size == 0) {
            return 0;
        }
        final int pos = Math.max(0, Math.min(currentCursor, size));
        if (!canUndo) {
            return findLiveSignificantIndexBefore(live, pos) < 0 ? pos : 0;
        }
        if (!canRedo) {
            return findLiveSignificantIndexAtOrAfter(live, pos) < 0 ? pos : size;
        }
        if (findLiveSignificantIndexBefore(live, pos) < 0) {
            final int firstSignificant = findLiveSignificantIndexAtOrAfter(live, 0);
            return firstSignificant >= 0 ? firstSignificant + 1 : pos;
        }
        if (findLiveSignificantIndexAtOrAfter(live, pos) < 0) {
            final int lastSignificant = findLiveSignificantIndexBefore(live, size);
            return lastSignificant >= 0 ? lastSignificant : pos;
        }
        return pos;
    }

    private static int findLiveSignificantIndexBefore(final List<Object> live, final int position) {
        for (int i = Math.min(position, live.size()) - 1; i >= 0; i--) {
            if (SwingUndoShadowStack.isSignificantEdit(live.get(i))) {
                return i;
            }
        }
        return -1;
    }

    private static int findLiveSignificantIndexAtOrAfter(final List<Object> live, final int position) {
        final int size = live.size();
        for (int i = Math.max(0, position); i < size; i++) {
            if (SwingUndoShadowStack.isSignificantEdit(live.get(i))) {
                return i;
            }
        }
        return -1;
    }

    private static Boolean resolveIncomingAlive(final Object edit, final SwingUndoBridge.EventState eventState) {
        if (eventState != null) {
            return eventState.editAlive();
        }
        return edit instanceof UndoableEdit incoming ? SwingUndoShadowStack.safeIsAlive(incoming) : null;
    }

    private static Boolean resolveTailAlive(final UndoableEdit tail, final SwingUndoBridge.EventState eventState) {
        if (eventState != null && eventState.peer() == tail) {
            return eventState.peerAlive();
        }
        return SwingUndoShadowStack.safeIsAlive(tail);
    }
}
