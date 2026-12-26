package dev.turboism.adapter.cubism.editor.history;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

final class BoundedUndoBridgeQueueTest {

    private enum TestOp {
        ADD,
        UNDO,
        REDO
    }

    private static TestOp parseOp(final String token) {
        return switch (token) {
            case "add" -> TestOp.ADD;
            case "undo" -> TestOp.UNDO;
            case "redo" -> TestOp.REDO;
            default -> null;
        };
    }

    @AfterEach
    void resetBridges() {
        NativeUndoManagerBridge.reset();
        SwingUndoBridge.reset();
    }

    @Test
    void validatesPositiveCapacityBounds() {
        assertThrows(IllegalArgumentException.class, () -> new BoundedUndoBridgeQueue<TestOp>(0, 1));
        assertThrows(IllegalArgumentException.class, () -> new BoundedUndoBridgeQueue<TestOp>(-1, 1));
        assertThrows(IllegalArgumentException.class, () -> new BoundedUndoBridgeQueue<TestOp>(1, 0));
        assertThrows(IllegalArgumentException.class, () -> new BoundedUndoBridgeQueue<TestOp>(1, -1));
    }

    @Test
    void concurrentSlotReservationRespectsMaxPendingAndExactOverflowAccounting() throws Exception {
        final int maxPending = 32;
        final int threadCount = 8;
        final int perThreadAttempts = 50;
        final int totalAttempts = threadCount * perThreadAttempts;

        final BoundedUndoBridgeQueue<TestOp> queue = new BoundedUndoBridgeQueue<>(maxPending, maxPending);
        final AtomicInteger drainRequests = new AtomicInteger();
        queue.bind(drainRequests::incrementAndGet);

        final Object manager = new Object();
        final CountDownLatch ready = new CountDownLatch(threadCount);
        final CountDownLatch start = new CountDownLatch(1);
        final ExecutorService pool = Executors.newFixedThreadPool(threadCount);
        try {
            final List<Future<?>> futures = new ArrayList<>(threadCount);
            for (int t = 0; t < threadCount; t++) {
                futures.add(pool.submit(() -> {
                    ready.countDown();
                    try {
                        assertTrue(start.await(5, TimeUnit.SECONDS));
                    } catch (InterruptedException interrupted) {
                        Thread.currentThread().interrupt();
                        throw new AssertionError(interrupted);
                    }
                    for (int i = 0; i < perThreadAttempts; i++) {
                        queue.accept(manager, "undo", TestOp.ADD, BoundedUndoBridgeQueueTest::parseOp);
                    }
                }));
            }
            assertTrue(ready.await(5, TimeUnit.SECONDS));
            start.countDown();
            for (final Future<?> future : futures) {
                future.get(10, TimeUnit.SECONDS);
            }
        } finally {
            pool.shutdownNow();
        }

        assertEquals(totalAttempts, queue.notificationCount());
        assertEquals(maxPending, queue.pendingCount());
        assertEquals(totalAttempts - maxPending, queue.overflowCount());
        assertEquals(maxPending, drainRequests.get());
        assertEquals(0L, queue.failureCount());

        final AtomicInteger delivered = new AtomicInteger();
        final int drained = queue.drain((m, op, edit) -> {
            assertSame(manager, m);
            assertEquals(TestOp.UNDO, op);
            assertTrue(edit.isEmpty());
            delivered.incrementAndGet();
        });
        assertEquals(maxPending, drained);
        assertEquals(maxPending, delivered.get());
        assertEquals(maxPending, queue.drainedCount());
        assertEquals(0, queue.pendingCount());
        assertFalse(queue.hasPending());
    }

    @Test
    void expiredWeakReferencesAreSkippedAndCountedWhileExpiredEditBecomesEmptyOptional() {
        final BoundedUndoBridgeQueue<TestOp> queue = new BoundedUndoBridgeQueue<>(8, 8);
        final Object liveManager = new Object();
        final WeakReference<Object> expiredManagerRef = new WeakReference<>(new Object());
        final WeakReference<Object> expiredEditRef = new WeakReference<>(new Object());
        final Object liveEdit = new Object();

        queue.enqueueWeakForTest(expiredManagerRef, TestOp.UNDO, null);
        queue.enqueueWeakForTest(new WeakReference<>(liveManager), TestOp.ADD, expiredEditRef);
        queue.enqueueWeakForTest(new WeakReference<>(liveManager), TestOp.ADD, new WeakReference<>(liveEdit));

        expiredManagerRef.clear();
        expiredEditRef.clear();
        assertEquals(3, queue.pendingCount());

        final List<Optional<Object>> edits = new ArrayList<>();
        final int drained = queue.drain((manager, op, edit) -> {
            assertSame(liveManager, manager);
            assertEquals(TestOp.ADD, op);
            edits.add(edit);
        });

        assertEquals(2, drained);
        assertEquals(2L, queue.drainedCount());
        assertEquals(1L, queue.expiredCount());
        assertEquals(0, queue.pendingCount());
        assertFalse(queue.hasPending());
        assertEquals(List.of(Optional.empty(), Optional.of(liveEdit)), edits);
    }

