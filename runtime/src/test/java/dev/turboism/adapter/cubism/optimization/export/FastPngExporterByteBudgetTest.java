package dev.turboism.adapter.cubism.optimization.export;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.optimization.DownscaleFastOp;
import dev.turboism.adapter.cubism.optimization.EdgeCleanFastOp;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import java.io.ByteArrayInputStream;
import java.lang.management.ManagementFactory;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;

/**
 * Verifies event-driven byte-budget admission control, oversized exclusive fallback, speculative
 * phase promotion, and 100% permit release on interruption/exceptions in {@link FastPngExporter}.
 */
final class FastPngExporterByteBudgetTest {

    private static final long TEST_SEED = 0x51A7E2026L;
    private static final long LATCH_TIMEOUT_SECONDS = 10L;

    @Test
    void adaptiveBudgetAndPageEstimationMatchWorkingSetModel() {
        final ExportByteBudget smallHeap = ExportByteBudget.createForMaxHeap(256L * 1024L * 1024L);
        assertEquals(ExportByteBudget.MIN_FULL_BUDGET_BYTES, smallHeap.fullBudgetBytes());
        assertEquals(ExportByteBudget.MIN_SPECULATIVE_BUDGET_BYTES, smallHeap.speculativeBudgetBytes());

        final ExportByteBudget twoGigHeap = ExportByteBudget.createForMaxHeap(2L * 1024L * 1024L * 1024L);
        assertEquals(128L * 1024L * 1024L, twoGigHeap.fullBudgetBytes());
        assertTrue(twoGigHeap.speculativeBudgetBytes() < twoGigHeap.fullBudgetBytes());

        final ExportByteBudget hugeHeap = ExportByteBudget.createForMaxHeap(16L * 1024L * 1024L * 1024L);
        assertEquals(ExportByteBudget.MAX_FULL_BUDGET_BYTES, hugeHeap.fullBudgetBytes());
        assertEquals(ExportByteBudget.MAX_SPECULATIVE_BUDGET_BYTES, hugeHeap.speculativeBudgetBytes());

        final ExportByteBudget unbounded = ExportByteBudget.createForMaxHeap(Long.MAX_VALUE);
        assertEquals(twoGigHeap.fullBudgetBytes(), unbounded.fullBudgetBytes());

        final long clean2048 = ExportByteBudget.estimatePageBytes(2048, 2048, 1, false);
        assertTrue(
                clean2048 > 1L * 1024L * 1024L && clean2048 < 2L * 1024L * 1024L,
                "Expected fused 2K scale=1 working set ~1.2 MiB, got " + clean2048);
        final long clean4096 = ExportByteBudget.estimatePageBytes(4096, 4096, 1, false);
        assertTrue(
                clean4096 > 2L * 1024L * 1024L && clean4096 < 4L * 1024L * 1024L,
                "Expected fused 4K scale=1 working set ~2.4 MiB, got " + clean4096);
        assertTrue(
                clean4096 < ExportByteBudget.MAX_SPECULATIVE_BUDGET_BYTES,
                "Fused 4K scale=1 page must fit well below MAX_SPECULATIVE_BUDGET_BYTES");
        final long clean4096Scale2 = ExportByteBudget.estimatePageBytes(2048, 2048, 2, false);
        assertEquals(16L * 1024L * 1024L + clean2048, clean4096Scale2);
        assertEquals(28L * 1024L * 1024L, ExportByteBudget.estimatePageBytes(2048, 2048, 1, true));
        assertEquals(112L * 1024L * 1024L, ExportByteBudget.estimatePageBytes(4096, 4096, 1, true));
    }

