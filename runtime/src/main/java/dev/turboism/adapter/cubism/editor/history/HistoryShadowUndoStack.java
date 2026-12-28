package dev.turboism.adapter.cubism.editor.history;

import dev.turboism.core.runtime.work.FatalErrors;
import java.lang.ref.ReferenceQueue;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import javax.swing.undo.UndoableEdit;

/**
 * Event-driven weak-reference shadow edit stack for standard {@link javax.swing.undo.UndoManager}
 * instances so snapshot projection requires zero reflection on JDK {@code CompoundEdit.edits}.
 */
final class HistoryShadowUndoStack {
    static final int MAX_UNBOUNDED_SHADOW_EDITS = 256;

    record ShadowSummary(int entryCount, int position, Object tip) {}

    record ShadowSnapshot(List<Object> edits, int position) {}

    private static final class ShadowEntry extends WeakReference<Object> {
        private final boolean pruneIfDead;

        private ShadowEntry(final Object referent, final ReferenceQueue<Object> queue, final boolean pruneIfDead) {
            super(referent, queue);
            this.pruneIfDead = pruneIfDead;
        }
    }

    private static final class ReconciliationIndex {
        private final Object[] liveEdits;
        private final int[] prevSig;
        private final int[] nextSig;
        private final String[] undoNames;
        private final boolean[] undoNameLoaded;
        private final String[] redoNames;
        private final boolean[] redoNameLoaded;

        private ReconciliationIndex(final List<ShadowEntry> edits) {
            final int size = edits.size();
            this.liveEdits = new Object[size];
            final boolean[] significant = new boolean[size];
            for (int i = 0; i < size; i++) {
                final Object edit = edits.get(i).get();
                liveEdits[i] = edit;
                significant[i] = edit != null && isSignificantEdit(edit);
            }
            this.prevSig = new int[size + 1];
            int lastSig = -1;
            prevSig[0] = -1;
            for (int i = 0; i < size; i++) {
                if (significant[i]) {
                    lastSig = i;
                }
                prevSig[i + 1] = lastSig;
            }
            this.nextSig = new int[size + 1];
            int upcomingSig = -1;
            nextSig[size] = -1;
            for (int i = size - 1; i >= 0; i--) {
                if (significant[i]) {
                    upcomingSig = i;
                }
                nextSig[i] = upcomingSig;
            }
            this.undoNames = new String[size];
            this.undoNameLoaded = new boolean[size];
            this.redoNames = new String[size];
            this.redoNameLoaded = new boolean[size];
        }

        private boolean matches(
                final int pos,
                final boolean canUndo,
                final boolean canRedo,
                final String undoPresentationName,
                final String redoPresentationName) {
            final int undoIndex = prevSig[pos];
            final int redoIndex = nextSig[pos];
            if ((undoIndex >= 0) != canUndo || (redoIndex >= 0) != canRedo) {
                return false;
            }
            if (canUndo && undoPresentationName != null) {
                final String editUndoName = undoPresentationNameAt(undoIndex);
                if (editUndoName != null && !undoPresentationName.equals(editUndoName)) {
                    return false;
                }
            }
            if (canRedo && redoPresentationName != null) {
                final String editRedoName = redoPresentationNameAt(redoIndex);
                if (editRedoName != null && !redoPresentationName.equals(editRedoName)) {
                    return false;
                }
            }
            return true;
        }

        private String undoPresentationNameAt(final int index) {
            if (!undoNameLoaded[index]) {
                undoNameLoaded[index] = true;
                if (liveEdits[index] instanceof UndoableEdit undoEdit) {
                    undoNames[index] = safeEditUndoPresentationName(undoEdit);
                }
            }
            return undoNames[index];
        }

        private String redoPresentationNameAt(final int index) {
            if (!redoNameLoaded[index]) {
                redoNameLoaded[index] = true;
                if (liveEdits[index] instanceof UndoableEdit redoEdit) {
                    redoNames[index] = safeEditRedoPresentationName(redoEdit);
                }
            }
            return redoNames[index];
        }
    }

    private final ReferenceQueue<Object> collected = new ReferenceQueue<>();
    private final List<ShadowEntry> edits = new ArrayList<>();
    private int cursor;

