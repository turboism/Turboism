package dev.turboism.core.event;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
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
 * Verifies {@link DeferredSemanticLifecycleScope} cross-thread snapshot capture/restore,
 * nested scope preservation, empty-snapshot isolation, and atomic at-most-once claiming.
 */
final class DeferredSemanticLifecycleScopeTest {

    @Test
    void captureAndRunWithSnapshotPropagatesAcrossThreadsAndClaimsOnce() throws Exception {
        final AtomicInteger runnerCalls = new AtomicInteger();
        final AtomicBoolean confirmedOutcome = new AtomicBoolean(false);
        final ExecutorService executor = Executors.newSingleThreadExecutor();
        try {
            final String result = DeferredSemanticLifecycleScope.withDeferredSemantic(
                    outcome -> {
                        runnerCalls.incrementAndGet();
                        confirmedOutcome.set(outcome.getAsBoolean());
                    },
                    () -> {
                        final DeferredSemanticLifecycleScope.Snapshot snapshot =
                                DeferredSemanticLifecycleScope.capture();
                        try {
                            return executor.submit(() ->
                                            DeferredSemanticLifecycleScope.callWithSnapshot(snapshot, () -> {
                                                final String first = DeferredSemanticLifecycleScope.enterIfPresent(
                                                        () -> "admitted", "admitted"::equals);
                                                final String second = DeferredSemanticLifecycleScope.enterIfPresent(
                                                        () -> "already-claimed", ignored -> false);
                                                return first + ":" + second;
                                            }))
                                    .get(5, TimeUnit.SECONDS);
                        } catch (Exception failure) {
                            throw new RuntimeException(failure);
                        }
                    });
            assertEquals("admitted:already-claimed", result);
            assertEquals(1, runnerCalls.get(), "Deferred scope must be claimed at most once");
            assertTrue(confirmedOutcome.get());
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void concurrentClaimsAcrossThreadsInvokeRunnerExactlyOnce() throws Exception {
        final int workerCount = 6;
        final ExecutorService pool = Executors.newFixedThreadPool(workerCount);
        try {
            final AtomicInteger runnerCalls = new AtomicInteger();
            final CountDownLatch ready = new CountDownLatch(workerCount);
            final CountDownLatch go = new CountDownLatch(1);

            DeferredSemanticLifecycleScope.withDeferredSemantic(
                    outcome -> {
                        runnerCalls.incrementAndGet();
                        outcome.getAsBoolean();
                    },
                    () -> {
                        final DeferredSemanticLifecycleScope.Snapshot snapshot =
                                DeferredSemanticLifecycleScope.capture();
                        final List<Future<Integer>> futures = new ArrayList<>();
                        for (int i = 0; i < workerCount; i++) {
                            final int id = i;
                            futures.add(pool.submit(() -> {
                                ready.countDown();
                                assertTrue(go.await(5, TimeUnit.SECONDS));
                                return DeferredSemanticLifecycleScope.runWithSnapshot(
                                        snapshot,
                                        () -> DeferredSemanticLifecycleScope.enterIfPresent(() -> id, value -> true));
                            }));
                        }
                        try {
                            assertTrue(ready.await(5, TimeUnit.SECONDS));
                            go.countDown();
                            for (int i = 0; i < workerCount; i++) {
                                assertEquals(i, futures.get(i).get(5, TimeUnit.SECONDS));
                            }
                        } catch (Exception failure) {
                            throw new RuntimeException(failure);
                        }
                        return null;
                    });

            assertEquals(1, runnerCalls.get(), "AtomicBoolean claim must allow exactly one thread to claim the scope");
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void runWithSnapshotRestoresExistingThreadScopeEvenOnException() {
        final AtomicInteger outerCalls = new AtomicInteger();
        final AtomicInteger innerCalls = new AtomicInteger();

        DeferredSemanticLifecycleScope.withDeferredSemantic(
                outcome -> {
                    outerCalls.incrementAndGet();
                    outcome.getAsBoolean();
                },
                () -> {
                    final DeferredSemanticLifecycleScope.Snapshot empty =
                            DeferredSemanticLifecycleScope.emptySnapshot();
                    // Empty snapshot isolates from outer scope without claiming it.
                    DeferredSemanticLifecycleScope.runWithSnapshot(
                            empty, () -> DeferredSemanticLifecycleScope.enterConfirmedIfPresent(() -> {}));
                    assertEquals(0, outerCalls.get(), "Empty snapshot must isolate from active outer scope");

                    // Installing another snapshot that throws must still restore outer scope.
                    final DeferredSemanticLifecycleScope.Snapshot innerSnapshot =
                            DeferredSemanticLifecycleScope.withDeferredSemantic(
                                    outcome -> {
                                        innerCalls.incrementAndGet();
                                        outcome.getAsBoolean();
                                    },
                                    DeferredSemanticLifecycleScope::capture);
                    assertThrows(
                            IllegalStateException.class,
                            () -> DeferredSemanticLifecycleScope.runWithSnapshot(innerSnapshot, () -> {
                                DeferredSemanticLifecycleScope.enterConfirmedIfPresent(() -> {});
                                throw new IllegalStateException("inner boom");
                            }));
                    assertEquals(1, innerCalls.get());
                    assertEquals(0, outerCalls.get());

                    // Outer scope must remain intact and claimable after inner snapshot exits.
                    DeferredSemanticLifecycleScope.enterConfirmedIfPresent(() -> {});
                    assertEquals(1, outerCalls.get());
                    assertFalse(false);
                    return null;
                });
    }
}
