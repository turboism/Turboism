package dev.turboism.runtime.exec;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

/**
 * Unit tests for {@link ByteBudgetGate} covering heap-proportional sizing, speculative phase
 * promotion, oversized anti-starvation drain and interruption wake-up, uninterruptible acquisition,
 * exclusive-slot divisor toggle, peak tracking, and idempotent permit release.
 */
final class ByteBudgetGateTest {

    private static final long AWAIT_SECONDS = 5L;

    @Test
    void validatesConstructorArgumentsAndPhaseOwnership() {
        assertThrows(IllegalArgumentException.class, () -> new ByteBudgetGate(0L, 0L));
        assertThrows(IllegalArgumentException.class, () -> new ByteBudgetGate(-1L, 0L));
        assertThrows(IllegalArgumentException.class, () -> new ByteBudgetGate(100L, -1L));
        assertThrows(IllegalArgumentException.class, () -> new ByteBudgetGate(100L, 0L, 2L));
        assertThrows(IllegalArgumentException.class, () -> new ByteBudgetGate(100L, 101L, 2L));
        assertThrows(IllegalArgumentException.class, () -> new ByteBudgetGate(100L, 50L, -1L));

        final ByteBudgetGate singleTier = new ByteBudgetGate(1024L, 0L);
        assertEquals(1024L, singleTier.fullBudgetBytes());
        assertEquals(1024L, singleTier.speculativeBudgetBytes());

        final ByteBudgetGate otherGate = new ByteBudgetGate(1024L, 512L, 2L);
        final ByteBudgetGate.BudgetPhase foreignPhase = otherGate.newSpeculativePhase();
        assertThrows(IllegalArgumentException.class, () -> singleTier.acquireInterruptibly(64L, foreignPhase));
        assertThrows(IllegalArgumentException.class, () -> singleTier.acquireUninterruptibly(64L, foreignPhase));
    }

    @Test
    void computesDefaultHeapProportionalLimitWithFallbackAndClamping() {
        assertEquals(
                ByteBudgetGate.MIN_DEFAULT_BUDGET_BYTES,
                ByteBudgetGate.defaultLimitBytesForMaxHeap(256L * 1024L * 1024L));
        assertEquals(128L * 1024L * 1024L, ByteBudgetGate.defaultLimitBytesForMaxHeap(2L * 1024L * 1024L * 1024L));
        assertEquals(
                ByteBudgetGate.MAX_DEFAULT_BUDGET_BYTES,
                ByteBudgetGate.defaultLimitBytesForMaxHeap(16L * 1024L * 1024L * 1024L));

        // Non-positive and Long.MAX_VALUE heap sizes fall back to 2 GiB -> 128 MiB.
        assertEquals(128L * 1024L * 1024L, ByteBudgetGate.defaultLimitBytesForMaxHeap(0L));
        assertEquals(128L * 1024L * 1024L, ByteBudgetGate.defaultLimitBytesForMaxHeap(-1L));
        assertEquals(128L * 1024L * 1024L, ByteBudgetGate.defaultLimitBytesForMaxHeap(Long.MAX_VALUE));

        final long runtimeDefault = ByteBudgetGate.defaultLimitBytes();
        assertTrue(runtimeDefault >= ByteBudgetGate.MIN_DEFAULT_BUDGET_BYTES);
        assertTrue(runtimeDefault <= ByteBudgetGate.MAX_DEFAULT_BUDGET_BYTES);
    }

