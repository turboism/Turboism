package dev.turboism.adapter.cubism.editor.history;

import dev.turboism.core.runtime.work.FatalErrors;
import java.lang.ref.ReferenceQueue;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import javax.swing.undo.UndoManager;
import javax.swing.undo.UndoableEdit;

/**
 * Fail-closed, enqueue-only static bridge that the Swing {@code UndoManager} transformer calls.
 *
 * <p>The injected bytecode invokes {@link #ingress()} inline on the host's thread during
 * {@code addEdit}, {@code undo}, {@code redo}, {@code undoOrRedo}, or {@code discardAllEdits}.
 * This bridge never reads obfuscated host fields, never polls, and never throws: it records weak
 * references to the host {@code UndoManager} and optional {@code UndoableEdit} (plus public JDK
 * {@link UndoManager}/{@link UndoableEdit} event-time state for accurate batched drain replay)
 * into a bounded queue and requests an asynchronous event-thread drain.</p>
 */
public final class SwingUndoBridge {

    static final String OP_ADD_EDIT = "addEdit";
    static final String OP_UNDO = "undo";
    static final String OP_REDO = "redo";
    static final String OP_UNDO_OR_REDO = "undoOrRedo";
    static final String OP_DISCARD_ALL_EDITS = "discardAllEdits";
    static final String OP_END_GROUP = "endGroup";

    /** Bound on queued events; reaching it drops the newest event and increments overflow. */
    static final int MAX_PENDING = BoundedUndoBridgeQueue.DEFAULT_MAX_PENDING;

    private static final int MAX_DRAIN = BoundedUndoBridgeQueue.DEFAULT_MAX_DRAIN;
    private static final int MAX_TRACKED_PEER_MANAGERS = 256;
    private static final int MAX_UNBOUNDED_PEER_EDITS = 256;

    /** Classified Swing {@code UndoManager} hook operation. */
    public enum Operation {
        /** An edit was appended via {@code UndoManager.addEdit(UndoableEdit)}. */
        ADD_EDIT,
        /** An undo step was executed via {@code UndoManager.undo()}. */
        UNDO,
        /** A redo step was executed via {@code UndoManager.redo()}. */
        REDO,
        /** An undo-or-redo toggle was executed via {@code UndoManager.undoOrRedo()}. */
        UNDO_OR_REDO,
        /** All edits were cleared via {@code UndoManager.discardAllEdits()}. */
        DISCARD_ALL_EDITS,
        /** A compound edit group transaction was committed via the verified end-group method. */
        END_GROUP
    }

    /**
     * Public JDK {@link UndoManager} state captured at event time so asynchronous batched drains
     * replay {@code addEdit} merges, {@code setLimit}, {@code end()}, and {@code undoOrRedo}
     * direction against the state at that exact operation rather than the final post-batch state.
     */
    record EventState(
            boolean inProgress,
            int limit,
            boolean canUndo,
            boolean canRedo,
            String undoPresentationName,
            String redoPresentationName,
            Boolean editAlive,
            WeakReference<Object> checkedPeer,
            Boolean peerAlive) {
        static EventState ended() {
            return new EventState(false, 0, false, false, null, null, null, null, null);
        }

        Object peer() {
            return checkedPeer == null ? null : checkedPeer.get();
        }
    }

