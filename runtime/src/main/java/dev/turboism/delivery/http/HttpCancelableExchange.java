package dev.turboism.delivery.http;

import dev.turboism.core.runtime.work.FatalErrors;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.time.Duration;
import java.util.Objects;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Single-shot absolute-deadline and cancellation coordinator for asynchronous {@link HttpURLConnection}
 * exchanges.
 *
 * <p>Guarantees that caller cancellation or absolute-deadline expiration interrupts the worker,
 * cancels the single-shot deadline task, and tears down registered connections and streams on the
 * I/O lane without blocking the caller.</p>
 *
 * @param <T> exchange result type
 */
public final class HttpCancelableExchange<T> {

    /** Active context passed to the exchange callback for deadline checks and resource registration. */
    public interface Context {
        /**
         * Registers the opened connection so timeout or cancellation disconnects it automatically.
         *
         * @param connection opened HTTP connection
         */
        void registerConnection(HttpURLConnection connection);

        /**
         * Registers an active response stream so timeout or cancellation closes it automatically.
         *
         * @param body response input stream (nullable)
         */
        void registerBody(InputStream body);

        /**
         * Checks whether the exchange was cancelled or exceeded its absolute deadline.
         *
         * @throws IOException if the deadline has elapsed
         * @throws CancellationException if cancelled
         */
        void checkDeadline() throws IOException;

        /**
         * Returns the absolute monotonic deadline in nanoseconds.
         *
         * @return deadline in {@link System#nanoTime()} units
         */
        long deadlineNanos();

        /**
         * Returns remaining nanoseconds before the absolute deadline.
         *
         * @return remaining nanoseconds
         */
        long remainingNanos();
    }

    /**
     * Blocking HTTP exchange callback executed on the I/O lane.
     *
     * @param <T> exchange result type
     */
    @FunctionalInterface
    public interface Action<T> {
        /**
         * Performs the HTTP exchange using {@code context}.
         *
         * @param context deadline and resource registration context
         * @return parsed exchange result
         * @throws IOException if the exchange fails
         */
        T execute(Context context) throws IOException;
    }

    private final ExecutorService ioExecutor;
    private final ScheduledExecutorService deadlineTimer;
    private final long deadlineNanos;
    private final String failurePrefix;
    private final Action<T> action;

    private final Object resourceLock = new Object();
    private final ExchangeFuture<T> result = new ExchangeFuture<>(this);
    private final AtomicBoolean cancelled = new AtomicBoolean();
    private final AtomicBoolean finished = new AtomicBoolean();
    private final AtomicBoolean teardownScheduled = new AtomicBoolean();

    private volatile HttpURLConnection connection;
    private volatile InputStream body;
    private volatile Future<?> ioTask;
    private volatile ScheduledFuture<?> deadlineTask;

    private HttpCancelableExchange(
            final ExecutorService ioExecutor,
            final ScheduledExecutorService deadlineTimer,
            final Duration requestDeadline,
            final String failurePrefix,
            final Action<T> action) {
        this.ioExecutor = Objects.requireNonNull(ioExecutor, "ioExecutor");
        this.deadlineTimer = Objects.requireNonNull(deadlineTimer, "deadlineTimer");
        this.deadlineNanos = HttpDeadlines.deadlineNanos(Objects.requireNonNull(requestDeadline, "requestDeadline"));
        this.failurePrefix = Objects.requireNonNull(failurePrefix, "failurePrefix");
        this.action = Objects.requireNonNull(action, "action");
    }

    /**
     * Starts an asynchronous HTTP exchange bounded by a single-shot absolute deadline.
     *
     * @param ioExecutor I/O worker pool
     * @param deadlineTimer single-shot deadline scheduler
     * @param requestDeadline positive total request deadline
     * @param failurePrefix exception message wrapper prefix for {@link IOException}
     * @param action blocking HTTP exchange action
     * @param <T> result type
     * @return cancellable {@link CompletionStage} completing with the action result
     */
    public static <T> CompletionStage<T> start(
            final ExecutorService ioExecutor,
            final ScheduledExecutorService deadlineTimer,
            final Duration requestDeadline,
            final String failurePrefix,
            final Action<T> action) {
        return new HttpCancelableExchange<>(ioExecutor, deadlineTimer, requestDeadline, failurePrefix, action)
                .launch();
    }

    private CompletionStage<T> launch() {
        try {
            // ast-grep-ignore: no-self-rescheduling-timer (single-shot HTTP request deadline timer)
            registerDeadline(deadlineTimer.schedule(this::timeout, remainingNanos(), TimeUnit.NANOSECONDS));
            registerTask(ioExecutor.submit(this::run));
        } catch (RejectedExecutionException failure) {
            result.completeExceptionally(failure);
            finish();
        }
        return result;
    }

    private void run() {
        try {
            final T value = action.execute(new ContextImpl());
            if (!cancelled.get()) {
                result.complete(value);
            }
        } catch (IOException failure) {
            if (!cancelled.get()) {
                result.completeExceptionally(new IllegalStateException(failurePrefix, failure));
            }
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            if (!cancelled.get() && !result.isDone()) {
                result.completeExceptionally(failure);
            }
        } finally {
            finish();
        }
    }