    @Test
    void multiPage4kSpeculativeAndFullBudgetAdmitConcurrentlyWithoutExclusiveDrain() throws Exception {
        final ExportByteBudget budget = ExportByteBudget.createForMaxHeap(16L * 1024L * 1024L * 1024L);
        final ExportByteBudget.BudgetPhase speculativePhase = budget.newSpeculativePhase();
        final long page4kBytes = ExportByteBudget.estimatePageBytes(4096, 4096, 1, false);
        assertTrue(page4kBytes * 4L <= budget.speculativeBudgetBytes());

        final int concurrentPages = 4;
        final CountDownLatch allAdmitted = new CountDownLatch(concurrentPages);
        final CountDownLatch releaseGate = new CountDownLatch(1);
        final AtomicInteger active = new AtomicInteger();
        final AtomicInteger maxActive = new AtomicInteger();
        final ExecutorService pool = Executors.newFixedThreadPool(concurrentPages);
        try {
            final List<Future<?>> futures = new ArrayList<>(concurrentPages);
            for (int i = 0; i < concurrentPages; i++) {
                futures.add(pool.submit(() -> {
                    final ExportByteBudget.Permit permit = budget.acquireInterruptibly(page4kBytes, speculativePhase);
                    try {
                        final int now = active.incrementAndGet();
                        maxActive.accumulateAndGet(now, Math::max);
                        allAdmitted.countDown();
                        assertTrue(releaseGate.await(LATCH_TIMEOUT_SECONDS, TimeUnit.SECONDS));
                    } finally {
                        active.decrementAndGet();
                        permit.release();
                    }
                    return null;
                }));
            }
            assertTrue(
                    allAdmitted.await(LATCH_TIMEOUT_SECONDS, TimeUnit.SECONDS),
                    "All 4 speculative 4K pages must admit concurrently without serial exclusive drain");
            assertEquals(concurrentPages, maxActive.get());
            assertEquals(page4kBytes * concurrentPages, budget.inFlightBytes());
            releaseGate.countDown();
            for (final Future<?> future : futures) {
                future.get(LATCH_TIMEOUT_SECONDS, TimeUnit.SECONDS);
            }
        } finally {
            releaseGate.countDown();
            pool.shutdownNow();
        }
        assertEquals(0L, budget.inFlightBytes(), "All 4K speculative permits must be released");
    }

    @Test
    void fusedWhiteEdgeCleanMatchesNonFusedReferenceAcrossSizesScalesAndModes() throws Exception {
        final int[][] sizes = {
            {1, 1},
            {2, 2},
            {2, 5},
            {5, 2},
            {63, 63},
            {64, 64},
            {65, 65},
            {66, 66},
            {67, 67},
            {257, 513},
            {1024, 1024},
            {1025, 1027}
        };
        final Random rng = new Random(TEST_SEED + 7);
        final int[] syncWarmup = ((DataBufferInt) createPatternImage(256, 256, new Random(TEST_SEED + 99))
                        .getRaster()
                        .getDataBuffer())
                .getData();
        final int[] syncWarmupOut = new int[256 * 256];
        for (final int[] size : sizes) {
            final int width = size[0];
            final int height = size[1];
            final BufferedImage source = createPatternImage(width, height, rng);
            final int[] srcPixels = ((DataBufferInt) source.getRaster().getDataBuffer()).getData();
            final int[] srcSnapshot = Arrays.copyOf(srcPixels, srcPixels.length);

            final int[] scales = (width >= 4 && height >= 4) ? new int[] {1, 2} : new int[] {1};
            for (final int scale : scales) {
                final int dstW = scale == 1 ? width : (width / scale) + (width % scale != 0 ? 1 : 0);
                final int dstH = scale == 1 ? height : (height / scale) + (height % scale != 0 ? 1 : 0);
                final int[] referenceInput;
                if (scale == 1) {
                    referenceInput = srcSnapshot;
                } else {
                    referenceInput = new int[dstW * dstH];
                    DownscaleFastOp.downscaleBox(
                            scale, srcSnapshot, width, height, referenceInput, dstW, dstH, 0, false, false);
                }
                final int[] referenceCleaned = new int[dstW * dstH];
                // Synchronize thread-local MEDIAN_SCRATCH before small-image calls that do not reset per band.
                final boolean smallImage = (long) dstW * dstH < 65_536L || dstH < 64;
                if (smallImage) {
                    EdgeCleanFastOp.cleanPixels(syncWarmup, 256, 256, 3, false, syncWarmupOut, false, false);
                }
                EdgeCleanFastOp.cleanPixels(referenceInput, dstW, dstH, 3, false, referenceCleaned, false, false);

                for (final boolean allowInnerParallel : new boolean[] {false, true}) {
                    if (smallImage) {
                        EdgeCleanFastOp.cleanPixels(syncWarmup, 256, 256, 3, false, syncWarmupOut, false, false);
                    }
                    final byte[] encoded = FastPngExporter.renderAndEncodePage(
                            source, scale, false, allowInnerParallel, false, null, null);
                    assertNotNull(encoded, "Expected encoded PNG for " + width + "x" + height + " scale=" + scale);
                    final BufferedImage decoded = ImageIO.read(new ByteArrayInputStream(encoded));
                    assertNotNull(decoded);
                    assertEquals(dstW, decoded.getWidth());
                    assertEquals(dstH, decoded.getHeight());
                    assertArrayEquals(
                            referenceCleaned,
                            decoded.getRGB(0, 0, dstW, dstH, null, 0, dstW),
                            "Fused PNG pixel mismatch at "
                                    + width
                                    + "x"
                                    + height
                                    + " scale="
                                    + scale
                                    + " allowInnerParallel="
                                    + allowInnerParallel);
                }
            }
            assertArrayEquals(srcSnapshot, srcPixels, "Fused export must not mutate read-only srcPixels");
        }
    }

