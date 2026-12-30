package dev.turboism.adapter.cubism.editor.history;

import dev.turboism.core.event.DeferredSemanticLifecycleScope;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.sdk.cubism.event.HistoryLifecycleEvent;
import java.lang.ref.WeakReference;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BiConsumer;
import java.util.function.BiPredicate;
import java.util.function.Consumer;

/**
 * Fail-closed static bridge invoked by the {@code CUndoManager} bytecode transformer.
 *
 * <p>The injected bytecode uses two decoupled loader-neutral callbacks:</p>
 * <ul>
 *   <li>{@link #vetoIngress()} runs at method entry for {@code addEdit}, {@code undo},
 *       {@code redo}, {@code clear}, {@code revert}, and {@code undoRedoTo} to consult the
 *       synchronous {@link HistoryLifecycleEvent.BeforeVeto} channel without enqueueing any
 *       observation.</li>
 *   <li>{@link #observeIngress()} runs only on normal method return with verified state change
 *       (including {@code createGroupUndoForAllHistory}), skipping the active primary document
 *       manager and enqueueing weak references for asynchronous event-thread draining.</li>
 * </ul>
 *
 * <p>This bridge never reads host state, never polls, and never throws.</p>
 */
public final class NativeUndoManagerBridge {

    static final String OP_ADD_EDIT = "addEdit";
    static final String OP_UNDO = "undo";
    static final String OP_REDO = "redo";
    static final String OP_CLEAR = "clear";
    static final String OP_REVERT = "revert";
    static final String OP_UNDO_REDO_TO = "undoRedoTo";
    static final String OP_GROUP_CLEAR = "createGroupUndoForAllHistory";

    /** Bound on queued events; reaching it drops the newest event and increments overflow. */
    static final int MAX_PENDING = BoundedUndoBridgeQueue.DEFAULT_MAX_PENDING;

    private static final int MAX_DRAIN = BoundedUndoBridgeQueue.DEFAULT_MAX_DRAIN;

    /** Classified {@code CUndoManager} state-mutation hook operation. */
    public enum Operation {
        /** An edit was appended via {@code CUndoManager.addEdit(ACUndoable)}. */
        ADD_EDIT,
        /** An undo step was executed via {@code CUndoManager.undo()}. */
        UNDO,
        /** A redo step was executed via {@code CUndoManager.redo()}. */
        REDO,
        /** All edits were cleared via {@code CUndoManager.clear()}. */
        CLEAR,
        /** History was reverted via {@code CUndoManager.revert()}. */
        REVERT,
        /** Cursor moved via {@code CUndoManager.undoRedoTo(int)}. */
        UNDO_REDO_TO,
        /** All edits were grouped and cleared via {@code CUndoManager.createGroupUndoForAllHistory(String, boolean)}. */
        GROUP_CLEAR
    }

    /**
     * Synchronous entry veto channel the injected hook consults before the host operation runs.
     *
     * <p>The runtime session binds the session history publisher here, so the consult publishes
     * {@link HistoryLifecycleEvent.BeforeVeto} on the calling thread inside a callback scope.</p>
     */
    @FunctionalInterface
    public interface HistoryVeto {
        /**
         * Consults every subscriber of one pending history entry.
         *
         * @param kind the operation that is about to run
         * @param targetPosition the requested cursor position, empty when the operation has none
         * @return {@code true} when a subscriber cancelled the operation
         */
        boolean vetoed(HistoryLifecycleEvent.Kind kind, Optional<Integer> targetPosition);
    }

    /**
     * One drained {@code CUndoManager} event delivered on the host event thread.
     *
     * <p>Consumers must not strongly retain {@code manager} or {@code edit} beyond the drain
     * call.</p>
     *
     * @param manager {@code CUndoManager} instance that emitted the event
     * @param operation classified hook operation
     * @param edit optional {@code ACUndoable} passed to {@code addEdit}
     */
    public record DrainedEvent(Object manager, Operation operation, Optional<Object> edit) {
        /**
         * Validates non-null components of a drained native undo manager event.
         *
         * @param manager {@code CUndoManager} instance
         * @param operation classified hook operation
         * @param edit optional {@code ACUndoable} argument
         */
        public DrainedEvent {
            Objects.requireNonNull(manager, "manager");
            Objects.requireNonNull(operation, "operation");
            edit = Objects.requireNonNull(edit, "edit");
        }
    }