    @Test
    void promotesSpeculativePhaseAtomicallyAndWakesWaitingThreads() throws Exception {
        final long unit = 64L * 1024L;
        final ByteBudgetGate gate = new ByteBudgetGate(unit * 4L, unit, 2L);
        final ByteBudgetGate.BudgetPhase phase = gate.newSpeculativePhase();

        final ByteBudgetGate.Permit initial = gate.acquireInterruptibly(unit, phase);
        final CountDownLatch started = new CountDownLatch(3);
        final CountDownLatch admitted = new CountDownLatch(3);
        final CountDownLatch releaseWorkers = new CountDownLatch(1);
        final AtomicInteger maxActive = new AtomicInteger();
        final AtomicInteger active = new AtomicInteger();
        final ExecutorService pool = Executors.newFixedThreadPool(3);
        try {
            final List<Future<?>> futures = new ArrayList<>();
            for (int i = 0; i < 3; i++) {
                futures.add(pool.submit(() -> {
                    started.countDown();
                    final ByteBudgetGate.Permit permit = gate.acquireInterruptibly(unit, phase);
                    try {
                        maxActive.accumulateAndGet(active.incrementAndGet(), Math::max);
                        admitted.countDown();
                        assertTrue(releaseWorkers.await(AWAIT_SECONDS, TimeUnit.SECONDS));
                    } finally {
                        active.decrementAndGet();
                        permit.release();
                    }
                    return null;
                }));
            }

            assertTrue(started.await(AWAIT_SECONDS, TimeUnit.SECONDS));
            assertFalse(admitted.await(100L, TimeUnit.MILLISECONDS));
            assertEquals(unit, gate.inFlightBytes());

            phase.promoteToFull();
            // Second promotion call is a safe no-op.
            phase.promoteToFull();

            assertTrue(admitted.await(AWAIT_SECONDS, TimeUnit.SECONDS));
            assertEquals(3, maxActive.get());
            assertEquals(unit * 4L, gate.inFlightBytes());
            assertEquals(unit * 4L, gate.peakInFlightBytes());

            releaseWorkers.countDown();
            for (final Future<?> future : futures) {
                future.get(AWAIT_SECONDS, TimeUnit.SECONDS);
            }
        } finally {
            releaseWorkers.countDown();
            initial.release();
            pool.shutdownNow();
        }
        assertEquals(0L, gate.inFlightBytes());
    }