    @Test
    void nonFatalExceptionsAreIsolatedAndCountedWithoutEscaping() {
        final BoundedUndoBridgeQueue<TestOp> queue = new BoundedUndoBridgeQueue<>(8, 8);
        final Object manager = new Object();

        // Non-fatal failure in drainRequest.run() still keeps the enqueued event
        queue.bind(() -> {
            throw new IllegalStateException("scheduler failed");
        });
        queue.accept(manager, "undo", TestOp.ADD, BoundedUndoBridgeQueueTest::parseOp);
        assertEquals(1, queue.pendingCount());
        assertEquals(1L, queue.failureCount());

        // Non-fatal failure in operationParser does not enqueue
        queue.bind(() -> {});
        queue.accept(manager, "boom", TestOp.ADD, token -> {
            throw new IllegalArgumentException("bad parser");
        });
        assertEquals(1, queue.pendingCount());
        assertEquals(2L, queue.failureCount());

        // Unknown token returning null increments failures without enqueuing
        queue.accept(manager, "unknown", TestOp.ADD, BoundedUndoBridgeQueueTest::parseOp);
        assertEquals(1, queue.pendingCount());
        assertEquals(3L, queue.failureCount());

        // Non-fatal failure in skipPredicate does not enqueue
        queue.accept(
                manager,
                "redo",
                candidate -> {
                    throw new RuntimeException("predicate failed");
                },
                TestOp.ADD,
                BoundedUndoBridgeQueueTest::parseOp);
        assertEquals(1, queue.pendingCount());
        assertEquals(4L, queue.failureCount());

        // Enqueue a second valid event, then throw from the drain sink on the first event
        queue.accept(manager, "redo", TestOp.ADD, BoundedUndoBridgeQueueTest::parseOp);
        assertEquals(2, queue.pendingCount());

        final List<TestOp> seen = new ArrayList<>();
        final int drained = queue.drain((m, op, edit) -> {
            seen.add(op);
            if (op == TestOp.UNDO) {
                throw new IllegalStateException("sink failed");
            }
        });
        assertEquals(2, drained);
        assertEquals(List.of(TestOp.UNDO, TestOp.REDO), seen);
        assertEquals(5L, queue.failureCount());
        assertEquals(0, queue.pendingCount());
    }

    @Test
    void fatalErrorsAreRethrownFromSchedulerParserSkipPredicateAndDrainSink() {
        final BoundedUndoBridgeQueue<TestOp> queue = new BoundedUndoBridgeQueue<>(8, 8);
        final Object manager = new Object();

        // 1. Fatal error in drainRequest.run()
        queue.bind(() -> {
            throw new OutOfMemoryError("fatal scheduler");
        });
        assertThrows(
                OutOfMemoryError.class,
                () -> queue.accept(manager, "undo", TestOp.ADD, BoundedUndoBridgeQueueTest::parseOp));
        assertEquals(0L, queue.failureCount());

        // 2. Fatal error in operationParser
        queue.reset();
        queue.bind(() -> {});
        assertThrows(
                StackOverflowError.class,
                () -> queue.accept(manager, "undo", TestOp.ADD, token -> {
                    throw new StackOverflowError("fatal parser");
                }));
        assertEquals(0, queue.pendingCount());
        assertEquals(0L, queue.failureCount());

        // 3. Fatal error in skipPredicate
        assertThrows(
                OutOfMemoryError.class,
                () -> queue.accept(
                        manager,
                        "undo",
                        candidate -> {
                            throw new OutOfMemoryError("fatal predicate");
                        },
                        TestOp.ADD,
                        BoundedUndoBridgeQueueTest::parseOp));
        assertEquals(0, queue.pendingCount());
        assertEquals(0L, queue.failureCount());

        // 4. Fatal error in drain sink
        queue.accept(manager, "undo", TestOp.ADD, BoundedUndoBridgeQueueTest::parseOp);
        assertThrows(
                OutOfMemoryError.class,
                () -> queue.drain((m, op, edit) -> {
                    throw new OutOfMemoryError("fatal sink");
                }));
        assertEquals(0L, queue.failureCount());
    }