    /**
     * One drained Swing undo event handed to the single consumer on the host event thread.
     *
     * <p>The consumer must not strongly retain {@code manager} or {@code edit} beyond the drain
     * call.</p>
     *
     * @param manager Swing {@code UndoManager} instance that emitted the event
     * @param operation classified hook operation
     * @param edit optional {@code UndoableEdit} passed to {@code addEdit}
     */
    public record DrainedEvent(Object manager, Operation operation, Optional<Object> edit) {
        /**
         * Validates non-null components of a drained Swing undo event.
         *
         * @param manager Swing {@code UndoManager} instance
         * @param operation classified hook operation
         * @param edit optional {@code UndoableEdit} argument
         */
        public DrainedEvent {
            Objects.requireNonNull(manager, "manager");
            Objects.requireNonNull(operation, "operation");
            edit = Objects.requireNonNull(edit, "edit");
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

    private record PeerCheck(WeakReference<Object> checkedPeer, Boolean peerAlive) {
        private static final PeerCheck NONE = new PeerCheck(null, null);
    }

    private static final class PeerEntry extends WeakReference<Object> {
        private final boolean pruneIfDead;

        private PeerEntry(final Object referent, final boolean pruneIfDead) {
            super(referent);
            this.pruneIfDead = pruneIfDead;
        }
    }

    private static final class PeerTracker {
        private final List<PeerEntry> edits = new ArrayList<>();
        private int cursor;

        synchronized PeerCheck onAddEdit(final Object incoming, final Boolean editAlive, final int limit) {
            pruneCollected();
            if (limit == 0) {
                edits.clear();
                cursor = 0;
                return PeerCheck.NONE;
            }
            final int effectiveSize = Math.min(cursor, edits.size());
            final Object previous =
                    effectiveSize > 0 ? edits.get(effectiveSize - 1).get() : null;
            WeakReference<Object> checkedPeer = null;
            Boolean peerAlive = null;
            if (previous != null && previous != incoming && previous instanceof UndoableEdit previousEdit) {
                checkedPeer = new WeakReference<>(previous);
                peerAlive = safeIsAlive(previousEdit);
            }
            if (cursor < edits.size()) {
                edits.subList(cursor, edits.size()).clear();
            }
            if (previous != null && previous != incoming && previous instanceof UndoableEdit) {
                if (Boolean.FALSE.equals(editAlive) && !Boolean.FALSE.equals(peerAlive)) {
                    cursor = edits.size();
                    trimForLimit(limit);
                    return new PeerCheck(checkedPeer, peerAlive);
                }
                if (Boolean.FALSE.equals(peerAlive) && Boolean.TRUE.equals(editAlive)) {
                    edits.set(edits.size() - 1, new PeerEntry(incoming, true));
                    cursor = edits.size();
                    trimForLimit(limit);
                    return new PeerCheck(checkedPeer, peerAlive);
                }
            }
            edits.add(new PeerEntry(incoming, !Boolean.FALSE.equals(editAlive)));
            cursor = edits.size();
            trimForLimit(limit);
            return new PeerCheck(checkedPeer, peerAlive);
        }

        synchronized void onUndo(final int limit, final boolean canUndo, final boolean canRedo) {
            pruneDeadAndCollected();
            trimForLimit(limit);
            cursor = reconcileBoundary(computeStepUndo(cursor), canUndo, canRedo);
        }

        synchronized void onRedo(final int limit, final boolean canUndo, final boolean canRedo) {
            pruneDeadAndCollected();
            trimForLimit(limit);
            cursor = reconcileBoundary(computeStepRedo(cursor), canUndo, canRedo);
        }

        synchronized void onUndoOrRedo(
                final int limit,
                final boolean canUndo,
                final boolean canRedo,
                final String undoName,
                final String redoName) {
            pruneDeadAndCollected();
            trimForLimit(limit);
            final int candidate = cursor >= edits.size() ? computeStepUndo(cursor) : computeStepRedo(cursor);
            cursor = reconcileWithState(candidate, canUndo, canRedo, undoName, redoName);
        }

        private int computeStepUndo(final int currentCursor) {
            final int target = findSignificantIndexBefore(Math.min(currentCursor, edits.size()));
            return target >= 0 ? target : currentCursor;
        }

        private int computeStepRedo(final int currentCursor) {
            final int target = findSignificantIndexAtOrAfter(Math.max(0, currentCursor));
            return target >= 0 ? target + 1 : currentCursor;
        }

        private int reconcileWithState(
                final int candidate,
                final boolean canUndo,
                final boolean canRedo,
                final String undoName,
                final String redoName) {
            final int size = edits.size();
            if (size == 0) {
                return 0;
            }
            final int clamped = Math.max(0, Math.min(candidate, size));
            if (matchesPosition(clamped, canUndo, canRedo, undoName, redoName)) {
                return clamped;
            }
            for (int delta = 1; delta <= size; delta++) {
                final int lower = clamped - delta;
                if (lower >= 0 && matchesPosition(lower, canUndo, canRedo, undoName, redoName)) {
                    return lower;
                }
                final int upper = clamped + delta;
                if (upper <= size && matchesPosition(upper, canUndo, canRedo, undoName, redoName)) {
                    return upper;
                }
            }
            return reconcileBoundary(clamped, canUndo, canRedo);
        }

        private boolean matchesPosition(
                final int pos,
                final boolean canUndo,
                final boolean canRedo,
                final String undoName,
                final String redoName) {
            final int undoIndex = findSignificantIndexBefore(pos);
            final int redoIndex = findSignificantIndexAtOrAfter(pos);
            if ((undoIndex >= 0) != canUndo || (redoIndex >= 0) != canRedo) {
                return false;
            }
            if (canUndo && undoName != null && edits.get(undoIndex).get() instanceof UndoableEdit undoEdit) {
                final String editUndoName = safeEditUndoPresentationName(undoEdit);
                if (editUndoName != null && !undoName.equals(editUndoName)) {
                    return false;
                }
            }
            if (canRedo && redoName != null && edits.get(redoIndex).get() instanceof UndoableEdit redoEdit) {
                final String editRedoName = safeEditRedoPresentationName(redoEdit);
                if (editRedoName != null && !redoName.equals(editRedoName)) {
                    return false;
                }
            }
            return true;
        }

        private int reconcileBoundary(final int currentCursor, final boolean canUndo, final boolean canRedo) {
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

        private void trimForLimit(final int limit) {
            if (limit == 0) {
                edits.clear();
                cursor = 0;
                return;
            }
            if (limit < 0) {
                if (edits.size() > MAX_UNBOUNDED_PEER_EDITS) {
                    final int removeCount = edits.size() - MAX_UNBOUNDED_PEER_EDITS;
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

        private void pruneCollected() {
            int removedBeforeCursor = 0;
            final Iterator<PeerEntry> iterator = edits.iterator();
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

        private void pruneDeadAndCollected() {
            int removedBeforeCursor = 0;
            final Iterator<PeerEntry> iterator = edits.iterator();
            int index = 0;
            while (iterator.hasNext()) {
                final PeerEntry entry = iterator.next();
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
    }

    private static final BiConsumer<Object, Object> INGRESS = SwingUndoBridge::accept;
    private static final BoundedUndoBridgeQueue<Operation> QUEUE = new BoundedUndoBridgeQueue<>(MAX_PENDING, MAX_DRAIN);
    private static final Object PEER_LOCK = new Object();
    private static final ReferenceQueue<Object> COLLECTED_MANAGERS = new ReferenceQueue<>();
    private static final Map<IdentityWeakKey, PeerTracker> PEER_TRACKERS_BY_MANAGER =
            new LinkedHashMap<>(16, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(final Map.Entry<IdentityWeakKey, PeerTracker> eldest) {
                    return size() > MAX_TRACKED_PEER_MANAGERS;
                }
            };

    private SwingUndoBridge() {}

    /** {@return the loader-neutral callback published into the system-property slot} */
    public static BiConsumer<Object, Object> ingress() {
        return INGRESS;
    }

    /**
     * Binds the enqueue-only drain scheduler for the active runtime session.
     *
     * @param drainRequest callback invoked to schedule draining queued events
     */
    public static void bind(final Runnable drainRequest) {
        QUEUE.bind(drainRequest);
    }

    /** Releases the active drain scheduler and clears queued weak references. */
    public static void unbind() {
        QUEUE.unbind();
        clearTrackedPeers();
    }

    /** Terminal shutdown: subsequent notifications are ignored. */
    public static void close() {
        QUEUE.close();
        clearTrackedPeers();
    }

    static void accept(final Object manager, final Object payload) {
        QUEUE.accept(
                manager,
                payload,
                Operation.ADD_EDIT,
                SwingUndoBridge::parseOperation,
                SwingUndoBridge::captureEventState);
    }

    /**
     * Drains up to {@value #MAX_DRAIN} queued events in arrival order.
     *
     * <p>Events whose {@code UndoManager} has already been garbage-collected are skipped and
     * counted.</p>
     *
     * @param sink consumer invoked for each still-live event
     * @return number of live events delivered to {@code sink}
     */
    public static int drain(final Consumer<DrainedEvent> sink) {
        Objects.requireNonNull(sink, "sink");
        return QUEUE.drain((manager, operation, edit) -> sink.accept(new DrainedEvent(manager, operation, edit)));
    }

    static int drainWithState(final BiConsumer<DrainedEvent, EventState> sink) {
        Objects.requireNonNull(sink, "sink");
        return QUEUE.drainWithMetadata((manager, operation, edit, metadata) -> sink.accept(
                new DrainedEvent(manager, operation, edit), metadata instanceof EventState state ? state : null));
    }

    private static EventState captureEventState(final Object manager, final Operation operation, final Object edit) {
        if (!(manager instanceof UndoManager standardManager)) {
            return null;
        }
        try {
            if (!standardManager.isInProgress()) {
                removeTrackedPeer(standardManager);
                return EventState.ended();
            }
            final int limit = standardManager.getLimit();
            final boolean canUndo = standardManager.canUndo();
            final boolean canRedo = standardManager.canRedo();
            String undoName = null;
            String redoName = null;
            if (operation == Operation.UNDO_OR_REDO) {
                undoName = canUndo ? safeUndoPresentationName(standardManager) : null;
                redoName = canRedo ? safeRedoPresentationName(standardManager) : null;
            }
            Boolean editAlive = null;
            WeakReference<Object> checkedPeer = null;
            Boolean peerAlive = null;
            if (operation == Operation.ADD_EDIT && edit instanceof UndoableEdit incoming) {
                editAlive = safeIsAlive(incoming);
                final PeerTracker tracker = getOrCreatePeerTracker(standardManager);
                final PeerCheck check = tracker.onAddEdit(incoming, editAlive, limit);
                checkedPeer = check.checkedPeer();
                peerAlive = check.peerAlive();
                if (limit == 0) {
                    removeTrackedPeer(standardManager);
                }
            } else if (operation == Operation.UNDO) {
                final PeerTracker tracker = getPeerTracker(standardManager);
                if (tracker != null) {
                    tracker.onUndo(limit, canUndo, canRedo);
                }
            } else if (operation == Operation.REDO) {
                final PeerTracker tracker = getPeerTracker(standardManager);
                if (tracker != null) {
                    tracker.onRedo(limit, canUndo, canRedo);
                }
            } else if (operation == Operation.UNDO_OR_REDO) {
                final PeerTracker tracker = getPeerTracker(standardManager);
                if (tracker != null) {
                    tracker.onUndoOrRedo(limit, canUndo, canRedo, undoName, redoName);
                }
            } else if (operation == Operation.DISCARD_ALL_EDITS) {
                removeTrackedPeer(standardManager);
            }
            return new EventState(true, limit, canUndo, canRedo, undoName, redoName, editAlive, checkedPeer, peerAlive);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            return null;
        }
    }

    private static Boolean safeIsAlive(final UndoableEdit edit) {
        try {
            return Boolean.valueOf(edit.canUndo() || edit.canRedo());
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            return null;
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

    private static PeerTracker getPeerTracker(final Object manager) {
        synchronized (PEER_LOCK) {
            pruneCollectedPeersLocked();
            return PEER_TRACKERS_BY_MANAGER.get(new IdentityWeakKey(manager));
        }
    }

    private static PeerTracker getOrCreatePeerTracker(final Object manager) {
        synchronized (PEER_LOCK) {
            pruneCollectedPeersLocked();
            final IdentityWeakKey lookup = new IdentityWeakKey(manager);
            final PeerTracker existing = PEER_TRACKERS_BY_MANAGER.get(lookup);
            if (existing != null) {
                return existing;
            }
            final PeerTracker created = new PeerTracker();
            PEER_TRACKERS_BY_MANAGER.put(new IdentityWeakKey(manager, COLLECTED_MANAGERS), created);
            return created;
        }
    }

    private static void removeTrackedPeer(final Object manager) {
        synchronized (PEER_LOCK) {
            pruneCollectedPeersLocked();
            PEER_TRACKERS_BY_MANAGER.remove(new IdentityWeakKey(manager));
        }
    }

    private static void clearTrackedPeers() {
        synchronized (PEER_LOCK) {
            PEER_TRACKERS_BY_MANAGER.clear();
            while (COLLECTED_MANAGERS.poll() != null) {
                // Drain stale reference notifications after reset.
            }
        }
    }

    private static void pruneCollectedPeersLocked() {
        for (Object expired; (expired = COLLECTED_MANAGERS.poll()) != null; ) {
            PEER_TRACKERS_BY_MANAGER.remove(expired);
        }
    }

    private static Operation parseOperation(final String token) {
        return switch (token) {
            case OP_UNDO -> Operation.UNDO;
            case OP_REDO -> Operation.REDO;
            case OP_UNDO_OR_REDO -> Operation.UNDO_OR_REDO;
            case OP_DISCARD_ALL_EDITS -> Operation.DISCARD_ALL_EDITS;
            case OP_END_GROUP -> Operation.END_GROUP;
            case OP_ADD_EDIT -> Operation.ADD_EDIT;
            default -> null;
        };
    }

    static boolean hasPending() {
        return QUEUE.hasPending();
    }

    static int pendingCount() {
        return QUEUE.pendingCount();
    }

    static long notificationCount() {
        return QUEUE.notificationCount();
    }

    static long drainedCount() {
        return QUEUE.drainedCount();
    }

    static long unboundCount() {
        return QUEUE.unboundCount();
    }

    static long overflowCount() {
        return QUEUE.overflowCount();
    }

    static long expiredCount() {
        return QUEUE.expiredCount();
    }

    static long failureCount() {
        return QUEUE.failureCount();
    }

    /** Resets bridge state and counters. Intended for tests only. */
    static void reset() {
        QUEUE.reset();
        clearTrackedPeers();
    }
}
