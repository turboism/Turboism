package dev.turboism.adapter.cubism.editor.history;

import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.history.HistoryEntry;
import dev.turboism.sdk.cubism.history.HistorySnapshot;
import java.lang.ref.ReferenceQueue;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.swing.undo.UndoManager;
import javax.swing.undo.UndoableEdit;

final class HistorySwingManagerTracker {
    record ShadowSummary(int entryCount, int position, Object tip) {}

    record ShadowSnapshot(List<Object> edits, int position) {}

    private final Object lock = new Object();
    private final ReferenceQueue<Object> collected = new ReferenceQueue<>();
    private final Map<SwingUndoShadowStack.IdentityWeakKey, TrackedSwingManager> managers = new LinkedHashMap<>();

    void track(final Object manager) {
        synchronized (lock) {
            pruneCollectedLocked();
            findOrAddLocked(manager);
        }
    }

    void markDirty(final Object manager) {
        synchronized (lock) {
            pruneCollectedLocked();
            findOrAddLocked(manager).dirty = true;
        }
    }

    /**
     * Records a lightweight observed {@code (entryCount, position, tip)} tuple for {@code manager}
     * and returns whether the observed state differs from the previously observed or projected
     * state (or whether this is the first observation for {@code manager}).
     *
     * @param manager tracked undo manager instance
     * @param entryCount current entry count
     * @param position current cursor position
     * @param tip entry at {@code position - 1}, or {@code null} when {@code position == 0}
     * @return {@code true} when the state changed or no prior state was recorded
     */
    boolean recordObservationIfChanged(
            final Object manager, final int entryCount, final int position, final Object tip) {
        synchronized (lock) {
            pruneCollectedLocked();
            final TrackedSwingManager tracked = findOrAddLocked(manager);
            if (tracked.hasObservedState
                    && tracked.lastObservedSize == entryCount
                    && tracked.lastObservedPosition == position
                    && tracked.lastObservedTip.get() == tip) {
                return false;
            }
            tracked.dirty = true;
            tracked.hasObservedState = true;
            tracked.lastObservedSize = entryCount;
            tracked.lastObservedPosition = position;
            tracked.lastObservedTip = new WeakReference<>(tip);
            return true;
        }
    }

    List<Object> liveManagers() {
        synchronized (lock) {
            pruneCollectedLocked();
            final List<Object> live = new ArrayList<>(managers.size());
            final Iterator<SwingUndoShadowStack.IdentityWeakKey> iterator =
                    managers.keySet().iterator();
            while (iterator.hasNext()) {
                final Object manager = iterator.next().get();
                if (manager == null) {
                    iterator.remove();
                } else {
                    live.add(manager);
                }
            }
            return live;
        }
    }

    HistorySnapshot cleanSnapshotIfUnchanged(
            final Object manager,
            final long currentGeneration,
            final long currentMetadataEpoch,
            final VerifiedMemberResolver currentResolver,
            final int entryCount,
            final int position,
            final boolean canUndo,
            final boolean canRedo,
            final Object tip) {
        synchronized (lock) {
            pruneCollectedLocked();
            final TrackedSwingManager tracked = findLocked(manager);
            if (tracked == null || tracked.dirty) {
                return null;
            }
            final HistorySnapshot previous = tracked.lastSnapshot;
            if (previous == null
                    || tracked.revisionGeneration != currentGeneration
                    || tracked.metadataEpoch != currentMetadataEpoch
                    || tracked.lastResolver.get() != currentResolver
                    || previous.entries().size() != entryCount
                    || previous.position() != position
                    || previous.canUndo() != canUndo
                    || previous.canRedo() != canRedo
                    || tracked.lastTip.get() != tip) {
                return null;
            }
            return previous;
        }
    }

    HistoryDecodedDetailMemo decodedDetailMemo(final Object manager) {
        synchronized (lock) {
            pruneCollectedLocked();
            return findOrAddLocked(manager).decodedDetails();
        }
    }

