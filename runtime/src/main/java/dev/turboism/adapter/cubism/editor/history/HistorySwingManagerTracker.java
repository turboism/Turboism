package dev.turboism.adapter.cubism.editor.history;

import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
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

final class HistorySwingManagerTracker {
    private final Object lock = new Object();
    private final ReferenceQueue<Object> collected = new ReferenceQueue<>();
    private final Map<IdentityWeakKey, TrackedSwingManager> managers = new LinkedHashMap<>();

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

    List<Object> liveManagers() {
        synchronized (lock) {
            pruneCollectedLocked();
            final List<Object> live = new ArrayList<>(managers.size());
            final Iterator<IdentityWeakKey> iterator = managers.keySet().iterator();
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
                tracked.lastResolver = new WeakReference<>(currentResolver);
                tracked.lastTip = new WeakReference<>(tip);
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
            tracked.lastResolver = new WeakReference<>(currentResolver);
            tracked.lastTip = new WeakReference<>(tip);
            return tracked.lastSnapshot;
        }
    }

    void shadowAddEdit(
            final Object manager, final Object edit, final int limit, final SwingUndoBridge.EventState eventState) {
        synchronized (lock) {
            pruneCollectedLocked();
            final TrackedSwingManager tracked = findOrAddLocked(manager);
            tracked.dirty = true;
            tracked.shadowStack().onAddEdit(edit, limit, eventState);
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
                : (canUndo ? safeUndoPresentationName(manager) : null);
        final String redoPresentationName = eventState != null
                ? eventState.redoPresentationName()
                : (canRedo ? safeRedoPresentationName(manager) : null);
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
            tracked.shadowStack().onDiscardAll();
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
                    tracked.shadowStack.onDiscardAll();
                }
            }
        }
    }

    HistoryShadowUndoStack.ShadowSummary shadowSummary(
            final Object manager,
            final boolean canUndo,
            final boolean canRedo,
            final int limit,
            final boolean pruneDead) {
        synchronized (lock) {
            pruneCollectedLocked();
            final TrackedSwingManager tracked = findLocked(manager);
            if (tracked == null || tracked.shadowStack == null) {
                return new HistoryShadowUndoStack.ShadowSummary(0, 0, null);
            }
            return tracked.shadowStack.summary(canUndo, canRedo, limit, pruneDead);
        }
    }

    HistoryShadowUndoStack.ShadowSnapshot shadowSnapshot(
            final Object manager,
            final boolean canUndo,
            final boolean canRedo,
            final int limit,
            final boolean pruneDead) {
        synchronized (lock) {
            pruneCollectedLocked();
            final TrackedSwingManager tracked = findLocked(manager);
            if (tracked == null || tracked.shadowStack == null) {
                return new HistoryShadowUndoStack.ShadowSnapshot(List.of(), 0);
            }
            return tracked.shadowStack.snapshot(canUndo, canRedo, limit, pruneDead);
        }
    }

    private static String safeUndoPresentationName(final UndoManager manager) {
        try {
            return manager.getUndoPresentationName();
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            return null;
        }
    }

    private static String safeRedoPresentationName(final UndoManager manager) {
        try {
            return manager.getRedoPresentationName();
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            return null;
        }
    }

    private TrackedSwingManager findLocked(final Object manager) {
        return managers.get(new IdentityWeakKey(manager));
    }

    private TrackedSwingManager findOrAddLocked(final Object manager) {
        final TrackedSwingManager existing = managers.get(new IdentityWeakKey(manager));
        if (existing != null) {
            return existing;
        }
        final TrackedSwingManager tracked = new TrackedSwingManager();
        managers.put(new IdentityWeakKey(manager, collected), tracked);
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

    private static final class IdentityWeakKey extends WeakReference<Object> {
        private final int identityHash;

        private IdentityWeakKey(final Object referent) {
            super(referent);
            this.identityHash = System.identityHashCode(referent);
        }

        private IdentityWeakKey(final Object referent, final ReferenceQueue<Object> queue) {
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

    private static final class TrackedSwingManager {
        private long revisionGeneration = -1;
        private long revision;
        private HistorySnapshot lastSnapshot;
        private boolean dirty = true;
        private WeakReference<VerifiedMemberResolver> lastResolver = new WeakReference<>(null);
        private WeakReference<Object> lastTip = new WeakReference<>(null);
        private HistoryShadowUndoStack shadowStack;
        private HistoryDecodedDetailMemo decodedDetails;

        private HistoryShadowUndoStack shadowStack() {
            if (shadowStack == null) {
                shadowStack = new HistoryShadowUndoStack();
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
