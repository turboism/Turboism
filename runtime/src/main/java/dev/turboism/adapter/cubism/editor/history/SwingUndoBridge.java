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
 * Fail-closed, enqueue-only static bridge that the Swing {@code UndoManager} transformer calls.
 *
 * <p>The injected bytecode invokes {@link #ingress()} inline on the host's thread during
 * {@code addEdit}, {@code undo}, {@code redo}, {@code undoOrRedo}, or {@code discardAllEdits}.
 * This bridge never reads host state, never polls, and never throws: it records weak references
 * to the host {@code UndoManager} and optional {@code UndoableEdit} into a bounded queue and
 * requests an asynchronous event-thread drain.</p>
 */
public final class SwingUndoBridge {

    static final String OP_ADD_EDIT = "addEdit";
    static final String OP_UNDO = "undo";
    static final String OP_REDO = "redo";
    static final String OP_UNDO_OR_REDO = "undoOrRedo";
    static final String OP_DISCARD_ALL_EDITS = "discardAllEdits";
    static final String OP_END_GROUP = "endGroup";

    /** Bound on queued events; reaching it drops the newest event and increments overflow. */
    static final int MAX_PENDING = 128;

    private static final int MAX_DRAIN = 128;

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

    private record RawEvent(WeakReference<Object> managerRef, Operation operation, WeakReference<Object> editRef) {}

    private static final BiConsumer<Object, Object> INGRESS = SwingUndoBridge::accept;

    private static final Queue<RawEvent> PENDING = new ConcurrentLinkedQueue<>();
    private static final AtomicInteger PENDING_COUNT = new AtomicInteger();
    private static final AtomicReference<Runnable> DRAIN_REQUEST = new AtomicReference<>();
    private static final AtomicLong NOTIFICATIONS = new AtomicLong();
    private static final AtomicLong DRAINED = new AtomicLong();
    private static final AtomicLong UNBOUND = new AtomicLong();
    private static final AtomicLong OVERFLOWED = new AtomicLong();
    private static final AtomicLong EXPIRED = new AtomicLong();
    private static final AtomicLong FAILURES = new AtomicLong();

    private static volatile boolean closed;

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
        DRAIN_REQUEST.set(Objects.requireNonNull(drainRequest, "drainRequest"));
    }

    /** Releases the active drain scheduler and clears queued weak references. */
    public static void unbind() {
        DRAIN_REQUEST.set(null);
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
     * <p>Events whose {@code UndoManager} has already been garbage-collected are skipped and
     * counted.</p>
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

    static long drainedCount() {
        return DRAINED.get();
    }

    static long unboundCount() {
        return UNBOUND.get();
    }

    static long overflowCount() {
        return OVERFLOWED.get();
    }

    static long expiredCount() {
        return EXPIRED.get();
    }

    static long failureCount() {
        return FAILURES.get();
    }

    /** Resets bridge state and counters. Intended for tests only. */
    static void reset() {
        DRAIN_REQUEST.set(null);
        PENDING.clear();
        PENDING_COUNT.set(0);
        NOTIFICATIONS.set(0L);
        DRAINED.set(0L);
        UNBOUND.set(0L);
        OVERFLOWED.set(0L);
        EXPIRED.set(0L);
        FAILURES.set(0L);
        closed = false;
    }
}
