package dev.turboism.adapter.cubism.performance;

import java.util.LinkedHashMap;
import java.util.Map;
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
    private final Map<String, HookPhaseMetrics> hookPhases = new LinkedHashMap<>();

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
     * Records phase-level hook installation metrics for one bootstrap phase (first-write wins per
     * phase name).
     *
     * @param phase             phase name (e.g. {@code HOST_RESOLVED}, {@code RUNTIME_STARTED})
     * @param elapsedMs         total elapsed milliseconds for the phase
     * @param loadedCaptures    number of uncached loaded-byte capture safepoints in the phase
     * @param loadedCaptureMs   cumulative milliseconds spent in uncached loaded-byte captures
     * @param batchRetransforms number of phase-level batched retransform safepoints executed
     */
    public void recordHookPhase(
            final String phase,
            final long elapsedMs,
            final long loadedCaptures,
            final long loadedCaptureMs,
            final long batchRetransforms) {
        if (phase == null || phase.isBlank()) {
            throw new IllegalArgumentException("phase must not be blank");
        }
        final HookPhaseMetrics metrics = new HookPhaseMetrics(
                Math.max(0L, elapsedMs),
                Math.max(0L, loadedCaptures),
                Math.max(0L, loadedCaptureMs),
                Math.max(0L, batchRetransforms));
        synchronized (hookPhases) {
            hookPhases.putIfAbsent(phase, metrics);
        }
    }

    /**
     * Captures an immutable snapshot of all startup milestones recorded so far.
     *
     * @return immutable {@link Snapshot}
     */
    public Snapshot snapshot() {
        final Map<String, HookPhaseMetrics> phasesCopy;
        synchronized (hookPhases) {
            phasesCopy = hookPhases.isEmpty()
                    ? Map.of()
                    : java.util.Collections.unmodifiableMap(new LinkedHashMap<>(hookPhases));
        }
        return new Snapshot(
                toNullable(preRuntimeMs), toNullable(hostObservedMs), toNullable(loadingWindowClosedMs), phasesCopy);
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
     * Per-phase hook installation telemetry captured by {@code HookInstallPipeline}.
     *
     * @param elapsedMs         total phase duration in milliseconds
     * @param loadedCaptures    number of uncached loaded-byte capture safepoints
     * @param loadedCaptureMs   cumulative milliseconds spent in uncached loaded-byte captures
     * @param batchRetransforms number of batched retransform safepoints executed in the phase
     */
    public record HookPhaseMetrics(long elapsedMs, long loadedCaptures, long loadedCaptureMs, long batchRetransforms) {

        /**
         * Validates that all phase metrics are non-negative.
         *
         * @param elapsedMs         total phase duration in milliseconds
         * @param loadedCaptures    number of uncached loaded-byte capture safepoints
         * @param loadedCaptureMs   cumulative milliseconds spent in uncached loaded-byte captures
         * @param batchRetransforms number of batched retransform safepoints executed in the phase
         */
        public HookPhaseMetrics {
            if (elapsedMs < 0L) {
                throw new IllegalArgumentException("elapsedMs must be non-negative");
            }
            if (loadedCaptures < 0L) {
                throw new IllegalArgumentException("loadedCaptures must be non-negative");
            }
            if (loadedCaptureMs < 0L) {
                throw new IllegalArgumentException("loadedCaptureMs must be non-negative");
            }
            if (batchRetransforms < 0L) {
                throw new IllegalArgumentException("batchRetransforms must be non-negative");
            }
        }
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
     * @param hookPhases            per-phase hook installation metrics keyed by phase name
     */
    public record Snapshot(
            Long preRuntimeMs,
            Long hostObservedMs,
            Long loadingWindowClosedMs,
            Map<String, HookPhaseMetrics> hookPhases) {

        /**
         * Creates a snapshot without per-phase hook metrics.
         *
         * @param preRuntimeMs          elapsed milliseconds before runtime bootstrap begins, or
         *                              {@code null}
         * @param hostObservedMs        elapsed milliseconds until host observation, or {@code null}
         * @param loadingWindowClosedMs elapsed milliseconds until loading window closes, or
         *                              {@code null}
         */
        public Snapshot(final Long preRuntimeMs, final Long hostObservedMs, final Long loadingWindowClosedMs) {
            this(preRuntimeMs, hostObservedMs, loadingWindowClosedMs, Map.of());
        }

        /**
         * Validates non-negative milestone values when present.
         *
         * @param preRuntimeMs          elapsed milliseconds before runtime bootstrap begins, or
         *                              {@code null}
         * @param hostObservedMs        elapsed milliseconds until host observation, or {@code null}
         * @param loadingWindowClosedMs elapsed milliseconds until loading window closes, or
         *                              {@code null}
         * @param hookPhases            per-phase hook installation metrics keyed by phase name
         */
        public Snapshot {
            validateNonNegative(preRuntimeMs, "preRuntimeMs");
            validateNonNegative(hostObservedMs, "hostObservedMs");
            validateNonNegative(loadingWindowClosedMs, "loadingWindowClosedMs");
            hookPhases = hookPhases == null || hookPhases.isEmpty()
                    ? Map.of()
                    : java.util.Collections.unmodifiableMap(new LinkedHashMap<>(hookPhases));
        }

        /**
         * @return {@code true} when all three startup milestones have been recorded
         */
        public boolean isComplete() {
            return preRuntimeMs != null && hostObservedMs != null && loadingWindowClosedMs != null;
        }

        /**
         * @return {@code true} when at least one startup milestone or hook phase has been recorded
         */
        public boolean hasAnyPhase() {
            return preRuntimeMs != null
                    || hostObservedMs != null
                    || loadingWindowClosedMs != null
                    || !hookPhases.isEmpty();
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
