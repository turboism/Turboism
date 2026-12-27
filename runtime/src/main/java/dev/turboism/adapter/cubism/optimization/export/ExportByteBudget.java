package dev.turboism.adapter.cubism.optimization.export;

import java.util.concurrent.locks.Condition;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Event-driven byte-budget admission controller for concurrent atlas page rendering and encoding.
 *
 * <p>Uses a fair {@link ReentrantLock} and {@link Condition} without timers or polling loops.
 * Supports a tighter speculative budget during {@link FastPngExporter#prestartFromSourceModel} that
 * is atomically promoted to the full export budget once {@link FastPngExporter#enterAndPrepare}
 * begins, and guarantees exclusive admission for any single page whose estimated working set
 * exceeds the active budget limit.</p>
 */
final class ExportByteBudget {

    static final long MIN_FULL_BUDGET_BYTES = 32L * 1024L * 1024L;
    static final long MAX_FULL_BUDGET_BYTES = 192L * 1024L * 1024L;
    static final long MIN_SPECULATIVE_BUDGET_BYTES = 16L * 1024L * 1024L;
    static final long MAX_SPECULATIVE_BUDGET_BYTES = 64L * 1024L * 1024L;

    private static final long FALLBACK_MAX_HEAP_BYTES = 2L * 1024L * 1024L * 1024L;
    private static final int FULL_BUDGET_HEAP_DIVISOR = 16;
    private static final int SPECULATIVE_BUDGET_DIVISOR = 3;
    private static final int SCALE_ONE = 1;
    private static final int MIN_EDGE_EXTEND_DIMENSION = 2;
    private static final long EDGE_EXTEND_BYTES_PER_PIXEL = 7L;
    private static final long FULL_FRAME_ARGB_BYTES_PER_PIXEL = 4L;
    private static final long BAND_SCRATCH_MAX_ROWS = 66L;
    private static final long BAND_SCRATCH_BYTES_PER_PIXEL = 5L;
    private static final long BAND_OUTPUT_BYTES_PER_PIXEL = 4L;
    private static final long BAND_WORKING_SET_BYTES_PER_PIXEL =
            BAND_SCRATCH_BYTES_PER_PIXEL + BAND_OUTPUT_BYTES_PER_PIXEL;
    private static final long ENCODER_STRIP_SCRATCH_BYTES = 64L * 1024L;
    private static final long EXCLUSIVE_BUDGET_DIVISOR = 2L;

    private final ReentrantLock lock = new ReentrantLock(true);
    private final Condition budgetChanged = lock.newCondition();
    private final long fullBudgetBytes;
    private final long speculativeBudgetBytes;

    private long inFlightBytes;
    private long peakInFlightBytes;
    private int fullExclusiveWaiters;
    private int exclusiveInFlight;

    ExportByteBudget(final long fullBudgetBytes, final long speculativeBudgetBytes) {
        if (fullBudgetBytes <= 0L) {
            throw new IllegalArgumentException("fullBudgetBytes must be positive: " + fullBudgetBytes);
        }
        if (speculativeBudgetBytes <= 0L || speculativeBudgetBytes > fullBudgetBytes) {
            throw new IllegalArgumentException(
                    "speculativeBudgetBytes must be in (0, fullBudgetBytes]: " + speculativeBudgetBytes);
        }
        this.fullBudgetBytes = fullBudgetBytes;
        this.speculativeBudgetBytes = speculativeBudgetBytes;
    }

    static ExportByteBudget createDefault() {
        return createForMaxHeap(Runtime.getRuntime().maxMemory());
    }

    static ExportByteBudget createForMaxHeap(final long maxHeapBytes) {
        final long effectiveHeap =
                (maxHeapBytes <= 0L || maxHeapBytes == Long.MAX_VALUE) ? FALLBACK_MAX_HEAP_BYTES : maxHeapBytes;
        final long fullBudget =
                clamp(effectiveHeap / FULL_BUDGET_HEAP_DIVISOR, MIN_FULL_BUDGET_BYTES, MAX_FULL_BUDGET_BYTES);
        final long speculativeBudget = Math.min(
                fullBudget,
                clamp(
                        fullBudget / SPECULATIVE_BUDGET_DIVISOR,
                        MIN_SPECULATIVE_BUDGET_BYTES,
                        MAX_SPECULATIVE_BUDGET_BYTES));
        return new ExportByteBudget(fullBudget, speculativeBudget);
    }

    /**
     * Estimates peak in-flight raster working-set bytes for one page before allocating full-frame buffers.
     */
    static long estimatePageBytes(final int dstW, final int dstH, final int scale, final boolean extendEdgeColor) {
        final long pixels = (long) dstW * dstH;
        if (pixels <= 0L) {
            return 0L;
        }
        if (extendEdgeColor && dstW >= MIN_EDGE_EXTEND_DIMENSION && dstH >= MIN_EDGE_EXTEND_DIMENSION) {
            return pixels * EDGE_EXTEND_BYTES_PER_PIXEL;
        }
        if (extendEdgeColor) {
            return scale == SCALE_ONE ? pixels : pixels * FULL_FRAME_ARGB_BYTES_PER_PIXEL;
        }
        final long fullFrameBytes = scale == SCALE_ONE ? 0L : pixels * FULL_FRAME_ARGB_BYTES_PER_PIXEL;
        final long bandRows = Math.min(dstH, BAND_SCRATCH_MAX_ROWS);
        final long bandWorkingSetBytes = bandRows * dstW * BAND_WORKING_SET_BYTES_PER_PIXEL;
        final long encoderOverheadBytes = (long) dstW * FULL_FRAME_ARGB_BYTES_PER_PIXEL + ENCODER_STRIP_SCRATCH_BYTES;
        return fullFrameBytes + bandWorkingSetBytes + encoderOverheadBytes;
    }

    BudgetPhase newSpeculativePhase() {
        return new BudgetPhase(this);
    }

    Permit acquireInterruptibly(final long bytes, final BudgetPhase phase) throws InterruptedException {
        if (bytes <= 0L) {
            return Permit.NOOP;
        }
        lock.lockInterruptibly();
        boolean countedFullExclusive = false;
        boolean acquired = false;
        try {
            if (bytes > fullBudgetBytes) {
                fullExclusiveWaiters++;
                countedFullExclusive = true;
            }
            while (!canAdmitLocked(bytes, phase, countedFullExclusive)) {
                budgetChanged.await();
            }
            final boolean exclusive = claimExclusiveLocked(bytes, phase);
            inFlightBytes += bytes;
            if (inFlightBytes > peakInFlightBytes) {
                peakInFlightBytes = inFlightBytes;
            }
            acquired = true;
            return new Permit(this, bytes, exclusive);
        } finally {
            if (countedFullExclusive) {
                fullExclusiveWaiters--;
                if (!acquired) {
                    budgetChanged.signalAll();
                }
            }
            lock.unlock();
        }
    }

    Permit acquireUninterruptibly(final long bytes, final BudgetPhase phase) {
        if (bytes <= 0L) {
            return Permit.NOOP;
        }
        lock.lock();
        boolean countedFullExclusive = false;
        try {
            if (bytes > fullBudgetBytes) {
                fullExclusiveWaiters++;
                countedFullExclusive = true;
            }
            while (!canAdmitLocked(bytes, phase, countedFullExclusive)) {
                budgetChanged.awaitUninterruptibly();
            }
            final boolean exclusive = claimExclusiveLocked(bytes, phase);
            inFlightBytes += bytes;
            if (inFlightBytes > peakInFlightBytes) {
                peakInFlightBytes = inFlightBytes;
            }
            return new Permit(this, bytes, exclusive);
        } finally {
            if (countedFullExclusive) {
                fullExclusiveWaiters--;
            }
            lock.unlock();
        }
    }

    private boolean claimExclusiveLocked(final long bytes, final BudgetPhase phase) {
        final long limit = activeLimitLocked(phase);
        // Grant inner-parallel exclusivity to at most one in-flight page at a time, even across phase promotion.
        if (exclusiveInFlight == 0 && bytes > (limit / EXCLUSIVE_BUDGET_DIVISOR)) {
            exclusiveInFlight++;
            return true;
        }
        return false;
    }

    private long activeLimitLocked(final BudgetPhase phase) {
        return (phase != null && phase.speculative) ? speculativeBudgetBytes : fullBudgetBytes;
    }

    private boolean canAdmitLocked(final long bytes, final BudgetPhase phase, final boolean isFullExclusive) {
        final long limit = activeLimitLocked(phase);
        if (bytes > limit) {
            // Oversized request waits until all other in-flight work finishes, then runs exclusively.
            return inFlightBytes == 0L;
        }
        if (!isFullExclusive && fullExclusiveWaiters > 0) {
            // Yield to genuinely oversized pages waiting for exclusive drain so they cannot starve.
            return false;
        }
        return inFlightBytes + bytes <= limit;
    }

    private void release(final long bytes, final boolean exclusive) {
        lock.lock();
        try {
            if (exclusive) {
                exclusiveInFlight = Math.max(0, exclusiveInFlight - 1);
            }
            inFlightBytes = Math.max(0L, inFlightBytes - bytes);
            budgetChanged.signalAll();
        } finally {
            lock.unlock();
        }
    }

    private void promotePhase(final BudgetPhase phase) {
        lock.lock();
        try {
            if (phase.speculative) {
                phase.speculative = false;
                budgetChanged.signalAll();
            }
        } finally {
            lock.unlock();
        }
    }

    long fullBudgetBytes() {
        return fullBudgetBytes;
    }

    long speculativeBudgetBytes() {
        return speculativeBudgetBytes;
    }

    long inFlightBytes() {
        lock.lock();
        try {
            return inFlightBytes;
        } finally {
            lock.unlock();
        }
    }

    long peakInFlightBytes() {
        lock.lock();
        try {
            return peakInFlightBytes;
        } finally {
            lock.unlock();
        }
    }

    private static long clamp(final long value, final long min, final long max) {
        return Math.max(min, Math.min(max, value));
    }

    /**
     * Tracks whether a speculative batch is still subject to the tighter speculative byte cap.
     */
    static final class BudgetPhase {
        private final ExportByteBudget owner;
        private boolean speculative = true;

        private BudgetPhase(final ExportByteBudget owner) {
            this.owner = owner;
        }

        void promoteToFull() {
            owner.promotePhase(this);
        }
    }

    /**
     * Scoped budget permit released in a {@code finally} block when page rendering exits.
     */
    static final class Permit {
        static final Permit NOOP = new Permit(null, 0L, false);

        private final ExportByteBudget owner;
        private final long bytes;
        private final boolean exclusive;
        private boolean released;

        private Permit(final ExportByteBudget owner, final long bytes, final boolean exclusive) {
            this.owner = owner;
            this.bytes = bytes;
            this.exclusive = exclusive;
        }

        /**
         * Returns {@code true} when budget admission guarantees this permit is the sole inner-parallel page.
         */
        boolean isExclusive() {
            return exclusive;
        }

        void release() {
            if (released || owner == null || bytes <= 0L) {
                return;
            }
            released = true;
            owner.release(bytes, exclusive);
        }
    }
}