    @Test
    void oversizedWaiterBlocksNormalRequestsAndWakesThemWhenInterrupted() throws Exception {
        final long limit = 100L;
        final ByteBudgetGate gate = new ByteBudgetGate(limit, 2L);
        final ByteBudgetGate.Permit holder = gate.acquireInterruptibly(40L);
        final ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            final CountDownLatch oversizedStarting = new CountDownLatch(1);
            final CountDownLatch oversizedExited = new CountDownLatch(1);
            final Future<?> oversizedFuture = pool.submit(() -> {
                oversizedStarting.countDown();
                try {
                    assertThrows(InterruptedException.class, () -> gate.acquireInterruptibly(150L));
                } finally {
                    oversizedExited.countDown();
                }
            });
            assertTrue(oversizedStarting.await(AWAIT_SECONDS, TimeUnit.SECONDS));

            // Wait briefly until oversized waiter is queued, then submit a normal request that fits
            // in remaining budget (40 + 30 <= 100) but must yield while fullExclusiveWaiters > 0.
            final CountDownLatch normalStarting = new CountDownLatch(1);
            final CountDownLatch normalAdmitted = new CountDownLatch(1);
            final Future<?> normalFuture = pool.submit(() -> {
                normalStarting.countDown();
                final ByteBudgetGate.Permit permit = gate.acquireInterruptibly(30L);
                try {
                    normalAdmitted.countDown();
                } finally {
                    permit.release();
                }
                return null;
            });
            assertTrue(normalStarting.await(AWAIT_SECONDS, TimeUnit.SECONDS));

            // Interrupt the oversized waiter: its finally block must decrement fullExclusiveWaiters
            // and signalAll() so the waiting normal request proceeds immediately without holder releasing.
            oversizedFuture.cancel(true);
            assertTrue(oversizedExited.await(AWAIT_SECONDS, TimeUnit.SECONDS));
            assertTrue(
                    normalAdmitted.await(AWAIT_SECONDS, TimeUnit.SECONDS),
                    "Normal waiter must be woken after oversized waiter is interrupted");
            normalFuture.get(AWAIT_SECONDS, TimeUnit.SECONDS);
            assertEquals(40L, gate.inFlightBytes());
        } finally {
            holder.release();
            pool.shutdownNow();
        }
        assertEquals(0L, gate.inFlightBytes());
    }

    @Test
    void acquireUninterruptiblyWaitsThroughInterruptAndPreservesInterruptFlag() throws Exception {
        final ByteBudgetGate gate = new ByteBudgetGate(100L, 50L, 2L);
        final ByteBudgetGate.BudgetPhase phase = gate.newSpeculativePhase();
        final ByteBudgetGate.Permit holder = gate.acquireInterruptibly(50L, phase);
        final ExecutorService pool = Executors.newSingleThreadExecutor();
        try {
            final CountDownLatch waiterStarted = new CountDownLatch(1);
            final CountDownLatch waiterAdmitted = new CountDownLatch(1);
            final CountDownLatch waiterReleased = new CountDownLatch(1);
            final AtomicBoolean interruptFlagPreserved = new AtomicBoolean(false);
            final Future<?> future = pool.submit(() -> {
                waiterStarted.countDown();
                final ByteBudgetGate.Permit permit = gate.acquireUninterruptibly(50L, phase);
                try {
                    interruptFlagPreserved.set(Thread.currentThread().isInterrupted());
                    waiterAdmitted.countDown();
                } finally {
                    Thread.interrupted();
                    permit.release();
                    waiterReleased.countDown();
                }
            });

            assertTrue(waiterStarted.await(AWAIT_SECONDS, TimeUnit.SECONDS));
            // Interrupt the worker while it is blocked in acquireUninterruptibly.
            future.cancel(true);
            assertFalse(waiterAdmitted.await(100L, TimeUnit.MILLISECONDS));

            // Releasing capacity lets the uninterruptible acquisition complete.
            holder.release();
            assertTrue(waiterAdmitted.await(AWAIT_SECONDS, TimeUnit.SECONDS));
            assertTrue(waiterReleased.await(AWAIT_SECONDS, TimeUnit.SECONDS));
            assertTrue(interruptFlagPreserved.get(), "Interrupt status must remain set after awaitUninterruptibly");
        } finally {
            holder.release();
            pool.shutdownNow();
        }
        assertEquals(0L, gate.inFlightBytes());
    }

    @Test
    void exclusiveDivisorToggleTracksSingleSlotOrDisablesExclusivity() throws Exception {
        // Divisor == 0 disables exclusive tracking even for oversized permits.
        final ByteBudgetGate nonExclusiveGate = new ByteBudgetGate(100L, 0L);
        final ByteBudgetGate.Permit largeDisabled = nonExclusiveGate.acquireInterruptibly(80L);
        assertFalse(largeDisabled.isExclusive());
        largeDisabled.release();
        final ByteBudgetGate.Permit oversizedDisabled = nonExclusiveGate.acquireInterruptibly(150L);
        assertFalse(oversizedDisabled.isExclusive());
        oversizedDisabled.release();
        assertEquals(150L, nonExclusiveGate.peakInFlightBytes());

        // Divisor == 2 grants at most one exclusive slot even across speculative -> full promotion.
        final ByteBudgetGate exclusiveGate = new ByteBudgetGate(400L, 200L, 2L);
        final ByteBudgetGate.BudgetPhase phase = exclusiveGate.newSpeculativePhase();

        final ByteBudgetGate.Permit first = exclusiveGate.acquireInterruptibly(101L, phase);
        assertTrue(first.isExclusive(), "bytes > speculativeLimit / 2 should claim exclusive slot");

        phase.promoteToFull();
        final ByteBudgetGate.Permit second = exclusiveGate.acquireInterruptibly(201L, phase);
        assertFalse(second.isExclusive(), "Only one exclusive permit may be in flight at a time");
        assertEquals(302L, exclusiveGate.inFlightBytes());
        assertEquals(302L, exclusiveGate.peakInFlightBytes());

        first.release();
        second.release();

        final ByteBudgetGate.Permit third = exclusiveGate.acquireInterruptibly(201L);
        assertTrue(third.isExclusive(), "Exclusive slot must be reusable after prior exclusive permit releases");
        third.release();
        assertEquals(0L, exclusiveGate.inFlightBytes());
    }

    @Test
    void noopAndIdempotentReleaseDoNotUnderflowOrDoubleRelease() throws Exception {
        final ByteBudgetGate gate = new ByteBudgetGate(100L, 2L);

        final ByteBudgetGate.Permit zero = gate.acquireInterruptibly(0L);
        final ByteBudgetGate.Permit negative = gate.acquireUninterruptibly(-42L, null);
        assertSame(ByteBudgetGate.Permit.NOOP, zero);
        assertSame(ByteBudgetGate.Permit.NOOP, negative);
        assertFalse(zero.isExclusive());
        zero.release();
        negative.release();
        assertEquals(0L, gate.inFlightBytes());

        final ByteBudgetGate.Permit large = gate.acquireInterruptibly(60L);
        final ByteBudgetGate.Permit small = gate.acquireInterruptibly(40L);
        assertTrue(large.isExclusive());
        assertFalse(small.isExclusive());
        assertEquals(100L, gate.inFlightBytes());
        assertEquals(100L, gate.peakInFlightBytes());

        small.release();
        small.release();
        assertEquals(60L, gate.inFlightBytes());

        large.release();
        large.release();
        assertEquals(0L, gate.inFlightBytes());
        assertEquals(100L, gate.peakInFlightBytes());
    }
}
