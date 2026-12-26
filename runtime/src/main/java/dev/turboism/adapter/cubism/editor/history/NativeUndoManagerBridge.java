package dev.turboism.adapter.cubism.editor.history;

import dev.turboism.core.runtime.work.FatalErrors;
import java.lang.ref.WeakReference;
import java.util.Objects;
import java.util.Optional;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

/**
 * Fail-closed, enqueue-only static bridge invoked by the {@code CUndoManager} bytecode transformer.
 *
 * <p>The injected bytecode calls {@link #ingress()} inline on the host's thread whenever any
 * {@code CUndoManager} executes {@code addEdit}, {@code undo}, {@code redo}, {@code clear},
 * {@code revert}, or {@code undoRedoTo}. This bridge never reads host state, never polls, and
 * never throws: it records weak references to the manager and optional edit into a bounded queue
 * and requests an asynchronous event-thread drain.</p>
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

    private static final BiConsumer<Object, Object> INGRESS = NativeUndoManagerBridge::accept;

    private static final Queue<RawEvent> PENDING = new ConcurrentLinkedQueue<>();
    private static final AtomicInteger PENDING_COUNT = new AtomicInteger();
    private static final AtomicReference<Runnable> DRAIN_REQUEST = new AtomicReference<>();
    private static final AtomicReference<WeakReference<Object>> PRIMARY_MANAGER = new AtomicReference<>();
    private static final AtomicLong NOTIFICATIONS = new AtomicLong();
    private static final AtomicLong PRIMARY_SKIPPED = new AtomicLong();
    private static final AtomicLong DRAINED = new AtomicLong();
    private static final AtomicLong UNBOUND = new AtomicLong();
    private static final AtomicLong OVERFLOWED = new AtomicLong();
    private static final AtomicLong EXPIRED = new AtomicLong();
    private static final AtomicLong FAILURES = new AtomicLong();

    private static volatile boolean closed;

    private NativeUndoManagerBridge() {}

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
        DRAIN_REQUEST.set(Objects.requireNonNull(drainRequest, "drainRequest"));
    }

    /**
     * Registers the active primary document's {@code CUndoManager} so hook callbacks for that
     * instance are skipped in {@link #accept} without allocating or scheduling a drain.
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

    /** Releases the active drain scheduler, primary manager identity, and queued weak references. */
    public static void unbind() {
        DRAIN_REQUEST.set(null);
        PRIMARY_MANAGER.set(null);
        clearPending();
    }

    /** Terminal shutdown: subsequent notifications are ignored. */
    public static void close() {
        closed = true;
        unbind();
    }

    static void accept(final Object manager, final Object payload) {
        NOTIFICATIONS.incrementAndGet();
        try {
            if (closed || manager == null) {
                return;
            }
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
            final Operation operation;
            final Object edit;
            if (payload instanceof String token) {
                operation = parseOperation(token);
                edit = null;
            } else {
                operation = Operation.ADD_EDIT;
                edit = payload;
            }
            if (operation == null) {
                FAILURES.incrementAndGet();
                return;
            }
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

    /** Resets bridge state and counters. Intended for tests only. */
    static void reset() {
        DRAIN_REQUEST.set(null);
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
        closed = false;
    }
}
