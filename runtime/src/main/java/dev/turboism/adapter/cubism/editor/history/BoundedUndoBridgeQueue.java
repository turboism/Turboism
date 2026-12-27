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
import java.util.function.Function;
import java.util.function.Predicate;

/**
 * Package-private bounded weak-reference event queue shared by the native and Swing undo bridges.
 *
 * <p>Each bridge owns its own instance so static state and counters stay isolated while sharing the
 * same lock-free slot reservation, weak-reference retention, batch draining, and fatal-error
 * propagation semantics.</p>
 *
 * @param <O> bridge-specific classified operation type
 */
final class BoundedUndoBridgeQueue<O> {

    /** Default bound on queued events; reaching it drops the newest event and increments overflow. */
    static final int DEFAULT_MAX_PENDING = 128;

    /** Default maximum number of live events delivered in a single {@link #drain(EventSink)} call. */
    static final int DEFAULT_MAX_DRAIN = 128;

    /** Consumer invoked for each live drained event. */
    @FunctionalInterface
    interface EventSink<O> {
        /**
         * Receives one still-live drained event.
         *
         * @param manager undo manager instance that emitted the event
         * @param operation classified hook operation
         * @param edit optional edit argument if still live
         */
        void accept(Object manager, O operation, Optional<Object> edit);
    }

    /** Consumer invoked for each live drained event with optional event-time metadata. */
    @FunctionalInterface
    interface MetadataEventSink<O> {
        /**
         * Receives one still-live drained event along with optional event-time metadata.
         *
         * @param manager undo manager instance that emitted the event
         * @param operation classified hook operation
         * @param edit optional edit argument if still live
         * @param metadata optional event-time metadata captured when the event was enqueued
         */
        void accept(Object manager, O operation, Optional<Object> edit, Object metadata);
    }

    /** Captures optional immutable event-time metadata inline when an event is enqueued. */
    @FunctionalInterface
    interface MetadataCapturer<O> {
        /**
         * Captures event-time metadata for a live hook event.
         *
         * @param manager undo manager instance that emitted the event
         * @param operation classified hook operation
         * @param edit edit argument, or {@code null} for no-arg operations
         * @return optional metadata object to store with the queued event, or {@code null}
         */
        Object capture(Object manager, O operation, Object edit);
    }

    private record RawEvent<O>(
            WeakReference<Object> managerRef, O operation, WeakReference<Object> editRef, Object metadata) {}

    private final int maxPending;
    private final int maxDrain;
    private final Queue<RawEvent<O>> pending = new ConcurrentLinkedQueue<>();
    private final AtomicInteger pendingCount = new AtomicInteger();
    private final AtomicReference<Runnable> drainRequest = new AtomicReference<>();
    private final AtomicLong notifications = new AtomicLong();
    private final AtomicLong drained = new AtomicLong();
    private final AtomicLong unbound = new AtomicLong();
    private final AtomicLong overflowed = new AtomicLong();
    private final AtomicLong expired = new AtomicLong();
    private final AtomicLong failures = new AtomicLong();

    private volatile boolean closed;

    BoundedUndoBridgeQueue() {
        this(DEFAULT_MAX_PENDING, DEFAULT_MAX_DRAIN);
    }

    BoundedUndoBridgeQueue(final int maxPending, final int maxDrain) {
        if (maxPending <= 0) {
            throw new IllegalArgumentException("maxPending must be positive: " + maxPending);
        }
        if (maxDrain <= 0) {
            throw new IllegalArgumentException("maxDrain must be positive: " + maxDrain);
        }
        this.maxPending = maxPending;
        this.maxDrain = maxDrain;
    }

    /**
     * Binds the enqueue-only drain scheduler for the active runtime session.
     *
     * @param drainRequest callback invoked to schedule draining queued events
     */
    void bind(final Runnable drainRequest) {
        this.drainRequest.set(Objects.requireNonNull(drainRequest, "drainRequest"));
    }

    /** Releases the active drain scheduler and clears queued weak references. */
    void unbind() {
        drainRequest.set(null);
        clearPending();
    }

    /** Terminal shutdown: subsequent notifications are ignored. */
    void close() {
        closed = true;
        unbind();
    }

    void accept(
            final Object manager,
            final Object payload,
            final O defaultOperation,
            final Function<String, O> operationParser) {
        accept(manager, payload, null, defaultOperation, operationParser, null);
    }

    void accept(
            final Object manager,
            final Object payload,
            final O defaultOperation,
            final Function<String, O> operationParser,
            final MetadataCapturer<O> metadataCapturer) {
        accept(manager, payload, null, defaultOperation, operationParser, metadataCapturer);
    }

    void accept(
            final Object manager,
            final Object payload,
            final Predicate<Object> skipPredicate,
            final O defaultOperation,
            final Function<String, O> operationParser) {
        accept(manager, payload, skipPredicate, defaultOperation, operationParser, null);
    }

    private void accept(
            final Object manager,
            final Object payload,
            final Predicate<Object> skipPredicate,
            final O defaultOperation,
            final Function<String, O> operationParser,
            final MetadataCapturer<O> metadataCapturer) {
        notifications.incrementAndGet();
        try {
            if (closed || manager == null) {
                return;
            }
            if (skipPredicate != null && skipPredicate.test(manager)) {
                return;
            }
            final Runnable request = drainRequest.get();
            if (request == null) {
                unbound.incrementAndGet();
                return;
            }
            if (pendingCount.get() >= maxPending) {
                overflowed.incrementAndGet();
                return;
            }
            final O operation;
            final Object edit;
            if (payload instanceof String token) {
                operation = operationParser.apply(token);
                edit = null;
            } else {
                operation = defaultOperation;
                edit = payload;
            }
            if (operation == null) {
                failures.incrementAndGet();
                return;
            }
            Object metadata = null;
            if (metadataCapturer != null) {
                try {
                    metadata = metadataCapturer.capture(manager, operation, edit);
                } catch (Throwable failure) {
                    FatalErrors.rethrowIfFatal(failure);
                    failures.incrementAndGet();
                }
            }
            enqueueChecked(manager, operation, edit, metadata, request);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            failures.incrementAndGet();
        }
    }

