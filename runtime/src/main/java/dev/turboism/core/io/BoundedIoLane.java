package dev.turboism.core.io;

import dev.turboism.core.runtime.work.FatalErrors;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * One bounded, cancellable lane for plugin-facing blocking I/O.
 *
 * <p>Every plugin I/O service needs the same protocol: an active-operation set that settles what never
 * started when the owning scope closes, a first-wins settlement per operation, an interrupt test that
 * decides between the work and the cancelled value, refusal instead of blocking when the lane is
 * saturated, and a close that waits for quiescence. This class owns exactly that protocol, so a service
 * keeps only its domain vocabulary and the worker thread it wants named.</p>
 *
 * <p>The lane never names the completion type of its owner. The caller passes the two publishers that
 * settle one operation — {@code valuePublisher} and {@code failurePublisher} — and the lane runs them on
 * the caller's continuation instead of the worker thread, so a plugin never observes a completion from a
 * lane thread. The caller also passes the value an interrupted or cancelled operation reports and the
 * value a refused submission reports, because those are domain answers rather than lane policy.</p>
 *
 * <p>Close is idempotent: the first call stops admission, settles every operation that has not started,
 * interrupts the worker and waits for quiescence; every later call returns immediately. A lane that
 * cannot quiesce, or a close that is interrupted, reports through the two factories the owner passed, so
 * each service keeps its own exception type and message.</p>
 */
public final class BoundedIoLane implements AutoCloseable {

    /** Queued operations one plugin I/O lane admits before it refuses work. */
    public static final int QUEUED_OPERATION_BOUND = 64;

    private final ThreadPoolExecutor executor;
    private final Consumer<Runnable> continuation;
    private final Supplier<RuntimeException> quiescenceFailure;
    private final Function<InterruptedException, RuntimeException> interruptionFailure;
    private final long closeTimeoutSeconds;
    private final Object lifecycleLock = new Object();
    private final Set<Operation<?>> operations = new HashSet<>();
    private boolean accepting = true;

    /**
     * @param executor the single-worker pool this lane runs on and shuts down; its name stays the
     *     owner's decision
     * @param continuation runs one completion continuation on the owner's dispatcher
     * @param quiescenceFailure creates the failure a close that cannot reach quiescence reports
     * @param interruptionFailure creates the failure an interrupted close reports, from the interrupt
     * @param closeTimeoutSeconds how long {@link #close()} waits for the worker to finish
     */
    public BoundedIoLane(
            final ThreadPoolExecutor executor,
            final Consumer<Runnable> continuation,
            final Supplier<RuntimeException> quiescenceFailure,
            final Function<InterruptedException, RuntimeException> interruptionFailure,
            final long closeTimeoutSeconds) {
        this.executor = Objects.requireNonNull(executor, "executor");
        this.continuation = Objects.requireNonNull(continuation, "continuation");
        this.quiescenceFailure = Objects.requireNonNull(quiescenceFailure, "quiescenceFailure");
        this.interruptionFailure = Objects.requireNonNull(interruptionFailure, "interruptionFailure");
        if (closeTimeoutSeconds <= 0) {
            throw new IllegalArgumentException("closeTimeoutSeconds must be positive");
        }
        this.closeTimeoutSeconds = closeTimeoutSeconds;
    }

    /**
     * Admits one operation, or settles it with {@code refused} when the lane no longer accepts work.
     *
     * @param action the blocking work; it runs on the lane worker
     * @param cancelled the value an interrupted operation and a close-cancelled operation report
     * @param refused the value a submission the lane refuses reports
     * @param valuePublisher settles one value through the owner's completion
     * @param failurePublisher settles one failure through the owner's completion
     * @param <T> the operation's result type
     */
    public <T> void submit(
            final Supplier<T> action,
            final Supplier<T> cancelled,
            final Supplier<T> refused,
            final Consumer<T> valuePublisher,
            final Consumer<Throwable> failurePublisher) {
        final Operation<T> operation = new Operation<>(action, cancelled, valuePublisher, failurePublisher);
        synchronized (lifecycleLock) {
            if (!accepting) {
                operation.refuse(refused);
                return;
            }
            operations.add(operation);
            try {
                executor.execute(operation);
            } catch (final RejectedExecutionException rejection) {
                operations.remove(operation);
                operation.refuse(refused);
            }
        }
    }

    /**
     * Stops admission, settles every operation that has not started, interrupts the worker and waits
     * for quiescence.
     *
     * @throws RuntimeException from the owner's quiescence or interruption factory when the worker does
     *     not finish inside the close timeout, or when this close is interrupted
     */
    @Override
    public void close() {
        final ArrayList<Operation<?>> toCancel;
        synchronized (lifecycleLock) {
            if (!accepting) {
                return;
            }
            accepting = false;
            toCancel = new ArrayList<>(operations);
        }
        toCancel.forEach(Operation::cancelBeforeStart);
        executor.shutdownNow();
        try {
            if (!executor.awaitTermination(closeTimeoutSeconds, TimeUnit.SECONDS)) {
                throw quiescenceFailure.get();
            }
        } catch (final InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw interruptionFailure.apply(interrupted);
        }
    }

    private void dispatch(final Runnable continuationToRun) {
        continuation.accept(continuationToRun);
    }

    private void detach(final Operation<?> operation) {
        synchronized (lifecycleLock) {
            operations.remove(operation);
        }
    }

    /**
     * One admitted unit of work. The lane owns the start and settlement verdicts, the active-set
     * bookkeeping and the interrupt test, so the owner states only the two settlement publishers.
     */
    private final class Operation<T> implements Runnable {

        private final Supplier<T> action;
        private final Supplier<T> cancelled;
        private final Consumer<T> valuePublisher;
        private final Consumer<Throwable> failurePublisher;
        private final AtomicBoolean started = new AtomicBoolean(false);
        private final AtomicBoolean settled = new AtomicBoolean(false);

        private Operation(
                final Supplier<T> action,
                final Supplier<T> cancelled,
                final Consumer<T> valuePublisher,
                final Consumer<Throwable> failurePublisher) {
            this.action = Objects.requireNonNull(action, "action");
            this.cancelled = Objects.requireNonNull(cancelled, "cancelled");
            this.valuePublisher = Objects.requireNonNull(valuePublisher, "valuePublisher");
            this.failurePublisher = Objects.requireNonNull(failurePublisher, "failurePublisher");
        }

        @Override
        public void run() {
            if (!started.compareAndSet(false, true) || settled.get()) {
                detach(this);
                return;
            }
            try {
                settleValue(Thread.currentThread().isInterrupted() ? cancelled.get() : action.get());
            } catch (final Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                settleFailure(failure);
            } finally {
                detach(this);
            }
        }

        private void cancelBeforeStart() {
            if (!started.get()) {
                settleValue(cancelled.get());
                detach(this);
            }
        }

        private void refuse(final Supplier<T> refused) {
            if (settled.compareAndSet(false, true)) {
                dispatch(() -> valuePublisher.accept(refused.get()));
            }
        }

        private void settleValue(final T value) {
            if (settled.compareAndSet(false, true)) {
                dispatch(() -> valuePublisher.accept(value));
            }
        }

        private void settleFailure(final Throwable failure) {
            if (settled.compareAndSet(false, true)) {
                dispatch(() -> failurePublisher.accept(failure));
            }
        }
    }
}
