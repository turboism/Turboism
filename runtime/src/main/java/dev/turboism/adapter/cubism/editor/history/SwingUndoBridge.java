package dev.turboism.adapter.cubism.editor.history;

import dev.turboism.core.runtime.work.FatalErrors;
import java.lang.ref.ReferenceQueue;
import java.lang.ref.WeakReference;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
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
    static final String OP_LAZY_PRIMITIVE_POPULATED = "lazyPrimitivePopulated";

    /** Bound on queued events; reaching it drops the newest event and increments overflow. */
    static final int MAX_PENDING = BoundedUndoBridgeQueue.DEFAULT_MAX_PENDING;

    private static final int MAX_DRAIN = BoundedUndoBridgeQueue.DEFAULT_MAX_DRAIN;
    private static final int MAX_TRACKED_PEER_MANAGERS = 256;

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

    private record PeerCheck(WeakReference<Object> checkedPeer, Boolean peerAlive) {
        private static final PeerCheck NONE = new PeerCheck(null, null);
    }

    private static final class PeerTracker {
        private final SwingUndoShadowStack stack = new SwingUndoShadowStack(false);

        synchronized PeerCheck onAddEdit(final Object incoming, final Boolean editAlive, final int limit) {
            stack.pruneExpiredIfNeeded();
            if (limit == 0) {
                stack.clear();
                return PeerCheck.NONE;
            }
            final Object previous = stack.peekTail();
            WeakReference<Object> checkedPeer = null;
            Boolean peerAlive = null;
            if (previous != null && previous != incoming && previous instanceof UndoableEdit previousEdit) {
                checkedPeer = new WeakReference<>(previous);
                peerAlive = SwingUndoShadowStack.safeIsAlive(previousEdit);
            }
            stack.applyAddEdit(incoming, previous, editAlive, peerAlive, limit);
            return new PeerCheck(checkedPeer, peerAlive);
        }

        synchronized void onUndo(final int limit, final boolean canUndo, final boolean canRedo) {
            stack.onUndo(limit, canUndo, canRedo);
        }

        synchronized void onRedo(final int limit, final boolean canUndo, final boolean canRedo) {
            stack.onRedo(limit, canUndo, canRedo);
        }

        synchronized void onUndoOrRedo(
                final int limit,
                final boolean canUndo,
                final boolean canRedo,
                final String undoName,
                final String redoName) {
            stack.onUndoOrRedo(limit, canUndo, canRedo, undoName, redoName, true);
        }
    }

    private static final BiConsumer<Object, Object> INGRESS = SwingUndoBridge::accept;
    private static final BoundedUndoBridgeQueue<Operation> QUEUE = new BoundedUndoBridgeQueue<>(MAX_PENDING, MAX_DRAIN);
    private static final Object PEER_LOCK = new Object();
    private static final ReferenceQueue<Object> COLLECTED_MANAGERS = new ReferenceQueue<>();
    private static final Object LAZY_PRIMITIVE_LOCK = new Object();
    private static final ReferenceQueue<Object> COLLECTED_LAZY_PRIMITIVE_EDITS = new ReferenceQueue<>();
    private static final Set<SwingUndoShadowStack.IdentityWeakKey> LAZY_PRIMITIVE_AFTER_POPULATED = new HashSet<>();
    private static final Map<SwingUndoShadowStack.IdentityWeakKey, PeerTracker> PEER_TRACKERS_BY_MANAGER =
            new LinkedHashMap<>(16, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(
                        final Map.Entry<SwingUndoShadowStack.IdentityWeakKey, PeerTracker> eldest) {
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
        clearLazyPrimitiveAfterPopulated();
    }

    /** Terminal shutdown: subsequent notifications are ignored. */
    public static void close() {
        QUEUE.close();
        clearTrackedPeers();
        clearLazyPrimitiveAfterPopulated();
    }

    /**
     * Weakly records that {@code edit} has completed {@code undo()} and populated its lazy
     * primitive after-state fields, without strongly retaining {@code edit}.
     *
     * @param edit host {@code UndoableEdit} instance whose lazy primitive after-state is populated
     */
    public static void markLazyPrimitiveAfterPopulated(final Object edit) {
        if (edit == null) {
            return;
        }
        synchronized (LAZY_PRIMITIVE_LOCK) {
            pruneCollectedLazyPrimitiveEditsLocked();
            final SwingUndoShadowStack.IdentityWeakKey lookup = new SwingUndoShadowStack.IdentityWeakKey(edit);
            if (!LAZY_PRIMITIVE_AFTER_POPULATED.contains(lookup)) {
                LAZY_PRIMITIVE_AFTER_POPULATED.add(
                        new SwingUndoShadowStack.IdentityWeakKey(edit, COLLECTED_LAZY_PRIMITIVE_EDITS));
            }
        }
    }

    /**
     * Reports whether {@code edit} was previously recorded as having populated its lazy primitive
     * after-state fields, without retaining a strong reference.
     *
     * @param edit host {@code UndoableEdit} instance to query
     * @return {@code true} if {@code edit} was recorded as populated
     */
    public static boolean wasLazyPrimitiveAfterPopulated(final Object edit) {
        if (edit == null) {
            return false;
        }
        synchronized (LAZY_PRIMITIVE_LOCK) {
            pruneCollectedLazyPrimitiveEditsLocked();
            return LAZY_PRIMITIVE_AFTER_POPULATED.contains(new SwingUndoShadowStack.IdentityWeakKey(edit));
        }
    }

    static void accept(final Object manager, final Object payload) {
        if (OP_LAZY_PRIMITIVE_POPULATED.equals(payload)) {
            if (manager != null) {
                markLazyPrimitiveAfterPopulated(manager);
            }
            return;
        }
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
                undoName = canUndo ? SwingUndoShadowStack.safeUndoPresentationName(standardManager) : null;
                redoName = canRedo ? SwingUndoShadowStack.safeRedoPresentationName(standardManager) : null;
            }
            Boolean editAlive = null;
            WeakReference<Object> checkedPeer = null;
            Boolean peerAlive = null;
            if (operation == Operation.ADD_EDIT && edit instanceof UndoableEdit incoming) {
                editAlive = SwingUndoShadowStack.safeIsAlive(incoming);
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

    private static PeerTracker getPeerTracker(final Object manager) {
        synchronized (PEER_LOCK) {
            pruneCollectedPeersLocked();
            return PEER_TRACKERS_BY_MANAGER.get(new SwingUndoShadowStack.IdentityWeakKey(manager));
        }
    }

    private static PeerTracker getOrCreatePeerTracker(final Object manager) {
        synchronized (PEER_LOCK) {
            pruneCollectedPeersLocked();
            final SwingUndoShadowStack.IdentityWeakKey lookup = new SwingUndoShadowStack.IdentityWeakKey(manager);
            final PeerTracker existing = PEER_TRACKERS_BY_MANAGER.get(lookup);
            if (existing != null) {
                return existing;
            }
            final PeerTracker created = new PeerTracker();
            PEER_TRACKERS_BY_MANAGER.put(
                    new SwingUndoShadowStack.IdentityWeakKey(manager, COLLECTED_MANAGERS), created);
            return created;
        }
    }

    private static void removeTrackedPeer(final Object manager) {
        synchronized (PEER_LOCK) {
            pruneCollectedPeersLocked();
            PEER_TRACKERS_BY_MANAGER.remove(new SwingUndoShadowStack.IdentityWeakKey(manager));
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

    private static void clearLazyPrimitiveAfterPopulated() {
        synchronized (LAZY_PRIMITIVE_LOCK) {
            LAZY_PRIMITIVE_AFTER_POPULATED.clear();
            while (COLLECTED_LAZY_PRIMITIVE_EDITS.poll() != null) {
                // Drain stale reference notifications after reset.
            }
        }
    }

    private static void pruneCollectedLazyPrimitiveEditsLocked() {
        for (Object expired; (expired = COLLECTED_LAZY_PRIMITIVE_EDITS.poll()) != null; ) {
            LAZY_PRIMITIVE_AFTER_POPULATED.remove(expired);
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
        clearLazyPrimitiveAfterPopulated();
    }
}
