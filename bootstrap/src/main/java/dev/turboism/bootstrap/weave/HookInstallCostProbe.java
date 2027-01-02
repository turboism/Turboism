package dev.turboism.bootstrap.weave;

import dev.turboism.adapter.cubism.performance.PerformanceProbeStartupTimeline;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Per-thread cost counters for one hook installation.
 *
 * <p>An exact hook binds a contract, prepares its targets, weaves and verifies. Each step is timed
 * separately because one opaque millisecond total per hook cannot say which step a launch pays
 * for.</p>
 */
public final class HookInstallCostProbe {

    private static final ThreadLocal<long[]> COST =
            ThreadLocal.withInitial(() -> new long[HookInstallCostProbe.FIELD_COUNT]);

    private static final ThreadLocal<Map<String, Long>> STEPS = ThreadLocal.withInitial(LinkedHashMap::new);

    /** Number of accumulator slots: reference-read count and time, then capture count and time. */
    private static final int FIELD_COUNT = 4;

    private HookInstallCostProbe() {}

    /** Starts a fresh measurement for the current hook on the calling thread. */
    public static void begin() {
        final long[] cost = COST.get();
        for (int index = 0; index < FIELD_COUNT; index++) {
            cost[index] = 0L;
        }
        STEPS.get().clear();
    }

    public static void recordReferenceRead(final long nanos) {
        final long[] cost = COST.get();
        cost[0]++;
        cost[1] += nanos;
    }

    public static void recordLoadedCapture(final long nanos) {
        final long[] cost = COST.get();
        cost[2]++;
        cost[3] += nanos;
    }

    /** @return the number of reference-byte reads recorded since {@link #begin()} on this thread */
    public static long referenceReads() {
        return COST.get()[0];
    }

    /** @return total nanoseconds spent in reference-byte reads since {@link #begin()} on this thread */
    public static long referenceReadNanos() {
        return COST.get()[1];
    }

    /** @return the number of uncached loaded-byte captures recorded since {@link #begin()} on this thread */
    public static long loadedCaptures() {
        return COST.get()[2];
    }

    /** @return total nanoseconds spent in uncached loaded-byte captures since {@link #begin()} on this thread */
    public static long loadedCaptureNanos() {
        return COST.get()[3];
    }

    /** Adds {@code nanos} to the named step of the hook that {@link #begin()} last started. */
    public static void recordStep(final String step, final long nanos) {
        STEPS.get().merge(step, nanos, Long::sum);
    }

    /** @return total nanoseconds recorded for {@code step} since {@link #begin()} on this thread */
    public static long stepNanos(final String step) {
        return STEPS.get().getOrDefault(step, 0L);
    }

    /** @return the reading for the hook that {@link #begin()} last started on this thread */
    public static String report() {
        final long[] cost = COST.get();
        final StringBuilder steps = new StringBuilder();
        STEPS.get()
                .forEach((step, nanos) ->
                        steps.append(' ').append(step).append('=').append(TimeUnit.NANOSECONDS.toMillis(nanos)));
        return "referenceReads=" + cost[0]
                + " referenceReadMs=" + TimeUnit.NANOSECONDS.toMillis(cost[1])
                + " loadedCaptures=" + cost[2]
                + " loadedCaptureMs=" + TimeUnit.NANOSECONDS.toMillis(cost[3])
                + steps;
    }

    /** Thread-safe per-phase telemetry accumulated across pre-capture, bind workers, and weave. */
    public static final class PhaseTotals {
        public final AtomicLong loadedCaptures = new AtomicLong();
        public final AtomicLong loadedCaptureNanos = new AtomicLong();
        public final AtomicLong referenceReads = new AtomicLong();
        public final AtomicLong referenceReadNanos = new AtomicLong();
        public final AtomicLong prepareNanos = new AtomicLong();
        public final AtomicLong precaptureNanos = new AtomicLong();
        public final AtomicLong bindNanos = new AtomicLong();
        public final AtomicLong prepareWallNanos = new AtomicLong();
        public final AtomicLong retransformNanos = new AtomicLong();
        public final AtomicLong batchRetransforms = new AtomicLong();

        public void recordProbeTotals() {
            final long captures = loadedCaptures();
            final long captureNanos = loadedCaptureNanos();
            if (captures > 0L) {
                loadedCaptures.addAndGet(captures);
                loadedCaptureNanos.addAndGet(captureNanos);
            }
            final long refs = referenceReads();
            final long refNanos = referenceReadNanos();
            if (refs > 0L) {
                referenceReads.addAndGet(refs);
                referenceReadNanos.addAndGet(refNanos);
            }
            final long prepNanos = stepNanos("prepareMs");
            if (prepNanos > 0L) {
                prepareNanos.addAndGet(prepNanos);
            }
        }

        public String recordAndFormatCompletion(
                final String phaseName,
                final Optional<PerformanceProbeStartupTimeline> startupTimeline,
                final int installedCount,
                final int totalCount,
                final long elapsedMs) {
            final long captures = loadedCaptures.get();
            final long captureMs = TimeUnit.NANOSECONDS.toMillis(loadedCaptureNanos.get());
            final long refs = referenceReads.get();
            final long refMs = TimeUnit.NANOSECONDS.toMillis(referenceReadNanos.get());
            final long prepMs = TimeUnit.NANOSECONDS.toMillis(prepareNanos.get());
            final long precapMs = TimeUnit.NANOSECONDS.toMillis(precaptureNanos.get());
            final long bindMillis = TimeUnit.NANOSECONDS.toMillis(bindNanos.get());
            final long prepWallMs = TimeUnit.NANOSECONDS.toMillis(prepareWallNanos.get());
            final long retransMs = TimeUnit.NANOSECONDS.toMillis(retransformNanos.get());
            final long batchCount = batchRetransforms.get();
            startupTimeline.ifPresent(timeline -> timeline.recordHookPhase(
                    phaseName,
                    elapsedMs,
                    captures,
                    captureMs,
                    batchCount,
                    precapMs,
                    bindMillis,
                    prepWallMs,
                    retransMs,
                    refs,
                    refMs));
            return "Turboism hook phase " + phaseName + " completed: installed=" + installedCount + " of " + totalCount
                    + " elapsedMs=" + elapsedMs
                    + " precaptureMs=" + precapMs
                    + " bindMs=" + bindMillis
                    + " prepareWallMs=" + prepWallMs
                    + " retransformMs=" + retransMs
                    + " loadedCaptures=" + captures
                    + " loadedCaptureMs=" + captureMs
                    + " referenceReads=" + refs
                    + " referenceReadMs=" + refMs
                    + " prepareMs=" + prepMs
                    + " batchRetransforms=" + batchCount;
        }
    }
}