    private static final BiPredicate<Object, Object> VETO_INGRESS = NativeUndoManagerBridge::decideVeto;
    private static final BiConsumer<Object, Object> OBSERVE_INGRESS = NativeUndoManagerBridge::observe;
    private static final BoundedUndoBridgeQueue<Operation> QUEUE = new BoundedUndoBridgeQueue<>(MAX_PENDING, MAX_DRAIN);
    private static final AtomicReference<HistoryVeto> VETO = new AtomicReference<>();
    private static final AtomicReference<WeakReference<Object>> PRIMARY_MANAGER = new AtomicReference<>();
    private static final AtomicLong PRIMARY_SKIPPED = new AtomicLong();
    private static final AtomicLong VETOED = new AtomicLong();
    private static volatile boolean closed;

    private NativeUndoManagerBridge() {}

    /** {@return the loader-neutral entry veto callback published into the veto slot} */
    public static BiPredicate<Object, Object> vetoIngress() {
        return VETO_INGRESS;
    }

    /** {@return the loader-neutral post-return observation callback published into the observe slot} */
    public static BiConsumer<Object, Object> observeIngress() {
        return OBSERVE_INGRESS;
    }

    /**
     * Binds the synchronous entry veto channel for the active runtime session.
     *
     * @param veto consult that publishes one pre-operation veto per pending entry
     */
    public static void bindVeto(final HistoryVeto veto) {
        VETO.set(Objects.requireNonNull(veto, "veto"));
    }

    /** Releases the synchronous entry veto channel so host operations proceed unfiltered. */
    public static void clearVeto() {
        VETO.set(null);
    }

    /**
     * Binds the enqueue-only drain scheduler for the active runtime session.
     *
     * @param drainRequest callback invoked to schedule draining queued events
     */
    public static void bind(final Runnable drainRequest) {
        QUEUE.bind(drainRequest);
    }

    /**
     * Registers the active primary document's {@code CUndoManager} so observation callbacks for
     * that instance are skipped without allocating or scheduling a drain.
     *
     * <p>The synchronous entry veto is not affected: a locked history stack must also block the
     * active document's own manager.</p>
     *
     * @param manager primary document {@code CUndoManager} instance, or {@code null} to clear
     */
    public static void setPrimaryManager(final Object manager) {
        if (manager == null) {
            clearPrimaryManager();
        } else {
            PRIMARY_MANAGER.set(new WeakReference<>(manager));
        }
    }

    /** Clears the registered primary document {@code CUndoManager} identity. */
    public static void clearPrimaryManager() {
        PRIMARY_MANAGER.set(null);
    }

    /** Releases the active drain scheduler, entry veto, primary identity, and queued weak references. */
    public static void unbind() {
        VETO.set(null);
        PRIMARY_MANAGER.set(null);
        QUEUE.unbind();
    }

    /** Terminal shutdown: subsequent notifications are ignored. */
    public static void close() {
        closed = true;
        VETO.set(null);
        PRIMARY_MANAGER.set(null);
        QUEUE.close();
    }

    /**
     * Answers the injected entry veto decision without enqueueing an observation: {@code true} when
     * this entry must not run.
     *
     * <p>History move entries ({@link Operation#UNDO_REDO_TO}, {@link Operation#UNDO}, and
     * {@link Operation#REDO}) are allowed through without consulting the veto channel while the
     * calling thread is already inside an SDK-initiated move on {@code manager}, because
     * {@link EditorHistorySnapshotProvider} already consulted {@link HistoryLifecycleEvent.BeforeVeto}
     * with the exact operation kind and target position.</p>
     *
     * @param manager {@code CUndoManager} instance about to mutate its state
     * @param payload the {@code addEdit} argument or the operation token of a void entry
     * @return {@code true} when a subscriber vetoed the entry
     */
    static boolean decideVeto(final Object manager, final Object payload) {
        try {
            if (closed || manager == null) {
                return false;
            }
            final Operation operation = payload instanceof String token ? parseOperation(token) : Operation.ADD_EDIT;
            if (operation == null) {
                return false;
            }
            if (isMoveOperation(operation) && NativeEditIngress.isSdkMoveActiveOnCurrentThread(manager)) {
                return false;
            }
            if (consultVeto(operation)) {
                DeferredSemanticLifecycleScope.recordVeto();
                return true;
            }
            if (isMoveOperation(operation)) {
                DeferredSemanticLifecycleScope.activateBeforeIfPresent();
            }
            return false;
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            return false;
        }
    }

