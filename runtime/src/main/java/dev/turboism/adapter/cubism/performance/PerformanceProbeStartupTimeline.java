package dev.turboism.adapter.cubism.performance;

import java.util.Objects;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.LongSupplier;

/**
 * Thread-safe recorder for host startup timeline milestones measured from
 * {@code timelineStartNanos} in {@code TurboismAgent}.
 *
 * <p>Only instantiated when the performance probe is explicitly enabled, so normal launches incur
 * zero allocation or timing overhead. Each milestone is recorded at most once (first-write wins)
 * and clamped to non-negative milliseconds.</p>
 */
public final class PerformanceProbeStartupTimeline {

    private static final long UNSET = -1L;

    private final long timelineStartNanos;
    private final LongSupplier nanoTimeSupplier;
    private final AtomicLong preRuntimeMs = new AtomicLong(UNSET);
    private final AtomicLong hostObservedMs = new AtomicLong(UNSET);
    private final AtomicLong loadingWindowClosedMs = new AtomicLong(UNSET);

    /**
     * Creates a startup timeline anchored at {@code timelineStartNanos} using
     * {@link System#nanoTime()}.
     *
     * @param timelineStartNanos monotonic start timestamp captured at agent entry
     */
    public PerformanceProbeStartupTimeline(final long timelineStartNanos) {
        this(timelineStartNanos, System::nanoTime);
    }

    /**
     * Creates a startup timeline anchored at {@code timelineStartNanos} with a custom clock source,
     * primarily for deterministic unit tests.
     *
     * @param timelineStartNanos monotonic start timestamp captured at agent entry
     * @param nanoTimeSupplier   monotonic nanosecond clock source
     */
    public PerformanceProbeStartupTimeline(final long timelineStartNanos, final LongSupplier nanoTimeSupplier) {
        this.timelineStartNanos = timelineStartNanos;
        this.nanoTimeSupplier = Objects.requireNonNull(nanoTimeSupplier, "nanoTimeSupplier");
    }

    /**
     * Records the elapsed milliseconds from {@code timelineStartNanos} until the bootstrap thread
     * begins waiting for the Cubism host (after premain hook installation).
     *
     * @return recorded {@code preRuntimeMs} value
     */
    public long recordPreRuntime() {
        return recordOnce(preRuntimeMs);
    }

    /**
     * Records the elapsed milliseconds from {@code timelineStartNanos} until the Cubism host class
     * is observed by the bootstrap thread.
     *
     * @return recorded {@code hostObservedMs} value
     */
    public long recordHostObserved() {
        return recordOnce(hostObservedMs);
    }

    /**
     * Records the elapsed milliseconds from {@code timelineStartNanos} until the runtime is
     * published and the startup loading window closes.
     *
     * @return recorded {@code loadingWindowClosedMs} value
     */
    public long recordLoadingWindowClosed() {
        return recordOnce(loadingWindowClosedMs);
    }

    /**
     * Captures an immutable snapshot of all startup milestones recorded so far.
     *
     * @return immutable {@link Snapshot}
     */
    public Snapshot snapshot() {
        return new Snapshot(toNullable(preRuntimeMs), toNullable(hostObservedMs), toNullable(loadingWindowClosedMs));
    }

    private long recordOnce(final AtomicLong slot) {
        final long elapsedMs = elapsedMillis(nanoTimeSupplier.getAsLong());
        if (slot.compareAndSet(UNSET, elapsedMs)) {
            return elapsedMs;
        }
        return slot.get();
    }

    private long elapsedMillis(final long nowNanos) {
        final long elapsedNanos = Math.max(0L, nowNanos - timelineStartNanos);
        return TimeUnit.NANOSECONDS.toMillis(elapsedNanos);
    }

    private static Long toNullable(final AtomicLong slot) {
        final long value = slot.get();
        return value == UNSET ? null : value;
    }

    /**
     * Immutable snapshot of the {@code host-startup-time} milestones measured from
     * {@code timelineStartNanos}.
     *
     * @param preRuntimeMs          elapsed milliseconds before runtime bootstrap begins, or
     *                              {@code null} if not yet recorded
     * @param hostObservedMs        elapsed milliseconds until the Cubism host is observed, or
     *                              {@code null} if not yet recorded
     * @param loadingWindowClosedMs elapsed milliseconds until the startup loading window closes, or
     *                              {@code null} if not yet recorded
     */
    public record Snapshot(Long preRuntimeMs, Long hostObservedMs, Long loadingWindowClosedMs) {

        /**
         * Validates non-negative milestone values when present.
         *
         * @param preRuntimeMs          elapsed milliseconds before runtime bootstrap begins, or
         *                              {@code null}
         * @param hostObservedMs        elapsed milliseconds until host observation, or {@code null}
         * @param loadingWindowClosedMs elapsed milliseconds until loading window closes, or
         *                              {@code null}
         */
        public Snapshot {
            validateNonNegative(preRuntimeMs, "preRuntimeMs");
            validateNonNegative(hostObservedMs, "hostObservedMs");
            validateNonNegative(loadingWindowClosedMs, "loadingWindowClosedMs");
        }

        /**
         * @return {@code true} when all three startup milestones have been recorded
         */
        public boolean isComplete() {
            return preRuntimeMs != null && hostObservedMs != null && loadingWindowClosedMs != null;
        }

        /**
         * @return {@code true} when at least one startup milestone has been recorded
         */
        public boolean hasAnyPhase() {
            return preRuntimeMs != null || hostObservedMs != null || loadingWindowClosedMs != null;
        }

        /**
         * @return elapsed milliseconds between {@code preRuntimeMs} and {@code hostObservedMs},
         *     clamped to {@code 0}, or {@code null} when either milestone is absent
         */
        public Long hostObservationDurationMs() {
            if (preRuntimeMs == null || hostObservedMs == null) {
                return null;
            }
            return Math.max(0L, hostObservedMs - preRuntimeMs);
        }

        /**
         * @return elapsed milliseconds between {@code hostObservedMs} and
         *     {@code loadingWindowClosedMs}, clamped to {@code 0}, or {@code null} when either
         *     milestone is absent
         */
        public Long runtimeInitDurationMs() {
            if (hostObservedMs == null || loadingWindowClosedMs == null) {
                return null;
            }
            return Math.max(0L, loadingWindowClosedMs - hostObservedMs);
        }

        private static void validateNonNegative(final Long value, final String name) {
            if (value != null && value < 0L) {
                throw new IllegalArgumentException(name + " must be non-negative");
            }
        }
    }
}