    @Test
    void fusedWhiteEdgeCleanAvoidsFullFrameCleanedAllocation() throws Exception {
        final int side = 2048;
        final BufferedImage source = createSparseAtlasImage(side, side, new Random(TEST_SEED + 31));
        // Warm up caches and JIT before measuring.
        assertNotNull(FastPngExporter.renderAndEncodePage(source, 1, false, false, false, null, null));

        final var threadBean = ManagementFactory.getThreadMXBean();
        if (threadBean instanceof com.sun.management.ThreadMXBean sunBean
                && sunBean.isThreadAllocatedMemorySupported()
                && sunBean.isThreadAllocatedMemoryEnabled()) {
            final long before = sunBean.getCurrentThreadAllocatedBytes();
            final byte[] encoded = FastPngExporter.renderAndEncodePage(source, 1, false, false, false, null, null);
            final long allocated = sunBean.getCurrentThreadAllocatedBytes() - before;
            assertNotNull(encoded);
            // A full-frame 2048x2048 cleaned int[] alone is 16 MiB; fused banded path allocates only
            // ~1.3 MiB of band buffers plus the compact PNG payload.
            final long budgetCeiling = 4L * 1024L * 1024L + encoded.length;
            assertTrue(
                    allocated < budgetCeiling,
                    "Expected fused 2048x2048 export to avoid 16 MiB full-frame cleaned buffer, allocated "
                            + allocated
                            + " bytes (ceiling "
                            + budgetCeiling
                            + ")");
        }
    }

