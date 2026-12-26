package dev.turboism.adapter.cubism.editor.history;

import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.sdk.cubism.event.HistoryLifecycleEvent;
import java.lang.ref.WeakReference;
import java.util.Objects;
import java.util.Optional;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BiPredicate;
import java.util.function.Consumer;

/**
 * Fail-closed static bridge invoked by the {@code CUndoManager} bytecode transformer.
 *
 * <p>The injected bytecode calls {@link #ingress()} inline on the host's thread whenever any
 * {@code CUndoManager} executes {@code addEdit}, {@code undo}, {@code redo}, {@code clear},
 * {@code revert}, or {@code undoRedoTo}, and acts on the returned decision before the host method
 * body runs.</p>
 *
 * <p>The decision is the synchronous {@link HistoryLifecycleEvent.BeforeVeto} consult, so it runs
 * for every manager the host owns — including the active primary document — because a locked
 * history stack applies to all of them. When no subscriber vetoes, the observation path stays as
 * light as before: it records weak references to the manager and optional edit into a bounded queue
 * and requests one asynchronous event-thread drain. This bridge never reads host state, never polls,
 * and never throws.</p>
 */
public final class NativeUndoManagerBridge {

    static final String OP_ADD_EDIT = "addEdit";
    static final String OP_UNDO = "undo";
    static final String OP_REDO = "redo";
    static final String OP_CLEAR = "clear";
    static final String OP_REVERT = "revert";
    static final String OP_UNDO_REDO_TO = "undoRedoTo";

    /** Bound on queued events; reaching it drops the newest event and increments overflow. */
    static final int MAX_PENDING = 128;

    private static final int MAX_DRAIN = 128;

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
        UNDO_REDO_TO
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

    private record RawEvent(WeakReference<Object> managerRef, Operation operation, WeakReference<Object> editRef) {}

    private static final BiPredicate<Object, Object> INGRESS = NativeUndoManagerBridge::decide;

    private static final Queue<RawEvent> PENDING = new ConcurrentLinkedQueue<>();
    private static final AtomicInteger PENDING_COUNT = new AtomicInteger();
    private static final AtomicReference<Runnable> DRAIN_REQUEST = new AtomicReference<>();
    private static final AtomicReference<HistoryVeto> VETO = new AtomicReference<>();
    private static final AtomicReference<WeakReference<Object>> PRIMARY_MANAGER = new AtomicReference<>();
    private static final AtomicLong NOTIFICATIONS = new AtomicLong();
    private static final AtomicLong PRIMARY_SKIPPED = new AtomicLong();
    private static final AtomicLong DRAINED = new AtomicLong();
    private static final AtomicLong UNBOUND = new AtomicLong();
    private static final AtomicLong OVERFLOWED = new AtomicLong();
    private static final AtomicLong EXPIRED = new AtomicLong();
    private static final AtomicLong FAILURES = new AtomicLong();
    private static final AtomicLong VETOED = new AtomicLong();

    private static volatile boolean closed;

    private NativeUndoManagerBridge() {}

    /** {@return the loader-neutral entry decision published into the system-property slot} */
    public static BiPredicate<Object, Object> ingress() {
        return INGRESS;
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
        DRAIN_REQUEST.set(Objects.requireNonNull(drainRequest, "drainRequest"));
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
        DRAIN_REQUEST.set(null);
        VETO.set(null);
        PRIMARY_MANAGER.set(null);
        clearPending();
    }

    /** Terminal shutdown: subsequent notifications are ignored. */
    public static void close() {
        closed = true;
        unbind();
    }

    /**
     * Answers the injected entry decision: {@code true} when this entry must not run.
     *
     * @param manager {@code CUndoManager} instance about to mutate its state
     * @param payload the {@code addEdit} argument or the operation token of a void entry
     * @return {@code true} when a subscriber vetoed the entry
     */
    static boolean decide(final Object manager, final Object payload) {
        NOTIFICATIONS.incrementAndGet();
        try {
            if (closed || manager == null) {
                return false;
            }
            final Operation operation = operationOf(payload);
            if (operation == null) {
                FAILURES.incrementAndGet();
                return false;
            }
            if (isVetoed(operation)) {
                VETOED.incrementAndGet();
                return true;
            }
            observe(manager, operation, payload);
            return false;
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            FAILURES.incrementAndGet();
            return false;
        }
    }

    private static boolean isVetoed(final Operation operation) {
        final HistoryVeto veto = VETO.get();
        if (veto == null) {
            return false;
        }
        try {
            return veto.vetoed(kindOf(operation), targetPositionOf(operation));
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            FAILURES.incrementAndGet();
            return false;
        }
    }

    private static void observe(final Object manager, final Operation operation, final Object payload) {
        if (isPrimaryManager(manager)) {
            PRIMARY_SKIPPED.incrementAndGet();
            return;
        }
        final Runnable drainRequest = DRAIN_REQUEST.get();
        if (drainRequest == null) {
            UNBOUND.incrementAndGet();
            return;
        }
        if (PENDING_COUNT.get() >= MAX_PENDING) {
            OVERFLOWED.incrementAndGet();
            return;
        }
        final Object edit = operation == Operation.ADD_EDIT ? payload : null;
        if (!tryReservePendingSlot()) {
            OVERFLOWED.incrementAndGet();
            return;
        }
        boolean enqueued = false;
        try {
            PENDING.add(new RawEvent(
                    new WeakReference<>(manager), operation, edit == null ? null : new WeakReference<>(edit)));
            enqueued = true;
        } finally {
            if (!enqueued) {
                decrementPendingCount();
            }
        }
        try {
            drainRequest.run();
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            FAILURES.incrementAndGet();
        }
    }