    @Test
    void lifecycleUnboundCloseResetAndMaxDrainBatchCapBehaveAsExpected() {
        final BoundedUndoBridgeQueue<TestOp> queue = new BoundedUndoBridgeQueue<>(5, 2);
        final Object manager = new Object();

        // Unbound increments unboundCount
        queue.accept(manager, "undo", TestOp.ADD, BoundedUndoBridgeQueueTest::parseOp);
        assertEquals(1L, queue.notificationCount());
        assertEquals(1L, queue.unboundCount());
        assertEquals(0, queue.pendingCount());

        // Null manager increments notifications only
        queue.accept(null, "undo", TestOp.ADD, BoundedUndoBridgeQueueTest::parseOp);
        assertEquals(2L, queue.notificationCount());
        assertEquals(1L, queue.unboundCount());

        // Batch draining respects maxDrain = 2
        queue.bind(() -> {});
        queue.accept(manager, "undo", TestOp.ADD, BoundedUndoBridgeQueueTest::parseOp);
        queue.accept(manager, "redo", TestOp.ADD, BoundedUndoBridgeQueueTest::parseOp);
        queue.accept(manager, "add", TestOp.ADD, BoundedUndoBridgeQueueTest::parseOp);
        assertEquals(3, queue.pendingCount());

        final List<TestOp> drainedOps = new ArrayList<>();
        assertEquals(2, queue.drain((m, op, edit) -> drainedOps.add(op)));
        assertEquals(1, queue.pendingCount());
        assertTrue(queue.hasPending());
        assertEquals(1, queue.drain((m, op, edit) -> drainedOps.add(op)));
        assertEquals(0, queue.pendingCount());
        assertFalse(queue.hasPending());
        assertEquals(List.of(TestOp.UNDO, TestOp.REDO, TestOp.ADD), drainedOps);

        // Close drops pending events and ignores subsequent notifications
        queue.accept(manager, "undo", TestOp.ADD, BoundedUndoBridgeQueueTest::parseOp);
        assertEquals(1, queue.pendingCount());
        queue.close();
        assertEquals(0, queue.pendingCount());
        assertFalse(queue.hasPending());
        final long unboundBefore = queue.unboundCount();
        queue.accept(manager, "redo", TestOp.ADD, BoundedUndoBridgeQueueTest::parseOp);
        assertEquals(0, queue.pendingCount());
        assertEquals(unboundBefore, queue.unboundCount());

        // Reset restores clean reusable state
        queue.reset();
        assertEquals(0L, queue.notificationCount());
        assertEquals(0L, queue.drainedCount());
        assertEquals(0L, queue.unboundCount());
        assertEquals(0L, queue.overflowCount());
        assertEquals(0L, queue.expiredCount());
        assertEquals(0L, queue.failureCount());
        queue.bind(() -> {});
        queue.accept(manager, "undo", TestOp.ADD, BoundedUndoBridgeQueueTest::parseOp);
        assertEquals(1, queue.pendingCount());
    }

    @Test
    void nativeAndSwingBridgesKeepIsolatedQueueStateAndIncrementNotificationsBeforePrimarySkip() {
        final Object primary = new Object();
        final Object swingManager = new Object();

        NativeUndoManagerBridge.bind(() -> {});
        NativeUndoManagerBridge.setPrimaryManager(primary);
        assertFalse(NativeUndoManagerBridge.ingress().test(primary, NativeUndoManagerBridge.OP_UNDO));

        assertEquals(1L, NativeUndoManagerBridge.notificationCount());
        assertEquals(1L, NativeUndoManagerBridge.primarySkippedCount());
        assertEquals(0, NativeUndoManagerBridge.pendingCount());

        // Swing bridge remains completely unaffected
        assertEquals(0L, SwingUndoBridge.notificationCount());
        assertEquals(0L, SwingUndoBridge.unboundCount());
        assertEquals(0, SwingUndoBridge.pendingCount());

        SwingUndoBridge.ingress().accept(swingManager, SwingUndoBridge.OP_UNDO);
        assertEquals(1L, SwingUndoBridge.notificationCount());
        assertEquals(1L, SwingUndoBridge.unboundCount());
        assertEquals(1L, NativeUndoManagerBridge.notificationCount());
    }

    @Test
    void decideSupportsVetoShortCircuitNonFatalVetoFailureAndFatalVetoRethrow() {
        final BoundedUndoBridgeQueue<TestOp> queue = new BoundedUndoBridgeQueue<>(8, 8);
        final Object manager = new Object();
        queue.bind(() -> {});

        // Veto returning true short-circuits before skipPredicate and enqueue
        final AtomicInteger skipCalls = new AtomicInteger();
        assertTrue(queue.decide(
                manager,
                "undo",
                op -> op == TestOp.UNDO,
                candidate -> {
                    skipCalls.incrementAndGet();
                    return true;
                },
                TestOp.ADD,
                BoundedUndoBridgeQueueTest::parseOp));
        assertEquals(0, skipCalls.get());
        assertEquals(0, queue.pendingCount());
        assertEquals(1L, queue.notificationCount());
        assertEquals(0L, queue.failureCount());

        // Non-fatal failure in vetoPredicate increments failures and still enqueues observation
        assertFalse(queue.decide(
                manager,
                "redo",
                op -> {
                    throw new IllegalStateException("veto failed");
                },
                null,
                TestOp.ADD,
                BoundedUndoBridgeQueueTest::parseOp));
        assertEquals(1, queue.pendingCount());
        assertEquals(1L, queue.failureCount());

        // Fatal error in vetoPredicate is rethrown without incrementing failures
        assertThrows(
                OutOfMemoryError.class,
                () -> queue.decide(
                        manager,
                        "undo",
                        op -> {
                            throw new OutOfMemoryError("fatal veto");
                        },
                        null,
                        TestOp.ADD,
                        BoundedUndoBridgeQueueTest::parseOp));
        assertEquals(1, queue.pendingCount());
        assertEquals(1L, queue.failureCount());
    }
}