    HistorySnapshot snapshotFor(
            final Object manager,
            final long currentGeneration,
            final long currentMetadataEpoch,
            final VerifiedMemberResolver currentResolver,
            final Object tip,
            final int position,
            final List<HistoryEntry> entries,
            final boolean canUndo,
            final boolean canRedo,
            final String scopeId,
            final String managerId) {
        synchronized (lock) {
            pruneCollectedLocked();
            final TrackedSwingManager tracked = findOrAddLocked(manager);
            if (tracked.revisionGeneration != currentGeneration) {
                tracked.revisionGeneration = currentGeneration;
                tracked.revision = 0;
                tracked.lastSnapshot = null;
            }
            final HistorySnapshot previous = tracked.lastSnapshot;
            if (previous != null
                    && previous.position() == position
                    && previous.canUndo() == canUndo
                    && previous.canRedo() == canRedo
                    && previous.documentBindingId().equals(scopeId)
                    && previous.managerBindingId().equals(managerId)
                    && previous.entries().equals(entries)) {
                tracked.dirty = false;
                tracked.metadataEpoch = currentMetadataEpoch;
                tracked.lastResolver = new WeakReference<>(currentResolver);
                tracked.lastTip = new WeakReference<>(tip);
                tracked.hasObservedState = true;
                tracked.lastObservedSize = entries.size();
                tracked.lastObservedPosition = position;
                tracked.lastObservedTip = new WeakReference<>(tip);
                return previous;
            }
            tracked.lastSnapshot = new HistorySnapshot(
                    HistorySnapshot.Availability.AVAILABLE,
                    currentGeneration,
                    ++tracked.revision,
                    position,
                    entries,
                    canUndo,
                    canRedo,
                    scopeId,
                    managerId);
            tracked.dirty = false;
            tracked.metadataEpoch = currentMetadataEpoch;
            tracked.lastResolver = new WeakReference<>(currentResolver);
            tracked.lastTip = new WeakReference<>(tip);
            tracked.hasObservedState = true;
            tracked.lastObservedSize = entries.size();
            tracked.lastObservedPosition = position;
            tracked.lastObservedTip = new WeakReference<>(tip);
            return tracked.lastSnapshot;
        }
    }

    void shadowAddEdit(
            final Object manager, final Object edit, final int limit, final SwingUndoBridge.EventState eventState) {
        synchronized (lock) {
            pruneCollectedLocked();
            final TrackedSwingManager tracked = findOrAddLocked(manager);
            tracked.dirty = true;
            final SwingUndoShadowStack stack = tracked.shadowStack();
            stack.pruneExpiredIfNeeded();
            if (limit == 0) {
                stack.clear();
                return;
            }
            // Evaluate external liveness before mutating the redo tail or cursor so hostile edits
            // cannot leave the shadow stack in a partially mutated state.
            final Object tail = stack.peekTail();
            final Boolean incomingAlive = resolveIncomingAlive(edit, eventState);
            final Boolean tailAlive =
                    (edit instanceof UndoableEdit && tail instanceof UndoableEdit last && last != edit)
                            ? resolveTailAlive(last, eventState)
                            : null;
            stack.applyAddEdit(edit, tail, incomingAlive, tailAlive, limit);
        }
    }

    void shadowUndo(final Object manager, final int limit, final boolean pruneDead) {
        synchronized (lock) {
            pruneCollectedLocked();
            final TrackedSwingManager tracked = findOrAddLocked(manager);
            tracked.dirty = true;
            tracked.shadowStack().onUndo(limit, pruneDead);
        }
    }

    void shadowRedo(final Object manager, final int limit, final boolean pruneDead) {
        synchronized (lock) {
            pruneCollectedLocked();
            final TrackedSwingManager tracked = findOrAddLocked(manager);
            tracked.dirty = true;
            tracked.shadowStack().onRedo(limit, pruneDead);
        }
    }