    void onAddEdit(final Object edit, final int limit, final SwingUndoBridge.EventState eventState) {
        pruneExpiredIfNeeded();
        if (limit == 0) {
            onDiscardAll();
            return;
        }
        // Evaluate external liveness before mutating the redo tail or cursor so hostile edits
        // cannot leave the shadow stack in a partially mutated state.
        final int effectiveSize = Math.min(cursor, edits.size());
        final Object tail = effectiveSize > 0 ? edits.get(effectiveSize - 1).get() : null;
        final Boolean incomingAlive = resolveIncomingAlive(edit, eventState);
        final Boolean tailAlive = (edit instanceof UndoableEdit && tail instanceof UndoableEdit last && last != edit)
                ? resolveTailAlive(last, eventState)
                : null;

        if (cursor < edits.size()) {
            edits.subList(cursor, edits.size()).clear();
        }
        if (edit instanceof UndoableEdit && tail instanceof UndoableEdit && tail != edit) {
            if (Boolean.FALSE.equals(incomingAlive) && !Boolean.FALSE.equals(tailAlive)) {
                // Incoming edit was absorbed in place by lastEdit.addEdit(edit).
                cursor = edits.size();
                trimForLimit(limit);
                return;
            }
            if (Boolean.FALSE.equals(tailAlive) && Boolean.TRUE.equals(incomingAlive)) {
                // Tail edit was replaced in place by edit.replaceEdit(lastEdit).
                edits.set(edits.size() - 1, new ShadowEntry(edit, collected, true));
                cursor = edits.size();
                trimForLimit(limit);
                return;
            }
        }
        edits.add(new ShadowEntry(edit, collected, !Boolean.FALSE.equals(incomingAlive)));
        cursor = edits.size();
        trimForLimit(limit);
    }

    void onUndo(final int limit, final boolean pruneDead) {
        pruneExpiredIfNeeded();
        if (pruneDead) {
            pruneDeadPreviouslyAliveEntries();
        }
        trimForLimit(limit);
        cursor = computeStepUndo(cursor);
    }

    void onRedo(final int limit, final boolean pruneDead) {
        pruneExpiredIfNeeded();
        if (pruneDead) {
            pruneDeadPreviouslyAliveEntries();
        }
        trimForLimit(limit);
        cursor = computeStepRedo(cursor);
    }

    int onUndoOrRedo(
            final int limit,
            final boolean canUndo,
            final boolean canRedo,
            final String undoPresentationName,
            final String redoPresentationName,
            final boolean pruneDead) {
        pruneExpiredIfNeeded();
        if (pruneDead) {
            pruneDeadPreviouslyAliveEntries();
        }
        trimForLimit(limit);
        final int previousCursor = cursor;
        final int candidateCursor = cursor >= edits.size() ? computeStepUndo(cursor) : computeStepRedo(cursor);
        final int reconciled = reconcileCursorWithManagerState(
                candidateCursor, canUndo, canRedo, undoPresentationName, redoPresentationName);
        cursor = reconciled;
        return cursor - previousCursor;
    }

    void onDiscardAll() {
        edits.clear();
        cursor = 0;
        while (collected.poll() != null) {
            // Drain stale reference notifications after discard.
        }
    }

    ShadowSummary summary(final boolean canUndo, final boolean canRedo, final int limit, final boolean pruneDead) {
        pruneExpiredIfNeeded();
        if (pruneDead) {
            pruneDeadPreviouslyAliveEntries();
        }
        trimForLimit(limit);
        final int size = edits.size();
        final int pos = reconcilePosition(cursor, canUndo, canRedo);
        cursor = pos;
        final Object tip = pos > 0 && pos <= size ? edits.get(pos - 1).get() : null;
        return new ShadowSummary(size, pos, tip);
    }

    ShadowSnapshot snapshot(final boolean canUndo, final boolean canRedo, final int limit, final boolean pruneDead) {
        while (collected.poll() != null) {
            // Drain queued notifications before compacting live references.
        }
        pruneExpired();
        if (pruneDead) {
            pruneDeadPreviouslyAliveEntries();
        }
        trimForLimit(limit);
        final List<Object> live = new ArrayList<>(edits.size());
        for (final ShadowEntry ref : edits) {
            final Object edit = ref.get();
            if (edit != null) {
                live.add(edit);
            }
        }
        final int pos = reconcileLivePosition(live, cursor, canUndo, canRedo);
        cursor = pos;
        return new ShadowSnapshot(List.copyOf(live), pos);
    }

    private int computeStepUndo(final int currentCursor) {
        final int target = findSignificantIndexBefore(Math.min(currentCursor, edits.size()));
        return target >= 0 ? target : currentCursor;
    }