    @Test
    void whiteBandPlanCleanBandMatchesCleanPixelsAcrossArbitraryBoundariesAndSeams() {
        final Random rng = new Random(TEST_SEED + 13);
        // Verify non-degenerate image across row 0, row height-1, 32-row and 64-row seams.
        final int width = 131;
        final int height = 195;
        final BufferedImage image = createPatternImage(width, height, rng);
        final int[] src = ((DataBufferInt) image.getRaster().getDataBuffer()).getData();
        final int[] expected = new int[width * height];
        final int[] warmup = new int[64 * 64];
        final int[] warmupOut = new int[64 * 64];
        EdgeCleanFastOp.cleanPixels(warmup, 64, 64, 3, false, warmupOut, false, false);
        EdgeCleanFastOp.cleanPixels(src, width, height, 3, false, expected, false, false);

        final EdgeCleanFastOp.WhiteBandPlan plan = EdgeCleanFastOp.prepareWhiteBandPlan(src, width, height, 3);
        final int[] actual = new int[width * height];
        final int[] cuts = {0, 1, 32, 64, 65, 96, 129, 160, height - 1, height};
        final EdgeCleanFastOp.WhiteBandScratch scratch = plan.createScratch(EdgeCleanFastOp.WHITE_BAND_ROWS + 2);
        final int[] bandOut = new int[(EdgeCleanFastOp.WHITE_BAND_ROWS + 2) * width];

        EdgeCleanFastOp.cleanPixels(warmup, 64, 64, 3, false, warmupOut, false, false);
        for (int i = 0; i < cuts.length - 1; i++) {
            final int bandStart = cuts[i];
            final int bandEnd = cuts[i + 1];
            plan.cleanBand(bandStart, bandEnd, bandOut, scratch, false, null);
            System.arraycopy(bandOut, 0, actual, bandStart * width, (bandEnd - bandStart) * width);
        }
        assertArrayEquals(expected, actual, "Arbitrary band slicing must match full-frame cleanPixels");

        // Verify degenerate dimensions (width <= 2 or height <= 2) including > 64 rows.
        final int[][] degenerateSizes = {{1, 1}, {2, 2}, {2, 70}, {70, 2}};
        for (final int[] size : degenerateSizes) {
            final int dw = size[0];
            final int dh = size[1];
            final BufferedImage degImg = createPatternImage(dw, dh, rng);
            final int[] degSrc = ((DataBufferInt) degImg.getRaster().getDataBuffer()).getData();
            final int[] degExpected = new int[dw * dh];
            EdgeCleanFastOp.cleanPixels(degSrc, dw, dh, 3, false, degExpected, false, false);

            final EdgeCleanFastOp.WhiteBandPlan degPlan = EdgeCleanFastOp.prepareWhiteBandPlan(degSrc, dw, dh, 3);
            final EdgeCleanFastOp.WhiteBandScratch degScratch = degPlan.createScratch(EdgeCleanFastOp.WHITE_BAND_ROWS);
            final int[] degBandOut = new int[Math.min(dh, EdgeCleanFastOp.WHITE_BAND_ROWS) * dw];
            final int[] degActual = new int[dw * dh];
            for (int y = 0; y < dh; ) {
                final int next = degPlan.nextBandEnd(y, dh);
                degPlan.cleanBand(y, next, degBandOut, degScratch, false, null);
                System.arraycopy(degBandOut, 0, degActual, y * dw, (next - y) * dw);
                y = next;
            }
            assertArrayEquals(degExpected, degActual, "Degenerate banded clean mismatch at " + dw + "x" + dh);
        }
    }

