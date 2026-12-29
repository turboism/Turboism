package dev.turboism.plugin.mcp.transport;

/**
 * Fixed-window per-minute rate limiter used by {@link McpHttpServer}.
 */
final class McpWindowRateLimiter {
    private static final long RATE_LIMIT_WINDOW_NANOS = 60_000_000_000L;
    private static final long RATE_LIMIT_WINDOW_SECONDS = RATE_LIMIT_WINDOW_NANOS / 1_000_000_000L;
    private static final long MINIMUM_RETRY_AFTER_SECONDS = 1L;

    private int limit;
    private long windowStart = System.nanoTime();
    private int count;

    McpWindowRateLimiter(final int limit) {
        this.limit = limit;
    }

    synchronized void setLimit(final int limit) {
        this.limit = limit;
    }

    synchronized int limit() {
        return limit;
    }

    /**
     * Reports whether this request may proceed. {@code exempt} requests always proceed and stay
     * outside the count, so cancellation and session close keep working after the budget empties.
     */
    synchronized boolean acquire(final boolean exempt) {
        final long now = System.nanoTime();
        if (now - windowStart >= RATE_LIMIT_WINDOW_NANOS) {
            windowStart = now;
            count = 0;
        }
        if (exempt) return true;
        if (count >= limit) return false;
        count++;
        return true;
    }

    /** @return whole seconds until the current window resets, never below one second */
    synchronized long retryAfterSeconds() {
        final long remaining = RATE_LIMIT_WINDOW_NANOS - (System.nanoTime() - windowStart);
        final long seconds = (remaining + 1_000_000_000L - 1L) / 1_000_000_000L;
        return Math.max(MINIMUM_RETRY_AFTER_SECONDS, Math.min(seconds, RATE_LIMIT_WINDOW_SECONDS));
    }
}