    /**
     * Drains up to {@value #MAX_DRAIN} queued events in arrival order.
     *
     * @param sink consumer invoked for each still-live event
     * @return number of live events delivered to {@code sink}
     */
    public static int drain(final Consumer<DrainedEvent> sink) {
        Objects.requireNonNull(sink, "sink");
        int count = 0;
        while (count < MAX_DRAIN) {
            final RawEvent raw = PENDING.poll();
            if (raw == null) {
                break;
            }
            decrementPendingCount();
            final Object manager = raw.managerRef().get();
            if (manager == null) {
                EXPIRED.incrementAndGet();
                continue;
            }
            final Object edit = raw.editRef() == null ? null : raw.editRef().get();
            count++;
            DRAINED.incrementAndGet();
            try {
                sink.accept(new DrainedEvent(manager, raw.operation(), Optional.ofNullable(edit)));
            } catch (Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                FAILURES.incrementAndGet();
            }
        }
        return count;
    }

    static boolean isPrimaryManager(final Object manager) {
        final WeakReference<Object> ref = PRIMARY_MANAGER.get();
        return ref != null && ref.get() == manager;
    }

    /**
     * Maps one classified entry onto the {@link HistoryLifecycleEvent.Kind} the veto state reports.
     *
     * <p>{@code clear} and {@code revert} discard or rewind the whole stack rather than a single
     * step, so they report {@code MOVE_TO}: the history cursor is moved, and no existing SDK enum
     * constant has to grow for them.</p>
     *
     * @param operation the classified hook operation
     * @return the reported kind
     */
    static HistoryLifecycleEvent.Kind kindOf(final Operation operation) {
        return switch (operation) {
            case ADD_EDIT -> HistoryLifecycleEvent.Kind.RECORD;
            case UNDO -> HistoryLifecycleEvent.Kind.UNDO;
            case REDO -> HistoryLifecycleEvent.Kind.REDO;
            case CLEAR, REVERT, UNDO_REDO_TO -> HistoryLifecycleEvent.Kind.MOVE_TO;
        };
    }

    /**
     * Returns the requested cursor position a veto state reports for one entry.
     *
     * @param operation the classified hook operation
     * @return {@code 0} for {@code clear}, empty otherwise
     */
    static Optional<Integer> targetPositionOf(final Operation operation) {
        return operation == Operation.CLEAR ? Optional.of(0) : Optional.empty();
    }

    private static Operation operationOf(final Object payload) {
        return payload instanceof String token ? parseOperation(token) : Operation.ADD_EDIT;
    }

    private static Operation parseOperation(final String token) {
        return switch (token) {
            case OP_ADD_EDIT -> Operation.ADD_EDIT;
            case OP_UNDO -> Operation.UNDO;
            case OP_REDO -> Operation.REDO;
            case OP_CLEAR -> Operation.CLEAR;
            case OP_REVERT -> Operation.REVERT;
            case OP_UNDO_REDO_TO -> Operation.UNDO_REDO_TO;
            default -> null;
        };
    }

    private static boolean tryReservePendingSlot() {
        while (true) {
            final int current = PENDING_COUNT.get();
            if (current >= MAX_PENDING) {
                return false;
            }
            if (PENDING_COUNT.compareAndSet(current, current + 1)) {
                return true;
            }
        }
    }

    private static void decrementPendingCount() {
        PENDING_COUNT.updateAndGet(current -> current > 0 ? current - 1 : 0);
    }

    private static void clearPending() {
        while (PENDING.poll() != null) {
            decrementPendingCount();
        }
        if (PENDING.isEmpty()) {
            PENDING_COUNT.set(0);
        }
    }

    static boolean hasPending() {
        return !PENDING.isEmpty();
    }

    static int pendingCount() {
        return PENDING_COUNT.get();
    }

    static long notificationCount() {
        return NOTIFICATIONS.get();
    }

    static long primarySkippedCount() {
        return PRIMARY_SKIPPED.get();
    }

    static long drainedCount() {
        return DRAINED.get();
    }

    static long unboundCount() {
        return UNBOUND.get();
    }

    static long overflowCount() {
        return OVERFLOWED.get();
    }

    static long failureCount() {
        return FAILURES.get();
    }

    static long vetoedCount() {
        return VETOED.get();
    }

    /** Resets bridge state and counters. Intended for tests only. */
    static void reset() {
        DRAIN_REQUEST.set(null);
        VETO.set(null);
        PRIMARY_MANAGER.set(null);
        PENDING.clear();
        PENDING_COUNT.set(0);
        NOTIFICATIONS.set(0L);
        PRIMARY_SKIPPED.set(0L);
        DRAINED.set(0L);
        UNBOUND.set(0L);
        OVERFLOWED.set(0L);
        EXPIRED.set(0L);
        FAILURES.set(0L);
        VETOED.set(0L);
        closed = false;
    }
}