    private static boolean isMoveOperation(final Operation operation) {
        return operation == Operation.UNDO_REDO_TO || operation == Operation.UNDO || operation == Operation.REDO;
    }

    /**
     * Enqueues a verified post-return observation for asynchronous event-thread draining.
     *
     * @param manager {@code CUndoManager} instance whose state changed
     * @param payload the {@code addEdit} argument or the operation token
     */
    static void observe(final Object manager, final Object payload) {
        QUEUE.accept(
                manager,
                payload,
                NativeUndoManagerBridge::skipIfPrimaryManager,
                Operation.ADD_EDIT,
                NativeUndoManagerBridge::parseOperation);
    }

    private static boolean consultVeto(final Operation operation) {
        final HistoryVeto veto = VETO.get();
        if (veto == null) {
            return false;
        }
        if (veto.vetoed(kindOf(operation), targetPositionOf(operation))) {
            VETOED.incrementAndGet();
            return true;
        }
        return false;
    }

    /**
     * Drains up to {@value #MAX_DRAIN} queued events in arrival order.
     *
     * @param sink consumer invoked for each still-live event
     * @return number of live events delivered to {@code sink}
     */
    public static int drain(final Consumer<DrainedEvent> sink) {
        Objects.requireNonNull(sink, "sink");
        return QUEUE.drain((manager, operation, edit) -> sink.accept(new DrainedEvent(manager, operation, edit)));
    }

    static boolean isPrimaryManager(final Object manager) {
        final WeakReference<Object> ref = PRIMARY_MANAGER.get();
        return ref != null && ref.get() == manager;
    }

    private static boolean skipIfPrimaryManager(final Object manager) {
        if (isPrimaryManager(manager)) {
            PRIMARY_SKIPPED.incrementAndGet();
            return true;
        }
        return false;
    }

    /**
     * Maps one classified entry onto the {@link HistoryLifecycleEvent.Kind} the veto state reports.
     *
     * <p>{@code clear}, {@code createGroupUndoForAllHistory}, and {@code revert} discard or rewind
     * the whole stack rather than a single step, so they report {@code MOVE_TO}: the history cursor
     * is moved, and no existing SDK enum constant has to grow for them.</p>
     *
     * @param operation the classified hook operation
     * @return the reported kind
     */
    static HistoryLifecycleEvent.Kind kindOf(final Operation operation) {
        return switch (operation) {
            case ADD_EDIT -> HistoryLifecycleEvent.Kind.RECORD;
            case UNDO -> HistoryLifecycleEvent.Kind.UNDO;
            case REDO -> HistoryLifecycleEvent.Kind.REDO;
            case CLEAR, REVERT, UNDO_REDO_TO, GROUP_CLEAR -> HistoryLifecycleEvent.Kind.MOVE_TO;
        };
    }

    /**
     * Returns the requested cursor position a veto state reports for one entry.
     *
     * @param operation the classified hook operation
     * @return {@code 0} for {@code clear} and {@code createGroupUndoForAllHistory}, empty otherwise
     */
    static Optional<Integer> targetPositionOf(final Operation operation) {
        return operation == Operation.CLEAR || operation == Operation.GROUP_CLEAR ? Optional.of(0) : Optional.empty();
    }

    private static Operation parseOperation(final String token) {
        return switch (token) {
            case OP_ADD_EDIT -> Operation.ADD_EDIT;
            case OP_UNDO -> Operation.UNDO;
            case OP_REDO -> Operation.REDO;
            case OP_CLEAR -> Operation.CLEAR;
            case OP_REVERT -> Operation.REVERT;
            case OP_UNDO_REDO_TO -> Operation.UNDO_REDO_TO;
            case OP_GROUP_CLEAR -> Operation.GROUP_CLEAR;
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

    static long primarySkippedCount() {
        return PRIMARY_SKIPPED.get();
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

    static long failureCount() {
        return QUEUE.failureCount();
    }

    static long vetoedCount() {
        return VETOED.get();
    }

    /** Resets bridge state and counters. Intended for tests only. */
    static void reset() {
        closed = false;
        QUEUE.reset();
        VETO.set(null);
        PRIMARY_MANAGER.set(null);
        PRIMARY_SKIPPED.set(0L);
        VETOED.set(0L);
    }
}