    private void checkDeadline() throws IOException {
        if (cancelled.get()) {
            throw new CancellationException("HTTP request was cancelled");
        }
        if (remainingNanos() <= 0L) {
            throw new DeadlineExceededException();
        }
    }

    private long remainingNanos() {
        return HttpDeadlines.remainingNanos(deadlineNanos);
    }

    private void timeout() {
        if (result.isDone() || finished.get()) {
            return;
        }
        if (!cancelled.compareAndSet(false, true)) {
            return;
        }
        cancelTasks();
        result.completeExceptionally(new DeadlineExceededException());
        finish();
    }

    private void cancelFromCaller() {
        if (!cancelled.compareAndSet(false, true)) {
            return;
        }
        cancelTasks();
        finish();
    }

    private void registerConnection(final HttpURLConnection candidate) {
        Objects.requireNonNull(candidate, "connectionFactory result");
        final boolean closeImmediately;
        synchronized (resourceLock) {
            closeImmediately = cancelled.get() || finished.get();
            if (!closeImmediately) {
                connection = candidate;
            }
        }
        if (closeImmediately) {
            HttpSecurityDefaults.disconnectQuietly(candidate);
        }
    }

    private void registerBody(final InputStream candidate) {
        if (candidate == null) {
            return;
        }
        final boolean closeImmediately;
        synchronized (resourceLock) {
            closeImmediately = cancelled.get() || finished.get();
            if (!closeImmediately) {
                body = candidate;
            }
        }
        if (closeImmediately) {
            HttpSecurityDefaults.closeQuietly(candidate);
        }
    }

    private void registerTask(final Future<?> candidate) {
        final boolean cancelImmediately;
        synchronized (resourceLock) {
            cancelImmediately = cancelled.get() || finished.get();
            if (!cancelImmediately) {
                ioTask = candidate;
            }
        }
        if (cancelImmediately) {
            candidate.cancel(true);
        }
    }

    private void registerDeadline(final ScheduledFuture<?> candidate) {
        final boolean cancelImmediately;
        synchronized (resourceLock) {
            cancelImmediately = cancelled.get() || finished.get();
            if (!cancelImmediately) {
                deadlineTask = candidate;
            }
        }
        if (cancelImmediately) {
            candidate.cancel(false);
        }
    }

    private void cancelTasks() {
        final Future<?> task;
        final ScheduledFuture<?> deadline;
        synchronized (resourceLock) {
            task = ioTask;
            deadline = deadlineTask;
            ioTask = null;
            deadlineTask = null;
        }
        if (task != null) {
            task.cancel(true);
        }
        if (deadline != null) {
            deadline.cancel(false);
        }
    }

    private void closeResources() {
        final InputStream registeredBody;
        final HttpURLConnection registeredConnection;
        synchronized (resourceLock) {
            registeredBody = body;
            registeredConnection = connection;
            body = null;
            connection = null;
        }
        HttpSecurityDefaults.disconnectQuietly(registeredConnection);
        HttpSecurityDefaults.closeQuietly(registeredBody);
    }

    private void finish() {
        if (!finished.compareAndSet(false, true)) {
            return;
        }
        if (!teardownScheduled.compareAndSet(false, true)) {
            return;
        }
        ioExecutor.execute(this::teardown);
    }

    private void teardown() {
        final ScheduledFuture<?> deadline;
        synchronized (resourceLock) {
            deadline = deadlineTask;
            deadlineTask = null;
        }
        if (deadline != null) {
            deadline.cancel(false);
        }
        closeResources();
    }

    private final class ContextImpl implements Context {
        @Override
        public void registerConnection(final HttpURLConnection opened) {
            HttpCancelableExchange.this.registerConnection(opened);
        }

        @Override
        public void registerBody(final InputStream stream) {
            HttpCancelableExchange.this.registerBody(stream);
        }

        @Override
        public void checkDeadline() throws IOException {
            HttpCancelableExchange.this.checkDeadline();
        }

        @Override
        public long deadlineNanos() {
            return deadlineNanos;
        }

        @Override
        public long remainingNanos() {
            return HttpCancelableExchange.this.remainingNanos();
        }
    }

    private static final class ExchangeFuture<T> extends CompletableFuture<T> {
        private final HttpCancelableExchange<T> exchange;

        private ExchangeFuture(final HttpCancelableExchange<T> exchange) {
            this.exchange = exchange;
        }

        @Override
        public boolean cancel(final boolean mayInterruptIfRunning) {
            final boolean wasCancelled = super.cancel(mayInterruptIfRunning);
            if (wasCancelled) {
                exchange.cancelFromCaller();
            }
            return wasCancelled;
        }
    }

    /** Exception raised when an exchange exceeds its absolute monotonic deadline. */
    public static final class DeadlineExceededException extends IOException {
        private DeadlineExceededException() {
            super("HTTP request exceeded its absolute deadline");
        }
    }
}
