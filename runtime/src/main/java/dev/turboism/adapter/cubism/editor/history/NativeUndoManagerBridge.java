package dev.turboism.adapter.cubism.editor.history;

import java.lang.ref.WeakReference;
import java.util.Objects;
import java.util.Optional;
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

    private static final BiConsumer<Object, Object> INGRESS = NativeUndoManagerBridge::accept;
    private static final BoundedUndoBridgeQueue<Operation> QUEUE = new BoundedUndoBridgeQueue<>(MAX_PENDING, MAX_DRAIN);
    private static final AtomicReference<WeakReference<Object>> PRIMARY_MANAGER = new AtomicReference<>();
    private static final AtomicLong PRIMARY_SKIPPED = new AtomicLong();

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
        QUEUE.bind(drainRequest);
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
        PRIMARY_MANAGER.set(null);
        QUEUE.unbind();
    }

    /** Terminal shutdown: subsequent notifications are ignored. */
    public static void close() {
        PRIMARY_MANAGER.set(null);
        QUEUE.close();
    }

    static void accept(final Object manager, final Object payload) {
        QUEUE.accept(
                manager,
                payload,
                NativeUndoManagerBridge::skipIfPrimaryManager,
                Operation.ADD_EDIT,
                NativeUndoManagerBridge::parseOperation);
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

    static long overflowCount() {
        return QUEUE.overflowCount();
    }

    static long failureCount() {
        return QUEUE.failureCount();
    }

    /** Resets bridge state and counters. Intended for tests only. */
    static void reset() {
        QUEUE.reset();
        PRIMARY_MANAGER.set(null);
        PRIMARY_SKIPPED.set(0L);
    }
}
