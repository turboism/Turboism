package dev.turboism.adapter.cubism.editor.history;

import dev.turboism.core.runtime.work.FatalErrors;
import java.lang.ref.ReferenceQueue;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import javax.swing.undo.UndoManager;
import javax.swing.undo.UndoableEdit;

/**
 * Package-private, lock-free weak-reference shadow stack and defensive Swing undo helper suite
 * shared by {@link SwingUndoBridge} and {@link EditorHistorySnapshotProvider}.
 *
 * <p>Callers retain their own synchronization boundaries so host-thread ingress tracking and
 * snapshot projection never introduce nested lock ordering.</p>
 */
final class SwingUndoShadowStack {

    /** Upper bound applied when a standard {@link UndoManager} uses a negative (unbounded) limit. */
    static final int MAX_UNBOUNDED_EDITS = 256;

    /**
     * Weak map key comparing referents strictly by object identity and caching
     * {@link System#identityHashCode(Object)} so hash buckets stay stable after GC.
     */
    static final class IdentityWeakKey extends WeakReference<Object> {
        private final int identityHash;

        IdentityWeakKey(final Object referent) {
            super(referent);
            this.identityHash = System.identityHashCode(referent);
        }

        IdentityWeakKey(final Object referent, final ReferenceQueue<Object> queue) {
            super(referent, queue);
            this.identityHash = System.identityHashCode(referent);
        }

        @Override
        public int hashCode() {
            return identityHash;
        }

        @Override
        public boolean equals(final Object other) {
            if (this == other) {
                return true;
            }
            final Object referent = get();
            return referent != null && other instanceof IdentityWeakKey key && referent == key.get();
        }
    }

    private static final class Entry extends WeakReference<Object> {
        private final boolean pruneIfDead;

