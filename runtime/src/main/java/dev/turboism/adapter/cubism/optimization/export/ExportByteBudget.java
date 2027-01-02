package dev.turboism.adapter.cubism.optimization.export;

import dev.turboism.runtime.exec.ByteBudgetGate;

/**
 * Event-driven byte-budget admission controller for concurrent atlas page rendering and encoding.
 *
 * <p>Delegates fair-lock event-driven admission to {@link ByteBudgetGate} without timers or
 * polling loops. Supports a tighter speculative budget during
 * {@link FastPngExporter#prestartFromSourceModel} that is atomically promoted to the full export
 * budget once {@link FastPngExporter#enterAndPrepare} begins, and guarantees exclusive admission
 * for any single page whose estimated working set exceeds the active budget limit.</p>
 */
final class ExportByteBudget {

    static final long MIN_FULL_BUDGET_BYTES = ByteBudgetGate.MIN_DEFAULT_BUDGET_BYTES;
    static final long MAX_FULL_BUDGET_BYTES = ByteBudgetGate.MAX_DEFAULT_BUDGET_BYTES;
    static final long MIN_SPECULATIVE_BUDGET_BYTES = 16L * 1024L * 1024L;
    static final long MAX_SPECULATIVE_BUDGET_BYTES = 64L * 1024L * 1024L;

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

    private final ByteBudgetGate gate;

    ExportByteBudget(final long fullBudgetBytes, final long speculativeBudgetBytes) {
        this.gate = new ByteBudgetGate(fullBudgetBytes, speculativeBudgetBytes, EXCLUSIVE_BUDGET_DIVISOR);
    }

    static ExportByteBudget createDefault() {
        return createForMaxHeap(Runtime.getRuntime().maxMemory());
    }

    static ExportByteBudget createForMaxHeap(final long maxHeapBytes) {
        final long fullBudget = ByteBudgetGate.defaultLimitBytesForMaxHeap(maxHeapBytes);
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
        return new BudgetPhase(gate.newSpeculativePhase());
    }

    Permit acquireInterruptibly(final long bytes, final BudgetPhase phase) throws InterruptedException {
        final ByteBudgetGate.Permit permit = gate.acquireInterruptibly(bytes, phase == null ? null : phase.delegate);
        return permit == ByteBudgetGate.Permit.NOOP ? Permit.NOOP : new Permit(permit);
    }

    Permit acquireUninterruptibly(final long bytes, final BudgetPhase phase) {
        final ByteBudgetGate.Permit permit = gate.acquireUninterruptibly(bytes, phase == null ? null : phase.delegate);
        return permit == ByteBudgetGate.Permit.NOOP ? Permit.NOOP : new Permit(permit);
    }

    long fullBudgetBytes() {
        return gate.fullBudgetBytes();
    }

    long speculativeBudgetBytes() {
        return gate.speculativeBudgetBytes();
    }

    long inFlightBytes() {
        return gate.inFlightBytes();
    }

    long peakInFlightBytes() {
        return gate.peakInFlightBytes();
    }

    private static long clamp(final long value, final long min, final long max) {
        return Math.max(min, Math.min(max, value));
    }

    /**
     * Tracks whether a speculative batch is still subject to the tighter speculative byte cap.
     */
    static final class BudgetPhase {
        private final ByteBudgetGate.BudgetPhase delegate;

        private BudgetPhase(final ByteBudgetGate.BudgetPhase delegate) {
            this.delegate = delegate;
        }

        void promoteToFull() {
            delegate.promoteToFull();
        }
    }

    /**
     * Scoped budget permit released in a {@code finally} block when page rendering exits.
     */
    static final class Permit {
        static final Permit NOOP = new Permit(ByteBudgetGate.Permit.NOOP);

        private final ByteBudgetGate.Permit delegate;

        private Permit(final ByteBudgetGate.Permit delegate) {
            this.delegate = delegate;
        }

        /**
         * Returns {@code true} when budget admission guarantees this permit is the sole inner-parallel page.
         */
        boolean isExclusive() {
            return delegate.isExclusive();
        }

        void release() {
            delegate.release();
        }
    }
}
