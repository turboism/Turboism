package dev.turboism.adapter.cubism.optimization.warpdeform;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicIntegerArray;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

/**
 * Concurrency regression tests for {@link SubtreeParallelExecutor} DAG failure handling.
 */
@Timeout(value = 10, unit = TimeUnit.SECONDS)
final class SubtreeParallelExecutorTest {

    @Test
    void parentFailureOnEdtAbortsDescendantsAndMeshesAndAllowsSubsequentHealthyFrames() {
        // Tree: 0 -> {1, 2}, 1 -> {3}, 2 -> {4} (5 dirty deformers >= MIN_PARALLEL_DEFORMERS).
        final int[] dirtyDefIndices = {0, 1, 2, 3, 4};
        final boolean[] dirtyDefFlags = {true, true, true, true, true};
        final int[][] children = {{1, 2}, {3}, {4}, {}, {}};
        final int[] parents = {-1, 0, 0, 1, 2};
        final int dirtyMeshCount = 24;

        final RuntimeException expected = new IllegalStateException("root failure on EDT");
        final AtomicInteger descendantRuns = new AtomicInteger();
        final AtomicInteger meshRuns = new AtomicInteger();

        try (SubtreeParallelExecutor executor = new SubtreeParallelExecutor()) {
            final RuntimeException thrown = assertThrows(
                    RuntimeException.class,
                    () -> executor.executeDagAndMeshes(
                            dirtyDefIndices,
                            dirtyDefFlags,
                            children,
                            parents,
                            defIdx -> {
                                if (defIdx == 0) {
                                    throw expected;
                                }
                                descendantRuns.incrementAndGet();
                            },
                            dirtyMeshCount,
                            meshIdx -> meshRuns.incrementAndGet()));
            assertSame(expected, thrown);
            assertEquals(0, descendantRuns.get());
            assertEquals(0, meshRuns.get());

            assertHealthyFramesComplete(executor, dirtyDefIndices, dirtyDefFlags, children, parents, dirtyMeshCount);
        }
    }

    @Test
    void parentFailureOnWorkerThreadAbortsSlotAndUnblocksEdt() {
        // Two roots with dirty descendants: 0 -> {2, 3}, 1 -> {4, 5}.
        // Root 0 runs on the calling thread (localRoot); root 1 is seeded into the queue for a worker.
        final int[] dirtyDefIndices = {0, 1, 2, 3, 4, 5};
        final boolean[] dirtyDefFlags = {true, true, true, true, true, true};
        final int[][] children = {{2, 3}, {4, 5}, {}, {}, {}, {}};
        final int[] parents = {-1, -1, 0, 0, 1, 1};
        final int dirtyMeshCount = 24;

        final Thread callerThread = Thread.currentThread();
        final RuntimeException expected = new IllegalStateException("root failure on worker");
        final CountDownLatch workerStarted = new CountDownLatch(1);
        final AtomicBoolean threwOnWorker = new AtomicBoolean();
        final AtomicInteger meshRuns = new AtomicInteger();

        try (SubtreeParallelExecutor executor = new SubtreeParallelExecutor()) {
            final RuntimeException thrown = assertThrows(
                    RuntimeException.class,
                    () -> executor.executeDagAndMeshes(
                            dirtyDefIndices,
                            dirtyDefFlags,
                            children,
                            parents,
                            defIdx -> {
                                if (defIdx == 0) {
                                    awaitQuietly(workerStarted);
                                } else if (defIdx == 1) {
                                    threwOnWorker.set(Thread.currentThread() != callerThread);
                                    workerStarted.countDown();
                                    throw expected;
                                }
                            },
                            dirtyMeshCount,
                            meshIdx -> meshRuns.incrementAndGet()));
            assertSame(expected, thrown);
            assertTrue(threwOnWorker.get(), "Expected root 1 failure to execute on a worker thread");
            assertEquals(0, meshRuns.get());

            assertHealthyFramesComplete(executor, dirtyDefIndices, dirtyDefFlags, children, parents, dirtyMeshCount);
        }
    }

