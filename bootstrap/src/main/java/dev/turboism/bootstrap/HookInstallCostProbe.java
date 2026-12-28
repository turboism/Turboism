package dev.turboism.bootstrap;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/**
 * Per-thread cost counters for one hook installation.
 *
 * <p>An exact hook binds a contract, prepares its targets, weaves and verifies. Each step is timed
 * separately because one opaque millisecond total per hook cannot say which step a launch pays
 * for.</p>
 */
final class HookInstallCostProbe {

    private static final ThreadLocal<long[]> COST =
            ThreadLocal.withInitial(() -> new long[HookInstallCostProbe.FIELD_COUNT]);

    private static final ThreadLocal<Map<String, Long>> STEPS = ThreadLocal.withInitial(LinkedHashMap::new);

    /** Number of accumulator slots: reference-read count and time, then capture count and time. */
    private static final int FIELD_COUNT = 4;

    private HookInstallCostProbe() {}

    /** Starts a fresh measurement for the current hook on the calling thread. */
    static void begin() {
        final long[] cost = COST.get();
        for (int index = 0; index < FIELD_COUNT; index++) {
            cost[index] = 0L;
        }
        STEPS.get().clear();
    }

    static void recordReferenceRead(final long nanos) {
        final long[] cost = COST.get();
        cost[0]++;
        cost[1] += nanos;
    }

    static void recordLoadedCapture(final long nanos) {
        final long[] cost = COST.get();
        cost[2]++;
        cost[3] += nanos;
    }

    /** @return the number of reference-byte reads recorded since {@link #begin()} on this thread */
    static long referenceReads() {
        return COST.get()[0];
    }

    /** @return total nanoseconds spent in reference-byte reads since {@link #begin()} on this thread */
    static long referenceReadNanos() {
        return COST.get()[1];
    }

    /** @return the number of uncached loaded-byte captures recorded since {@link #begin()} on this thread */
    static long loadedCaptures() {
        return COST.get()[2];
    }

    /** @return total nanoseconds spent in uncached loaded-byte captures since {@link #begin()} on this thread */
    static long loadedCaptureNanos() {
        return COST.get()[3];
    }

    /** Adds {@code nanos} to the named step of the hook that {@link #begin()} last started. */
    static void recordStep(final String step, final long nanos) {
        STEPS.get().merge(step, nanos, Long::sum);
    }

    /** @return total nanoseconds recorded for {@code step} since {@link #begin()} on this thread */
    static long stepNanos(final String step) {
        return STEPS.get().getOrDefault(step, 0L);
    }

    /** @return the reading for the hook that {@link #begin()} last started on this thread */
    static String report() {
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
}