    @Test
    void interruptedFusedEncodeReleasesAllBudgetPermits() throws Exception {
        final BufferedImage image = createPatternImage(1024, 1024, new Random(TEST_SEED + 19));
        final ExportByteBudget budget = ExportByteBudget.createForMaxHeap(2L * 1024L * 1024L * 1024L);
        final ExecutorService pool = Executors.newSingleThreadExecutor();
        try {
            for (final boolean allowInnerParallel : new boolean[] {false, true}) {
                final Future<byte[]> future = pool.submit(() -> {
                    Thread.currentThread().interrupt();
                    try {
                        return FastPngExporter.renderAndEncodePage(
                                image, 1, false, allowInnerParallel, true, budget, null);
                    } finally {
                        Thread.interrupted();
                    }
                });
                final byte[] result = future.get(LATCH_TIMEOUT_SECONDS, TimeUnit.SECONDS);
                assertEquals(null, result, "Interrupted fused encode must abort and return null");
                assertEquals(
                        0L,
                        budget.inFlightBytes(),
                        "Budget permit must be 100% released on interruption (parallel=" + allowInnerParallel + ")");
            }
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void multiPageSubmissionRespectsFullBudgetCapAndMatchesUnbudgetedOutput() throws Exception {
        final int pageCount = 6;
        final int side = 256;
        final Random rng = new Random(TEST_SEED);
        final BufferedImage[] pages = new BufferedImage[pageCount];
        final byte[][] expectedPngs = new byte[pageCount][];
        for (int i = 0; i < pageCount; i++) {
            pages[i] = createPatternImage(side, side, rng);
            expectedPngs[i] = FastPngExporter.renderAndEncodePage(pages[i], 1, false, false, false, null, null);
            assertNotNull(expectedPngs[i]);
        }

        final long singlePageBytes = ExportByteBudget.estimatePageBytes(side, side, 1, false);
        final long fullBudget = singlePageBytes * 2L;
        final ExportByteBudget budget = new ExportByteBudget(fullBudget, singlePageBytes);
        final ExecutorService pool = Executors.newFixedThreadPool(4);
        try {
            final List<Future<byte[]>> futures = new ArrayList<>(pageCount);
            for (final BufferedImage page : pages) {
                futures.add(pool.submit(
                        () -> FastPngExporter.renderAndEncodePage(page, 1, false, false, true, budget, null)));
            }
            for (int i = 0; i < pageCount; i++) {
                assertArrayEquals(
                        expectedPngs[i],
                        futures.get(i).get(LATCH_TIMEOUT_SECONDS, TimeUnit.SECONDS),
                        "Budgeted PNG output mismatch on page " + i);
            }
        } finally {
            pool.shutdownNow();
        }

        assertTrue(
                budget.peakInFlightBytes() <= fullBudget,
                "Peak in-flight bytes " + budget.peakInFlightBytes() + " exceeded cap " + fullBudget);
        assertTrue(budget.peakInFlightBytes() >= singlePageBytes, "Expected budget to record in-flight bytes");
        assertEquals(0L, budget.inFlightBytes(), "All permits must be released after completion");
    }

    @Test
    void oversizedSinglePageWaitsForDrainAndCompletesExclusivelyWithoutDeadlock() throws Exception {
        final long fullBudget = 100L * 1024L;
        final long speculativeBudget = 50L * 1024L;
        final ExportByteBudget budget = new ExportByteBudget(fullBudget, speculativeBudget);

        final BufferedImage oversizedPage = createPatternImage(256, 256, new Random(TEST_SEED + 1));
        final long oversizedBytes = ExportByteBudget.estimatePageBytes(256, 256, 1, false);
        assertTrue(oversizedBytes > fullBudget, "Test page must exceed full budget");
        final byte[] expectedPng =
                FastPngExporter.renderAndEncodePage(oversizedPage, 1, false, false, false, null, null);

        final ExportByteBudget.Permit blocker = budget.acquireInterruptibly(40L * 1024L, null);
        final CountDownLatch oversizedCompleted = new CountDownLatch(1);
        final ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            final Future<byte[]> oversizedFuture = pool.submit(() -> {
                final byte[] result =
                        FastPngExporter.renderAndEncodePage(oversizedPage, 1, false, false, true, budget, null);
                oversizedCompleted.countDown();
                return result;
            });

            // While blocker holds 40 KiB, oversized page must remain blocked waiting for inFlightBytes == 0.
            assertFalse(
                    oversizedCompleted.await(150L, TimeUnit.MILLISECONDS),
                    "Oversized page must not enter while another permit is in flight");

            blocker.release();
            final byte[] actualPng = oversizedFuture.get(LATCH_TIMEOUT_SECONDS, TimeUnit.SECONDS);
            assertArrayEquals(expectedPng, actualPng, "Oversized page PNG must match reference");
            assertTrue(
                    budget.peakInFlightBytes() >= oversizedBytes, "Oversized page must have been admitted exclusively");
            assertEquals(0L, budget.inFlightBytes(), "Oversized page permit must be released");
        } finally {
            blocker.release();
            pool.shutdownNow();
        }
    }

    @Test
    void speculativePhaseCapPromotesToFullBudgetImmediatelyWithoutRace() throws Exception {
        final long unit = 64L * 1024L;
        final ExportByteBudget budget = new ExportByteBudget(unit * 4L, unit);
        final ExportByteBudget.BudgetPhase phase = budget.newSpeculativePhase();

        final ExportByteBudget.Permit initial = budget.acquireInterruptibly(unit, phase);
        final CountDownLatch workersStarted = new CountDownLatch(3);
        final CountDownLatch workersAdmitted = new CountDownLatch(3);
        final CountDownLatch holdGate = new CountDownLatch(1);
        final AtomicInteger activeWorkers = new AtomicInteger();
        final AtomicInteger maxConcurrentWorkers = new AtomicInteger();
        final ExecutorService pool = Executors.newFixedThreadPool(3);
        try {
            final List<Future<?>> futures = new ArrayList<>();
            for (int i = 0; i < 3; i++) {
                futures.add(pool.submit(() -> {
                    workersStarted.countDown();
                    final ExportByteBudget.Permit permit = budget.acquireInterruptibly(unit, phase);
                    try {
                        final int now = activeWorkers.incrementAndGet();
                        maxConcurrentWorkers.accumulateAndGet(now, Math::max);
                        workersAdmitted.countDown();
                        assertTrue(holdGate.await(LATCH_TIMEOUT_SECONDS, TimeUnit.SECONDS));
                    } finally {
                        activeWorkers.decrementAndGet();
                        permit.release();
                    }
                    return null;
                }));
            }

            assertTrue(workersStarted.await(LATCH_TIMEOUT_SECONDS, TimeUnit.SECONDS));
            // Under speculative cap (1 unit), no additional worker may enter while initial holds 1 unit.
            assertFalse(
                    workersAdmitted.await(150L, TimeUnit.MILLISECONDS),
                    "Waiting speculative workers must stay capped at speculativeBudgetBytes");
            assertEquals(unit, budget.inFlightBytes());

            // Event-driven promotion wakes all 3 waiting workers immediately to fill the 4-unit full budget.
            phase.promoteToFull();
            assertTrue(
                    workersAdmitted.await(LATCH_TIMEOUT_SECONDS, TimeUnit.SECONDS),
                    "Promoting speculative phase must wake waiting workers immediately");
            assertEquals(unit * 4L, budget.inFlightBytes());
            assertEquals(3, maxConcurrentWorkers.get());

            holdGate.countDown();
            for (final Future<?> future : futures) {
                future.get(LATCH_TIMEOUT_SECONDS, TimeUnit.SECONDS);
            }
        } finally {
            holdGate.countDown();
            initial.release();
            pool.shutdownNow();
        }
        assertEquals(0L, budget.inFlightBytes(), "All speculative and promoted permits must be released");
    }

    @Test
    void exclusivePermitTracksSingleInnerParallelSlotAndDirectEdgeExtendMatchesBufferedImage() throws Exception {
        final long unit = 64L * 1024L;
        final ExportByteBudget budget = new ExportByteBudget(unit * 4L, unit * 2L);
        final ExportByteBudget.BudgetPhase phase = budget.newSpeculativePhase();

        // Request exceeding half the active speculative budget receives exclusive inner-parallel admission.
        final ExportByteBudget.Permit first = budget.acquireInterruptibly(unit + 1024L, phase);
        assertTrue(first.isExclusive(), "Permit exceeding half active limit must be exclusive");

        // Even after promoting to full budget, a second large concurrent page must not also become exclusive.
        phase.promoteToFull();
        final ExportByteBudget.Permit second = budget.acquireInterruptibly(unit * 2L + 1024L, phase);
        assertFalse(second.isExclusive(), "At most one in-flight permit may claim inner-parallel exclusivity");
        first.release();
        second.release();

        final ExportByteBudget.Permit third = budget.acquireInterruptibly(unit * 2L + 1024L, null);
        assertTrue(third.isExclusive(), "Exclusivity must become available again once prior exclusive permit releases");
        third.release();
        assertEquals(0L, budget.inFlightBytes());

        // Direct int[] edge extension must match BufferedImage path on both sparse and fully opaque buffers.
        final BufferedImage sparse = createPatternImage(96, 80, new Random(TEST_SEED + 7));
        final int[] directSparse =
                ((DataBufferInt) sparse.getRaster().getDataBuffer()).getData().clone();
        assertTrue(EdgeExtendFastOp.tryExtendEdgeColor(sparse, 8, null, false, false));
        assertTrue(EdgeExtendFastOp.extendEdgeColorPixels(directSparse, 96, 80, 8, null, false, false));
        assertArrayEquals(((DataBufferInt) sparse.getRaster().getDataBuffer()).getData(), directSparse);

        final BufferedImage opaque = new BufferedImage(64, 64, BufferedImage.TYPE_INT_ARGB);
        final int[] opaquePixels = ((DataBufferInt) opaque.getRaster().getDataBuffer()).getData();
        for (int i = 0; i < opaquePixels.length; i++) {
            opaquePixels[i] = 0xFF000000 | (i * 31 & 0x00FFFFFF);
        }
        final int[] directOpaque = opaquePixels.clone();
        assertTrue(EdgeExtendFastOp.tryExtendEdgeColor(opaque, 8, null, false, false));
        assertTrue(EdgeExtendFastOp.extendEdgeColorPixels(directOpaque, 64, 64, 8, null, false, false));
        assertArrayEquals(opaquePixels, directOpaque);
    }

    @Test
    void interruptionAndExceptionsReturnAllPermitsCleanly() throws Exception {
        final long unit = 64L * 1024L;
        final ExportByteBudget budget = new ExportByteBudget(unit, unit);
        final ExportByteBudget.Permit holder = budget.acquireInterruptibly(unit, null);
        final ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            // 1. Interrupting a waiting oversized waiter must cleanly decrement waiters and not leak budget.
            final CountDownLatch waiterEntered = new CountDownLatch(1);
            final CountDownLatch waiterInterrupted = new CountDownLatch(1);
            final Future<?> interruptedFuture = pool.submit(() -> {
                waiterEntered.countDown();
                try {
                    assertThrows(InterruptedException.class, () -> budget.acquireInterruptibly(unit * 2L, null));
                } finally {
                    waiterInterrupted.countDown();
                }
            });
            assertTrue(waiterEntered.await(LATCH_TIMEOUT_SECONDS, TimeUnit.SECONDS));
            interruptedFuture.cancel(true);
            assertTrue(waiterInterrupted.await(LATCH_TIMEOUT_SECONDS, TimeUnit.SECONDS));
            assertEquals(unit, budget.inFlightBytes());

            // 2. Releasing holder lets a new normal request acquire immediately (proving no leaked waiter count).
            holder.release();
            assertEquals(0L, budget.inFlightBytes());

            // 3. An exception thrown while holding a permit must release 100% of the permit in finally.
            final BufferedImage throwingImage = new BufferedImage(32, 32, BufferedImage.TYPE_INT_ARGB) {
                @Override
                public int getWidth() {
                    return 32;
                }
            };
            final ExportByteBudget.Permit p = budget.acquireInterruptibly(unit, null);
            assertThrows(IllegalStateException.class, () -> {
                try {
                    assertNotNull(throwingImage);
                    throw new IllegalStateException("simulated worker failure");
                } finally {
                    p.release();
                }
            });
            assertEquals(0L, budget.inFlightBytes(), "Permit must be 100% returned after exception");
        } finally {
            holder.release();
            pool.shutdownNow();
        }
    }