    @Test
    void edtFailureDrainsInFlightWorkersBeforeRethrowing() {
        // Two roots with dirty descendants: 0 -> {2, 3}, 1 -> {4, 5}.
        final int[] dirtyDefIndices = {0, 1, 2, 3, 4, 5};
        final boolean[] dirtyDefFlags = {true, true, true, true, true, true};
        final int[][] children = {{2, 3}, {4, 5}, {}, {}, {}, {}};
        final int[] parents = {-1, -1, 0, 0, 1, 1};
        final int dirtyMeshCount = 20;

        final RuntimeException expected = new IllegalStateException("EDT failure while worker active");
        final CountDownLatch workerInFlight = new CountDownLatch(1);
        final AtomicBoolean workerFinished = new AtomicBoolean();
        final AtomicInteger meshRuns = new AtomicInteger();

        try (SubtreeParallelExecutor executor = new SubtreeParallelExecutor()) {
            final RuntimeException thrown = assertThrows(
                    RuntimeException.class,
                    () -> executor.executeDagAndMeshes(
                            dirtyDefIndices,
                            dirtyDefFlags,
                            children,
                            parents,
                            defIdx -> {
                                if (defIdx == 0) {
                                    awaitQuietly(workerInFlight);
                                    throw expected;
                                }
                                if (defIdx == 1) {
                                    workerInFlight.countDown();
                                    sleepQuietly(50L);
                                    workerFinished.set(true);
                                }
                            },
                            dirtyMeshCount,
                            meshIdx -> meshRuns.incrementAndGet()));
            assertSame(expected, thrown);
            assertTrue(workerFinished.get(), "In-flight worker must finish before executeDagAndMeshes rethrows");
            assertEquals(0, meshRuns.get());

            assertHealthyFramesComplete(executor, dirtyDefIndices, dirtyDefFlags, children, parents, dirtyMeshCount);
        }
    }

    @Test
    void fatalErrorOnWorkerThreadUnblocksEdtAndRethrowsFatalError() {
        // Two roots with dirty descendants: 0 -> {2, 3}, 1 -> {4, 5}.
        final int[] dirtyDefIndices = {0, 1, 2, 3, 4, 5};
        final boolean[] dirtyDefFlags = {true, true, true, true, true, true};
        final int[][] children = {{2, 3}, {4, 5}, {}, {}, {}, {}};
        final int[] parents = {-1, -1, 0, 0, 1, 1};
        final int dirtyMeshCount = 20;

        final InternalError expected = new InternalError("simulated fatal worker error");
        final CountDownLatch workerStarted = new CountDownLatch(1);
        final AtomicInteger meshRuns = new AtomicInteger();

        try (SubtreeParallelExecutor executor = new SubtreeParallelExecutor()) {
            final InternalError thrown = assertThrows(
                    InternalError.class,
                    () -> executor.executeDagAndMeshes(
                            dirtyDefIndices,
                            dirtyDefFlags,
                            children,
                            parents,
                            defIdx -> {
                                if (defIdx == 0) {
                                    awaitQuietly(workerStarted);
                                } else if (defIdx == 1) {
                                    workerStarted.countDown();
                                    throw expected;
                                }
                            },
                            dirtyMeshCount,
                            meshIdx -> meshRuns.incrementAndGet()));
            assertSame(expected, thrown);
            assertEquals(0, meshRuns.get());
        }
    }

    private static void assertHealthyFramesComplete(
            final SubtreeParallelExecutor executor,
            final int[] dirtyDefIndices,
            final boolean[] dirtyDefFlags,
            final int[][] children,
            final int[] parents,
            final int dirtyMeshCount) {
        // Run 6 frames to wrap the 4-slot ring buffer and verify clean slot/queue reuse.
        for (int frame = 0; frame < 6; frame++) {
            final AtomicIntegerArray defRuns = new AtomicIntegerArray(dirtyDefFlags.length);
            final AtomicIntegerArray meshRuns = new AtomicIntegerArray(dirtyMeshCount);
            executor.executeDagAndMeshes(
                    dirtyDefIndices,
                    dirtyDefFlags,
                    children,
                    parents,
                    defIdx -> {
                        final int parent = parents[defIdx];
                        if (parent >= 0 && dirtyDefFlags[parent]) {
                            assertEquals(1, defRuns.get(parent), "Parent must complete before child " + defIdx);
                        }
                        defRuns.incrementAndGet(defIdx);
                    },
                    dirtyMeshCount,
                    meshRuns::incrementAndGet);
            for (final int defIdx : dirtyDefIndices) {
                assertEquals(1, defRuns.get(defIdx), "Deformer " + defIdx + " should run exactly once");
            }
            for (int m = 0; m < dirtyMeshCount; m++) {
                assertEquals(1, meshRuns.get(m), "Mesh " + m + " should run exactly once");
            }
        }
    }

    private static void awaitQuietly(final CountDownLatch latch) {
        try {
            assertTrue(latch.await(5, TimeUnit.SECONDS), "Timed out waiting for worker thread");
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new AssertionError("Interrupted while waiting for worker thread", interrupted);
        }
    }

    private static void sleepQuietly(final long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }
}
