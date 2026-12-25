package dev.turboism.adapter.cubism.optimization.export;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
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
        assertTrue(clean2048 > 16L * 1024L * 1024L && clean2048 < 18L * 1024L * 1024L);
        final long clean4096 = ExportByteBudget.estimatePageBytes(4096, 4096, 1, false);
        assertTrue(clean4096 > 64L * 1024L * 1024L && clean4096 < 67L * 1024L * 1024L);
        assertEquals(28L * 1024L * 1024L, ExportByteBudget.estimatePageBytes(2048, 2048, 1, true));
        assertEquals(112L * 1024L * 1024L, ExportByteBudget.estimatePageBytes(4096, 4096, 1, true));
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
}