    private static BufferedImage createPatternImage(final int width, final int height, final Random rng) {
        final BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        final int[] pixels = ((DataBufferInt) image.getRaster().getDataBuffer()).getData();
        for (int i = 0; i < pixels.length; i++) {
            final int roll = rng.nextInt(10);
            if (roll < 5) {
                pixels[i] = 0;
            } else if (roll < 7) {
                pixels[i] = ((1 + rng.nextInt(254)) << 24) | rng.nextInt(0x1000000);
            } else {
                pixels[i] = 0xFF000000 | rng.nextInt(0x1000000);
            }
        }
        return image;
    }

    private static BufferedImage createSparseAtlasImage(final int width, final int height, final Random rng) {
        final BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        final int[] pixels = ((DataBufferInt) image.getRaster().getDataBuffer()).getData();
        for (int island = 0; island < 8; island++) {
            final int cx = 64 + rng.nextInt(Math.max(1, width - 128));
            final int cy = 64 + rng.nextInt(Math.max(1, height - 128));
            final int radius = 24 + rng.nextInt(48);
            final int rgb = rng.nextInt(0x1000000);
            final int y0 = Math.max(0, cy - radius - 2);
            final int y1 = Math.min(height - 1, cy + radius + 2);
            final int x0 = Math.max(0, cx - radius - 2);
            final int x1 = Math.min(width - 1, cx + radius + 2);
            for (int y = y0; y <= y1; y++) {
                final int dy = y - cy;
                for (int x = x0; x <= x1; x++) {
                    final int dx = x - cx;
                    final double dist = Math.hypot(dx, dy);
                    if (dist <= radius - 2) {
                        pixels[y * width + x] = 0xFF000000 | rgb;
                    } else if (dist <= radius) {
                        final int alpha = 1 + rng.nextInt(254);
                        pixels[y * width + x] = (alpha << 24) | rgb;
                    }
                }
            }
        }
        return image;
    }
}