    int shadowUndoOrRedo(
            final UndoManager manager, final SwingUndoBridge.EventState eventState, final boolean pruneDead) {
        final int limit = eventState != null ? eventState.limit() : manager.getLimit();
        final boolean canUndo = eventState != null ? eventState.canUndo() : manager.canUndo();
        final boolean canRedo = eventState != null ? eventState.canRedo() : manager.canRedo();
        final String undoPresentationName = eventState != null
                ? eventState.undoPresentationName()
                : (canUndo ? SwingUndoShadowStack.safeUndoPresentationName(manager) : null);
        final String redoPresentationName = eventState != null
                ? eventState.redoPresentationName()
                : (canRedo ? SwingUndoShadowStack.safeRedoPresentationName(manager) : null);
        synchronized (lock) {
            pruneCollectedLocked();
            final TrackedSwingManager tracked = findOrAddLocked(manager);
            tracked.dirty = true;
            return tracked.shadowStack()
                    .onUndoOrRedo(limit, canUndo, canRedo, undoPresentationName, redoPresentationName, pruneDead);
        }
    }

    void shadowDiscardAll(final Object manager) {
        synchronized (lock) {
            pruneCollectedLocked();
            final TrackedSwingManager tracked = findOrAddLocked(manager);
            tracked.dirty = true;
            tracked.shadowStack().clear();
        }
    }

    void clearShadow(final Object manager) {
        synchronized (lock) {
            pruneCollectedLocked();
            final TrackedSwingManager tracked = findLocked(manager);
            if (tracked != null) {
                tracked.dirty = true;
                tracked.lastSnapshot = null;
                if (tracked.shadowStack != null) {
                    tracked.shadowStack.clear();
                }
            }
        }
    }

    ShadowSummary shadowSummary(
            final Object manager,
            final boolean canUndo,
            final boolean canRedo,
            final int limit,
            final boolean pruneDead) {
        synchronized (lock) {
            pruneCollectedLocked();
            final TrackedSwingManager tracked = findLocked(manager);
            if (tracked == null || tracked.shadowStack == null) {
                return new ShadowSummary(0, 0, null);
            }
            final SwingUndoShadowStack stack = tracked.shadowStack;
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
    }

    ShadowSnapshot shadowSnapshot(
            final Object manager,
            final boolean canUndo,
            final boolean canRedo,
            final int limit,
            final boolean pruneDead) {
        synchronized (lock) {
            pruneCollectedLocked();
            final TrackedSwingManager tracked = findLocked(manager);
            if (tracked == null || tracked.shadowStack == null) {
                return new ShadowSnapshot(List.of(), 0);
            }
            final SwingUndoShadowStack stack = tracked.shadowStack;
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
    }

    private TrackedSwingManager findLocked(final Object manager) {
        return managers.get(new SwingUndoShadowStack.IdentityWeakKey(manager));
    }

    private TrackedSwingManager findOrAddLocked(final Object manager) {
        final TrackedSwingManager existing = managers.get(new SwingUndoShadowStack.IdentityWeakKey(manager));
        if (existing != null) {
            return existing;
        }
        final TrackedSwingManager tracked = new TrackedSwingManager();
        managers.put(new SwingUndoShadowStack.IdentityWeakKey(manager, collected), tracked);
        return tracked;
    }

    int size() {
        synchronized (lock) {
            pruneCollectedLocked();
            managers.keySet().removeIf(key -> key.get() == null);
            return managers.size();
        }
    }

    private void pruneCollectedLocked() {
        for (Object expired; (expired = collected.poll()) != null; ) {
            managers.remove(expired);
        }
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

    private static final class TrackedSwingManager {
        private long revisionGeneration = -1;
        private long revision;
        private HistorySnapshot lastSnapshot;
        private boolean dirty = true;
        private long metadataEpoch = -1;
        private WeakReference<VerifiedMemberResolver> lastResolver = new WeakReference<>(null);
        private WeakReference<Object> lastTip = new WeakReference<>(null);
        private boolean hasObservedState;
        private int lastObservedSize;
        private int lastObservedPosition;
        private WeakReference<Object> lastObservedTip = new WeakReference<>(null);
        private SwingUndoShadowStack shadowStack;
        private HistoryDecodedDetailMemo decodedDetails;

        private SwingUndoShadowStack shadowStack() {
            if (shadowStack == null) {
                shadowStack = new SwingUndoShadowStack(true);
            }
            return shadowStack;
        }

        private HistoryDecodedDetailMemo decodedDetails() {
            if (decodedDetails == null) {
                decodedDetails = new HistoryDecodedDetailMemo();
            }
            return decodedDetails;
        }
    }
}