        private Entry(final Object referent, final ReferenceQueue<Object> queue, final boolean pruneIfDead) {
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

        private ReconciliationIndex(final List<Entry> edits) {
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

    private final ReferenceQueue<Object> collected;
    private final List<Entry> edits = new ArrayList<>();
    private int cursor;

    SwingUndoShadowStack() {
        this(false);
    }

    SwingUndoShadowStack(final boolean useReferenceQueue) {
        this.collected = useReferenceQueue ? new ReferenceQueue<>() : null;
    }

    /** Returns the current live tail entry before the cursor without mutating the stack. */
    Object peekTail() {
        final int effectiveSize = Math.min(cursor, edits.size());
        return effectiveSize > 0 ? edits.get(effectiveSize - 1).get() : null;
    }

    /**
     * Applies an {@code addEdit} transition after external liveness checks have completed so
     * hostile {@link UndoableEdit} implementations cannot leave the stack half-mutated.
     */
    void applyAddEdit(
            final Object incoming,
            final Object tail,
            final Boolean incomingAlive,
            final Boolean tailAlive,
            final int limit) {
        if (limit == 0) {
            clear();
            return;
        }
        if (cursor < edits.size()) {
            edits.subList(cursor, edits.size()).clear();
        }
        if (incoming instanceof UndoableEdit && tail instanceof UndoableEdit && tail != incoming) {
            if (Boolean.FALSE.equals(incomingAlive) && !Boolean.FALSE.equals(tailAlive)) {
                // Incoming edit was absorbed in place by lastEdit.addEdit(edit).
                cursor = edits.size();
                trimForLimit(limit);
                return;
            }
            if (Boolean.FALSE.equals(tailAlive) && Boolean.TRUE.equals(incomingAlive)) {
                // Tail edit was replaced in place by edit.replaceEdit(lastEdit).
                edits.set(edits.size() - 1, new Entry(incoming, collected, true));
                cursor = edits.size();
                trimForLimit(limit);
                return;
            }
        }
        edits.add(new Entry(incoming, collected, !Boolean.FALSE.equals(incomingAlive)));
        cursor = edits.size();
        trimForLimit(limit);
    }

    void onUndo(final int limit, final boolean pruneDead) {
        prepareForStep(limit, pruneDead);
        cursor = computeStepUndo(cursor);
    }

    void onUndo(final int limit, final boolean canUndo, final boolean canRedo) {
        prepareForStep(limit, true);
        cursor = reconcilePosition(computeStepUndo(cursor), canUndo, canRedo);
    }

    void onRedo(final int limit, final boolean pruneDead) {
        prepareForStep(limit, pruneDead);
        cursor = computeStepRedo(cursor);
    }

    void onRedo(final int limit, final boolean canUndo, final boolean canRedo) {
        prepareForStep(limit, true);
        cursor = reconcilePosition(computeStepRedo(cursor), canUndo, canRedo);
    }

    int onUndoOrRedo(
            final int limit,
            final boolean canUndo,
            final boolean canRedo,
            final String undoPresentationName,
            final String redoPresentationName,
            final boolean pruneDead) {
        prepareForStep(limit, pruneDead);
        final int previousCursor = cursor;
        final int candidateCursor = cursor >= edits.size() ? computeStepUndo(cursor) : computeStepRedo(cursor);
        cursor = reconcileCursorWithManagerState(
                candidateCursor, canUndo, canRedo, undoPresentationName, redoPresentationName);
        return cursor - previousCursor;
    }

    void clear() {
        edits.clear();
        cursor = 0;
        drainCollectedQueue();
    }

    int reconcileCursor(final boolean canUndo, final boolean canRedo) {
        final int pos = reconcilePosition(cursor, canUndo, canRedo);
        cursor = pos;
        return pos;
    }

    int size() {
        return edits.size();
    }

    int cursor() {
        return cursor;
    }

    void setCursor(final int cursor) {
        this.cursor = cursor;
    }

    Object editAt(final int index) {
        return edits.get(index).get();
    }

    List<Object> liveEdits() {
        final List<Object> live = new ArrayList<>(edits.size());
        for (final Entry ref : edits) {
            final Object edit = ref.get();
            if (edit != null) {
                live.add(edit);
            }
        }
        return live;
    }

    int computeStepUndo(final int currentCursor) {
        final int target = findSignificantIndexBefore(Math.min(currentCursor, edits.size()));
        return target >= 0 ? target : currentCursor;
    }

    int computeStepRedo(final int currentCursor) {
        final int target = findSignificantIndexAtOrAfter(Math.max(0, currentCursor));
        return target >= 0 ? target + 1 : currentCursor;
    }

    void trimForLimit(final int limit) {
        if (limit == 0) {
            clear();
            return;
        }
        if (limit < 0) {
            if (edits.size() > MAX_UNBOUNDED_EDITS) {
                final int removeCount = edits.size() - MAX_UNBOUNDED_EDITS;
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

    int reconcileCursorWithManagerState(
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

    boolean matchesSinglePosition(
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

    int reconcilePosition(final int currentCursor, final boolean canUndo, final boolean canRedo) {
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

    int findSignificantIndexBefore(final int position) {
        for (int i = Math.min(position, edits.size()) - 1; i >= 0; i--) {
            final Object candidate = edits.get(i).get();
            if (candidate != null && isSignificantEdit(candidate)) {
                return i;
            }
        }
        return -1;
    }

    int findSignificantIndexAtOrAfter(final int position) {
        final int size = edits.size();
        for (int i = Math.max(0, position); i < size; i++) {
            final Object candidate = edits.get(i).get();
            if (candidate != null && isSignificantEdit(candidate)) {
                return i;
            }
        }
        return -1;
    }

    void pruneDeadPreviouslyAliveEntries() {
        int removedBeforeCursor = 0;
        final Iterator<Entry> iterator = edits.iterator();
        int index = 0;
        while (iterator.hasNext()) {
            final Entry entry = iterator.next();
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

    void pruneExpiredIfNeeded() {
        if (collected == null) {
            pruneExpired();
            return;
        }
        if (collected.poll() == null) {
            return;
        }
        drainCollectedQueue();
        pruneExpired();
    }

    void drainQueueAndPruneExpired() {
        drainCollectedQueue();
        pruneExpired();
    }

    void pruneExpired() {
        int removedBeforeCursor = 0;
        final Iterator<Entry> iterator = edits.iterator();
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

    private void prepareForStep(final int limit, final boolean pruneDead) {
        if (collected != null) {
            pruneExpiredIfNeeded();
        }
        if (pruneDead) {
            pruneDeadPreviouslyAliveEntries();
        } else if (collected == null) {
            pruneExpired();
        }
        trimForLimit(limit);
    }

    private void drainCollectedQueue() {
        if (collected == null) {
            return;
        }
        while (collected.poll() != null) {
            // Drain all queued notifications before a single compaction pass or after discard.
        }
    }

    static Boolean safeIsAlive(final UndoableEdit edit) {
        try {
            return Boolean.valueOf(edit.canUndo() || edit.canRedo());
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            return null;
        }
    }

    static String safeUndoPresentationName(final UndoManager manager) {
        try {
            return manager.getUndoPresentationName();
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            return null;
        }
    }

    static String safeRedoPresentationName(final UndoManager manager) {
        try {
            return manager.getRedoPresentationName();
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            return null;
        }
    }

    static String safeEditUndoPresentationName(final UndoableEdit edit) {
        try {
            return edit.getUndoPresentationName();
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            return null;
        }
    }

    static String safeEditRedoPresentationName(final UndoableEdit edit) {
        try {
            return edit.getRedoPresentationName();
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            return null;
        }
    }

    static boolean isSignificantEdit(final Object edit) {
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
}