    private int computeStepRedo(final int currentCursor) {
        final int target = findSignificantIndexAtOrAfter(Math.max(0, currentCursor));
        return target >= 0 ? target + 1 : currentCursor;
    }

    private void trimForLimit(final int limit) {
        if (limit == 0) {
            onDiscardAll();
            return;
        }
        if (limit < 0) {
            if (edits.size() > MAX_UNBOUNDED_SHADOW_EDITS) {
                final int removeCount = edits.size() - MAX_UNBOUNDED_SHADOW_EDITS;
                edits.subList(0, removeCount).clear();
                cursor = Math.max(0, cursor - removeCount);
            }
            return;
        }
        final int size = edits.size();
        if (size <= limit) {
            return;
        }
        final int halfLimit = limit / 2;
        int keepFrom = cursor - 1 - halfLimit;
        int keepTo = cursor - 1 + halfLimit;
        if (keepTo - keepFrom + 1 > limit) {
            keepFrom++;
        }
        if (keepFrom < 0) {
            keepTo -= keepFrom;
            keepFrom = 0;
        }
        if (keepTo >= size) {
            final int delta = size - keepTo - 1;
            keepTo += delta;
            keepFrom += delta;
        }
        if (keepTo + 1 < size) {
            edits.subList(keepTo + 1, size).clear();
        }
        if (keepFrom > 0) {
            edits.subList(0, keepFrom).clear();
            cursor = Math.max(0, cursor - keepFrom);
        }
        cursor = Math.min(cursor, edits.size());
    }

    private int reconcileCursorWithManagerState(
            final int candidateCursor,
            final boolean canUndo,
            final boolean canRedo,
            final String undoPresentationName,
            final String redoPresentationName) {
        final int size = edits.size();
        if (size == 0) {
            return 0;
        }
        final int clamped = Math.max(0, Math.min(candidateCursor, size));
        if (matchesSinglePosition(clamped, canUndo, canRedo, undoPresentationName, redoPresentationName)) {
            return clamped;
        }
        final ReconciliationIndex index = new ReconciliationIndex(edits);
        final int closestMatch = findClosestMatchingPosition(
                index, clamped, canUndo, canRedo, undoPresentationName, redoPresentationName);
        if (closestMatch >= 0) {
            return closestMatch;
        }
        return reconcilePosition(clamped, canUndo, canRedo);
    }

    private boolean matchesSinglePosition(
            final int pos,
            final boolean canUndo,
            final boolean canRedo,
            final String undoPresentationName,
            final String redoPresentationName) {
        final int undoIndex = findSignificantIndexBefore(pos);
        final int redoIndex = findSignificantIndexAtOrAfter(pos);
        if ((undoIndex >= 0) != canUndo || (redoIndex >= 0) != canRedo) {
            return false;
        }
        if (canUndo && undoPresentationName != null) {
            final Object undoTarget = edits.get(undoIndex).get();
            if (undoTarget instanceof UndoableEdit undoEdit) {
                final String editUndoName = safeEditUndoPresentationName(undoEdit);
                if (editUndoName != null && !undoPresentationName.equals(editUndoName)) {
                    return false;
                }
            }
        }
        if (canRedo && redoPresentationName != null) {
            final Object redoTarget = edits.get(redoIndex).get();
            if (redoTarget instanceof UndoableEdit redoEdit) {
                final String editRedoName = safeEditRedoPresentationName(redoEdit);
                if (editRedoName != null && !redoPresentationName.equals(editRedoName)) {
                    return false;
                }
            }
        }
        return true;
    }

    private int findClosestMatchingPosition(
            final ReconciliationIndex index,
            final int preferred,
            final boolean canUndo,
            final boolean canRedo,
            final String undoPresentationName,
            final String redoPresentationName) {
        final int size = edits.size();
        for (int delta = 1; delta <= size; delta++) {
            final int lower = preferred - delta;
            if (lower >= 0 && index.matches(lower, canUndo, canRedo, undoPresentationName, redoPresentationName)) {
                return lower;
            }
            final int upper = preferred + delta;
            if (upper <= size && index.matches(upper, canUndo, canRedo, undoPresentationName, redoPresentationName)) {
                return upper;
            }
        }
        return -1;
    }