    boolean decide(
            final Object manager,
            final Object payload,
            final Predicate<O> vetoPredicate,
            final Predicate<Object> skipPredicate,
            final O defaultOperation,
            final Function<String, O> operationParser) {
        notifications.incrementAndGet();
        try {
            if (closed || manager == null) {
                return false;
            }
            final O operation;
            final Object edit;
            if (payload instanceof String token) {
                operation = operationParser.apply(token);
                edit = null;
            } else {
                operation = defaultOperation;
                edit = payload;
            }
            if (operation == null) {
                failures.incrementAndGet();
                return false;
            }
            if (vetoPredicate != null) {
                boolean vetoed = false;
                try {
                    vetoed = vetoPredicate.test(operation);
                } catch (Throwable failure) {
                    FatalErrors.rethrowIfFatal(failure);
                    failures.incrementAndGet();
                }
                if (vetoed) {
                    return true;
                }
            }
            if (skipPredicate != null && skipPredicate.test(manager)) {
                return false;
            }
            final Runnable request = drainRequest.get();
            if (request == null) {
                unbound.incrementAndGet();
                return false;
            }
            if (pendingCount.get() >= maxPending) {
                overflowed.incrementAndGet();
                return false;
            }
            enqueueChecked(manager, operation, edit, null, request);
            return false;
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            failures.incrementAndGet();
            return false;
        }
    }

    private void enqueueChecked(
            final Object manager, final O operation, final Object edit, final Object metadata, final Runnable request) {
        if (!tryReservePendingSlot()) {
            overflowed.incrementAndGet();
            return;
        }
        boolean enqueued = false;
        try {
            pending.add(new RawEvent<>(
                    new WeakReference<>(manager),
                    operation,
                    edit == null ? null : new WeakReference<>(edit),
                    metadata));
            enqueued = true;
        } finally {
            if (!enqueued) {
                decrementPendingCount();
            }
        }
        try {
            request.run();
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            failures.incrementAndGet();
        }
    }

    /**
     * Drains up to {@code maxDrain} live queued events in arrival order.
     *
     * @param sink consumer invoked for each still-live event
     * @return number of live events delivered to {@code sink}
     */
    int drain(final EventSink<O> sink) {
        Objects.requireNonNull(sink, "sink");
        return drainWithMetadata((manager, operation, edit, ignored) -> sink.accept(manager, operation, edit));
    }

    /**
     * Drains up to {@code maxDrain} live queued events with their event-time metadata in arrival order.
     *
     * @param sink consumer invoked for each still-live event and its optional metadata
     * @return number of live events delivered to {@code sink}
     */
    int drainWithMetadata(final MetadataEventSink<O> sink) {
        Objects.requireNonNull(sink, "sink");
        int count = 0;
        while (count < maxDrain) {
            final RawEvent<O> raw = pending.poll();
            if (raw == null) {
                break;
            }
            decrementPendingCount();
            final Object manager = raw.managerRef().get();
            if (manager == null) {
                expired.incrementAndGet();
                continue;
            }
            final Object edit = raw.editRef() == null ? null : raw.editRef().get();
            count++;
            drained.incrementAndGet();
            try {
                sink.accept(manager, raw.operation(), Optional.ofNullable(edit), raw.metadata());
            } catch (Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                failures.incrementAndGet();
            }
        }
        return count;
    }

    /** Enqueues pre-constructed weak references directly so tests can expire references deterministically. */
    void enqueueWeakForTest(
            final WeakReference<Object> managerRef, final O operation, final WeakReference<Object> editRef) {
        if (!tryReservePendingSlot()) {
            overflowed.incrementAndGet();
            return;
        }
        pending.add(new RawEvent<>(managerRef, operation, editRef, null));
    }

    private boolean tryReservePendingSlot() {
        while (true) {
            final int current = pendingCount.get();
            if (current >= maxPending) {
                return false;
            }
            if (pendingCount.compareAndSet(current, current + 1)) {
                return true;
            }
        }
    }

    private void decrementPendingCount() {
        pendingCount.updateAndGet(current -> current > 0 ? current - 1 : 0);
    }

    private void clearPending() {
        while (pending.poll() != null) {
            decrementPendingCount();
        }
        if (pending.isEmpty()) {
            pendingCount.set(0);
        }
    }

    boolean hasPending() {
        return !pending.isEmpty();
    }

    int pendingCount() {
        return pendingCount.get();
    }

    long notificationCount() {
        return notifications.get();
    }

    long drainedCount() {
        return drained.get();
    }

    long unboundCount() {
        return unbound.get();
    }

    long overflowCount() {
        return overflowed.get();
    }

    long expiredCount() {
        return expired.get();
    }

    long failureCount() {
        return failures.get();
    }

    /** Resets queue state and counters. Intended for tests only. */
    void reset() {
        drainRequest.set(null);
        pending.clear();
        pendingCount.set(0);
        notifications.set(0L);
        drained.set(0L);
        unbound.set(0L);
        overflowed.set(0L);
        expired.set(0L);
        failures.set(0L);
        closed = false;
    }
}
