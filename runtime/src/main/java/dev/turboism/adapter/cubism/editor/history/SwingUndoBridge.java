package dev.turboism.adapter.cubism.editor.history;

import java.util.Objects;
import java.util.Optional;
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
    static final int MAX_PENDING = BoundedUndoBridgeQueue.DEFAULT_MAX_PENDING;

    private static final int MAX_DRAIN = BoundedUndoBridgeQueue.DEFAULT_MAX_DRAIN;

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

    private static final BiConsumer<Object, Object> INGRESS = SwingUndoBridge::accept;
    private static final BoundedUndoBridgeQueue<Operation> QUEUE = new BoundedUndoBridgeQueue<>(MAX_PENDING, MAX_DRAIN);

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
    }

    /** Terminal shutdown: subsequent notifications are ignored. */
    public static void close() {
        QUEUE.close();
    }

    static void accept(final Object manager, final Object payload) {
        QUEUE.accept(manager, payload, Operation.ADD_EDIT, SwingUndoBridge::parseOperation);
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
    }
}
