package dev.turboism.delivery.http;

import java.io.IOException;
import java.time.Duration;
import java.util.Objects;
import java.util.concurrent.TimeUnit;

/** Monotonic absolute-deadline arithmetic and bounded timeout conversion for HTTP delivery requests. */
public final class HttpDeadlines {

    private HttpDeadlines() {}

    /**
     * Computes an overflow-safe monotonic {@link System#nanoTime()} deadline for {@code duration}.
     *
     * @param duration positive request duration
     * @return absolute monotonic deadline in nanoseconds
     */
    public static long deadlineNanos(final Duration duration) {
        Objects.requireNonNull(duration, "duration");
        final long durationNanos;
        try {
            durationNanos = duration.toNanos();
        } catch (ArithmeticException tooLarge) {
            return Long.MAX_VALUE;
        }
        final long now = System.nanoTime();
        if (durationNanos >= 0L && now > Long.MAX_VALUE - durationNanos) {
            return Long.MAX_VALUE;
        }
        return now + durationNanos;
    }

    /**
     * Returns nanoseconds remaining until {@code deadlineNanos} (may be zero or negative once expired).
     *
     * @param deadlineNanos absolute monotonic deadline in nanoseconds
     * @return remaining nanoseconds
     */
    public static long remainingNanos(final long deadlineNanos) {
        return deadlineNanos - System.nanoTime();
    }

    /**
     * Converts a nanosecond timeout into a positive {@link java.net.HttpURLConnection}-compatible millisecond value.
     *
     * @param nanos timeout in nanoseconds
     * @return millisecond timeout clamped to {@code [1, Integer.MAX_VALUE]}
     */
    public static int timeoutMillis(final long nanos) {
        final long millis = TimeUnit.NANOSECONDS.toMillis(Math.max(1L, nanos));
        return (int) Math.min(Integer.MAX_VALUE, Math.max(1L, millis));
    }

    /**
     * Computes a millisecond timeout bounded by both {@code cap} and {@code remainingNanos}.
     *
     * @param cap maximum timeout duration
     * @param remainingNanos remaining request budget in nanoseconds
     * @return bounded millisecond timeout clamped to {@code [1, Integer.MAX_VALUE]}
     */
    public static int boundedTimeoutMillis(final Duration cap, final long remainingNanos) {
        Objects.requireNonNull(cap, "cap");
        return timeoutMillis(Math.min(cap.toNanos(), remainingNanos));
    }

    /**
     * Fails fast if the current thread was interrupted or {@code deadlineNanos} has elapsed.
     *
     * @param deadlineNanos absolute monotonic deadline in nanoseconds
     * @param interruptedMessage error message when interrupted
     * @param exceededMessage error message when the deadline has elapsed
     * @throws IOException if interrupted or past deadline
     */
    public static void checkDeadline(
            final long deadlineNanos, final String interruptedMessage, final String exceededMessage)
            throws IOException {
        if (Thread.currentThread().isInterrupted()) {
            throw new IOException(interruptedMessage);
        }
        if (remainingNanos(deadlineNanos) <= 0L) {
            throw new IOException(exceededMessage);
        }
    }
}
