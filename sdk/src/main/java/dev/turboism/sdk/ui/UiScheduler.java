package dev.turboism.sdk.ui;

import dev.turboism.sdk.plugin.Registration;
import java.time.Duration;
import java.util.Objects;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

/**
 * Scheduler for UI-thread work.
 */
public interface UiScheduler {

    /**
     * Schedules {@code work} on the UI thread. Closing the returned {@link Registration}
     * cancels the pending work when it has not run yet.
     *
     * @param work the work
     * @return the run on UI thread
     */
    Registration runOnUiThread(Runnable work);

    /**
     * Schedules {@code work} on the UI thread after {@code delay}. Closing the returned
     * {@link Registration} cancels the pending work when it has not run yet.
     *
     * @param work the work
     * @param delay the delay
     * @return the run on UI thread later
     */
    Registration runOnUiThreadLater(Runnable work, Duration delay);

    /**
     * Runs {@code work} synchronously on the UI thread and returns its result, bounded by
     * {@code timeout} for the UI thread to <em>start</em> the work.
     *
     * <p>When called on the UI thread, {@code work} runs inline without re-queuing or
     * deadlocking. When called off the UI thread, if the UI thread does not start {@code work}
     * before {@code timeout} elapses or the calling thread is interrupted while queued, the
     * queued task is abandoned without executing and a {@link RuntimeException} is thrown (with
     * the calling thread's interrupt status restored on interrupt). Once {@code work} has
     * started on the UI thread, the caller waits for it to finish so partial UI mutations are
     * never orphaned.</p>
     *
     * <p>The default implementation is a best-effort fallback for third-party or test
     * implementations: it schedules {@code work} through {@link #runOnUiThread(Runnable)} and
     * blocks on latches awaiting acceptance up to {@code timeout}, cancelling the returned
     * {@link Registration} if the wait times out or is interrupted before execution begins.
     * Because this fallback blocks the calling thread until {@code work} starts, callers on the
     * UI thread will only run inline without timing out if {@link #runOnUiThread(Runnable)}
     * executes inline on the UI thread; implementations whose {@code runOnUiThread} always
     * queues asynchronously (such as {@code SwingUtilities.invokeLater}) should override this
     * method to detect the UI thread and execute {@code work} inline.</p>
     *
     * @param <T> the result type
     * @param work the UI-thread computation; must not be null
     * @param timeout how long to wait for the UI thread to start {@code work}; must be positive
     * @return the value returned by {@code work}
     * @throws NullPointerException when {@code work} or {@code timeout} is null
     * @throws IllegalArgumentException when {@code timeout} is zero or negative
     * @throws IllegalStateException when this scheduler has already been closed, the UI thread
     *     does not accept {@code work} within {@code timeout}, or the caller is interrupted
     *     while queued
     */
    default <T> T callOnUiThread(Supplier<T> work, Duration timeout) {
        Objects.requireNonNull(work, "work");
        Objects.requireNonNull(timeout, "timeout");
        if (timeout.isZero() || timeout.isNegative()) {
            throw new IllegalArgumentException("timeout must be positive");
        }
        AtomicBoolean claimed = new AtomicBoolean();
        CountDownLatch started = new CountDownLatch(1);
        CountDownLatch done = new CountDownLatch(1);
        AtomicReference<T> result = new AtomicReference<>();
        AtomicReference<RuntimeException> runtimeFailure = new AtomicReference<>();
        AtomicReference<Error> errorFailure = new AtomicReference<>();
        Registration registration = runOnUiThread(() -> {
            if (!claimed.compareAndSet(false, true)) {
                done.countDown();
                return;
            }
            started.countDown();
            try {
                result.set(work.get());
            } catch (RuntimeException failure) {
                runtimeFailure.set(failure);
            } catch (Error failure) {
                errorFailure.set(failure);
                throw failure;
            } finally {
                done.countDown();
            }
        });
        boolean interrupted = false;
        try {
            if (!started.await(timeout.toNanos(), TimeUnit.NANOSECONDS)) {
                if (claimed.compareAndSet(false, true)) {
                    registration.close();
                    throw new IllegalStateException("UI work was not accepted within " + timeout.toMillis() + "ms");
                }
            }
        } catch (InterruptedException interruptedWait) {
            if (claimed.compareAndSet(false, true)) {
                registration.close();
                Thread.currentThread().interrupt();
                throw new IllegalStateException("UI work was interrupted while queued", interruptedWait);
            }
            interrupted = true;
        }
        while (true) {
            try {
                done.await();
                break;
            } catch (InterruptedException interruptedWait) {
                interrupted = true;
            }
        }
        if (interrupted) {
            Thread.currentThread().interrupt();
        }
        Error error = errorFailure.get();
        if (error != null) {
            throw error;
        }
        RuntimeException failure = runtimeFailure.get();
        if (failure != null) {
            throw failure;
        }
        return result.get();
    }

    /**
     * Runs idempotent UI cleanup on the UI thread and waits for it, bounded by {@code timeout}.
     *
     * <p>Intended for {@code disable()}, {@code shutdown()} and scope closers that must release
     * windows and other UI resources before the plugin is unloaded. The call stays usable after
     * the plugin generation has been fenced for unload, and it never deadlocks: on the UI thread
     * the cleanup runs inline.</p>
     *
     * <p>{@code timeout} bounds how long the UI thread may take to <em>start</em> the cleanup.
     * When it does not start in time, or the calling thread is interrupted while waiting, the
     * caller stops waiting and gets {@code false}; the cleanup stays queued and still runs
     * exactly once when the UI thread drains, so it must be safe to run late. An interrupt is
     * never swallowed: the thread's interrupt status is restored. A failure thrown by
     * {@code cleanup} while the caller is still waiting propagates unchanged.</p>
     *
     * <p>The default implementation only schedules {@code cleanup} through
     * {@link #runOnUiThread(Runnable)} and reports {@code false}.</p>
     *
     * @param cleanup idempotent UI cleanup; must not be null
     * @param timeout how long to wait for the UI thread to start the cleanup; must be positive
     * @return {@code true} when the cleanup finished before this method returned, {@code false}
     *     when it was deferred
     * @throws IllegalStateException when this scheduler has already been closed
     */
    default boolean runUiTeardown(Runnable cleanup, Duration timeout) {
        runOnUiThread(cleanup);
        return false;
    }
}