    private int reconcilePosition(final int currentCursor, final boolean canUndo, final boolean canRedo) {
        final int size = edits.size();
        if (size == 0) {
            return 0;
        }
        final int pos = Math.max(0, Math.min(currentCursor, size));
        if (!canUndo) {
            return findSignificantIndexBefore(pos) < 0 ? pos : 0;
        }
        if (!canRedo) {
            return findSignificantIndexAtOrAfter(pos) < 0 ? pos : size;
        }
        if (findSignificantIndexBefore(pos) < 0) {
            final int firstSignificant = findSignificantIndexAtOrAfter(0);
            return firstSignificant >= 0 ? firstSignificant + 1 : pos;
        }
        if (findSignificantIndexAtOrAfter(pos) < 0) {
            final int lastSignificant = findSignificantIndexBefore(size);
            return lastSignificant >= 0 ? lastSignificant : pos;
        }
        return pos;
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

    private int findSignificantIndexBefore(final int position) {
        for (int i = Math.min(position, edits.size()) - 1; i >= 0; i--) {
            final Object candidate = edits.get(i).get();
            if (candidate != null && isSignificantEdit(candidate)) {
                return i;
            }
        }
        return -1;
    }

    private int findSignificantIndexAtOrAfter(final int position) {
        final int size = edits.size();
        for (int i = Math.max(0, position); i < size; i++) {
            final Object candidate = edits.get(i).get();
            if (candidate != null && isSignificantEdit(candidate)) {
                return i;
            }
        }
        return -1;
    }

    private static int findLiveSignificantIndexBefore(final List<Object> live, final int position) {
        for (int i = Math.min(position, live.size()) - 1; i >= 0; i--) {
            if (isSignificantEdit(live.get(i))) {
                return i;
            }
        }
        return -1;
    }

    private static int findLiveSignificantIndexAtOrAfter(final List<Object> live, final int position) {
        final int size = live.size();
        for (int i = Math.max(0, position); i < size; i++) {
            if (isSignificantEdit(live.get(i))) {
                return i;
            }
        }
        return -1;
    }

    private static Boolean resolveIncomingAlive(final Object edit, final SwingUndoBridge.EventState eventState) {
        if (eventState != null) {
            return eventState.editAlive();
        }
        return edit instanceof UndoableEdit incoming ? safeIsAlive(incoming) : null;
    }

    private static Boolean resolveTailAlive(final UndoableEdit tail, final SwingUndoBridge.EventState eventState) {
        if (eventState != null && eventState.peer() == tail) {
            return eventState.peerAlive();
        }
        return safeIsAlive(tail);
    }

    private static Boolean safeIsAlive(final UndoableEdit edit) {
        try {
            return Boolean.valueOf(edit.canUndo() || edit.canRedo());
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            return null;
        }
    }

    private static String safeEditUndoPresentationName(final UndoableEdit edit) {
        try {
            return edit.getUndoPresentationName();
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            return null;
        }
    }

    private static String safeEditRedoPresentationName(final UndoableEdit edit) {
        try {
            return edit.getRedoPresentationName();
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            return null;
        }
    }

    private static boolean isSignificantEdit(final Object edit) {
        if (!(edit instanceof UndoableEdit undoableEdit)) {
            return true;
        }
        try {
            return undoableEdit.isSignificant();
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            return true;
        }
    }

    private void pruneDeadPreviouslyAliveEntries() {
        int removedBeforeCursor = 0;
        final Iterator<ShadowEntry> iterator = edits.iterator();
        int index = 0;
        while (iterator.hasNext()) {
            final ShadowEntry entry = iterator.next();
            final Object edit = entry.get();
            if (edit == null
                    || (entry.pruneIfDead
                            && edit instanceof UndoableEdit undoableEdit
                            && Boolean.FALSE.equals(safeIsAlive(undoableEdit)))) {
                iterator.remove();
                if (index < cursor) {
                    removedBeforeCursor++;
                }
            }
            index++;
        }
        cursor = Math.max(0, Math.min(cursor - removedBeforeCursor, edits.size()));
    }

    private void pruneExpiredIfNeeded() {
        if (collected.poll() == null) {
            return;
        }
        while (collected.poll() != null) {
            // Drain all queued notifications before a single compaction pass.
        }
        pruneExpired();
    }

    private void pruneExpired() {
        int removedBeforeCursor = 0;
        final Iterator<ShadowEntry> iterator = edits.iterator();
        int index = 0;
        while (iterator.hasNext()) {
            if (iterator.next().get() == null) {
                iterator.remove();
                if (index < cursor) {
                    removedBeforeCursor++;
                }
            }
            index++;
        }
        cursor = Math.max(0, Math.min(cursor - removedBeforeCursor, edits.size()));
    }
}
