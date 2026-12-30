package dev.turboism.core.event;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.ui.host.EdtDispatch;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import javax.swing.SwingUtilities;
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

    @Test
    void withDeferredSemanticAsyncClaimsOnceOnAdmissionAndSkipsRunnerWhenVetoed() {
        final AtomicInteger runnerCalls = new AtomicInteger();
        final AtomicBoolean confirmedResult = new AtomicBoolean(false);
        final DeferredSemanticLifecycleScope.AsyncConfirmedRunner runner =
                new DeferredSemanticLifecycleScope.AsyncConfirmedRunner() {
                    @Override
                    public <T> java.util.concurrent.CompletionStage<T> run(
                            final java.util.function.Supplier<? extends java.util.concurrent.CompletionStage<T>>
                                    admittedInvocation,
                            final java.util.function.Predicate<T> confirmedPredicate) {
                        runnerCalls.incrementAndGet();
                        return admittedInvocation.get().whenComplete((value, err) -> {
                            if (err == null) {
                                confirmedResult.set(confirmedPredicate.test(value));
                            }
                        });
                    }
                };

        // Vetoed: throws before calling enterAsyncIfPresent -> zero runner invocations.
        assertThrows(
                IllegalStateException.class,
                () -> DeferredSemanticLifecycleScope.withDeferredSemanticAsync(runner, () -> {
                    throw new IllegalStateException("vetoed");
                }));
        assertEquals(0, runnerCalls.get(), "Vetoed async invocation must never invoke async runner");

        // Admitted: claims once; a second nested enterAsyncIfPresent falls through directly.
        final String completed = DeferredSemanticLifecycleScope.withDeferredSemanticAsync(
                        runner,
                        () -> DeferredSemanticLifecycleScope.enterAsyncIfPresent(
                                () -> DeferredSemanticLifecycleScope.enterAsyncConfirmedIfPresent(
                                        () -> java.util.concurrent.CompletableFuture.completedFuture("ok")),
                                "ok"::equals))
                .toCompletableFuture()
                .join();
        assertEquals("ok", completed);
        assertEquals(1, runnerCalls.get(), "Async scope must be claimed at most once");
        assertTrue(confirmedResult.get());
    }

    @Test
    void syncAndAsyncDeferredScopesDoNotCrossClaim() {
        final AtomicInteger syncCalls = new AtomicInteger();
        final AtomicInteger asyncCalls = new AtomicInteger();
        final DeferredSemanticLifecycleScope.AsyncConfirmedRunner asyncRunner =
                new DeferredSemanticLifecycleScope.AsyncConfirmedRunner() {
                    @Override
                    public <T> java.util.concurrent.CompletionStage<T> run(
                            final java.util.function.Supplier<? extends java.util.concurrent.CompletionStage<T>>
                                    admittedInvocation,
                            final java.util.function.Predicate<T> confirmedPredicate) {
                        asyncCalls.incrementAndGet();
                        return admittedInvocation.get();
                    }
                };

        // Sync scope must not be claimed by enterAsyncIfPresent.
        final String fromSync = DeferredSemanticLifecycleScope.withDeferredSemantic(
                outcome -> {
                    syncCalls.incrementAndGet();
                    outcome.getAsBoolean();
                },
                () -> DeferredSemanticLifecycleScope.enterAsyncConfirmedIfPresent(
                                () -> java.util.concurrent.CompletableFuture.completedFuture("sync-bypass"))
                        .toCompletableFuture()
                        .join());
        assertEquals("sync-bypass", fromSync);
        assertEquals(0, syncCalls.get());

        // Async scope must not be claimed by enterIfPresent.
        final String fromAsync = DeferredSemanticLifecycleScope.withDeferredSemanticAsync(
                        asyncRunner,
                        () -> java.util.concurrent.CompletableFuture.completedFuture(
                                DeferredSemanticLifecycleScope.enterIfPresent(() -> "async-bypass", ignored -> true)))
                .toCompletableFuture()
                .join();
        assertEquals("async-bypass", fromAsync);
        assertEquals(0, asyncCalls.get());
    }

    @Test
    void isVetoGuardedHandlesNullPlainMarkerProxyAndConditionalWrappers() {
        assertFalse(DeferredSemanticLifecycleScope.isVetoGuarded(null));
        assertFalse(DeferredSemanticLifecycleScope.isVetoGuarded(new Object()));

        final DeferredSemanticLifecycleScope.VetoGuarded pureMarker =
                new DeferredSemanticLifecycleScope.VetoGuarded() {};
        assertTrue(DeferredSemanticLifecycleScope.isVetoGuarded(pureMarker));

        // JDK dynamic proxy implementing pure VetoGuarded with a null-returning handler must NOT throw NPE.
        final Object proxyMarker = java.lang.reflect.Proxy.newProxyInstance(
                DeferredSemanticLifecycleScopeTest.class.getClassLoader(),
                new Class<?>[] {DeferredSemanticLifecycleScope.VetoGuarded.class},
                (proxy, method, args) -> null);
        assertTrue(DeferredSemanticLifecycleScope.isVetoGuarded(proxyMarker));

        final DeferredSemanticLifecycleScope.ConditionalVetoGuarded wrappingGuarded =
                () -> DeferredSemanticLifecycleScope.isVetoGuarded(pureMarker);
        final DeferredSemanticLifecycleScope.ConditionalVetoGuarded wrappingPlain =
                () -> DeferredSemanticLifecycleScope.isVetoGuarded(new Object());
        final DeferredSemanticLifecycleScope.ConditionalVetoGuarded doubleWrappedPlain =
                () -> DeferredSemanticLifecycleScope.isVetoGuarded(wrappingPlain);

        assertTrue(DeferredSemanticLifecycleScope.isVetoGuarded(wrappingGuarded));
        assertFalse(DeferredSemanticLifecycleScope.isVetoGuarded(wrappingPlain));
        assertFalse(DeferredSemanticLifecycleScope.isVetoGuarded(doubleWrappedPlain));
    }

    @Test
    void stagedActivationAndVetoPropagateAcrossEdtDispatchWithZeroThreadLocalLeak() {
        assertFalse(SwingUtilities.isEventDispatchThread(), "Test must start on a non-EDT caller thread");

        final AtomicInteger activatorCalls = new AtomicInteger();
        final AtomicInteger runnerCalls = new AtomicInteger();
        final String opKey = "op.save";

        // 1. Veto recorded on EDT is visible on the calling thread and never activates Before.
        final AtomicBoolean callerObservedVeto = new AtomicBoolean(false);
        final AtomicBoolean callerObservedActiveOnVeto = new AtomicBoolean(true);
        DeferredSemanticLifecycleScope.withDeferredSemantic(
                outcome -> {
                    runnerCalls.incrementAndGet();
                    outcome.getAsBoolean();
                },
                activatorCalls::incrementAndGet,
                opKey,
                () -> {
                    final boolean edtSawVeto = EdtDispatch.call("test.edt.veto", () -> {
                        assertTrue(SwingUtilities.isEventDispatchThread());
                        assertFalse(DeferredSemanticLifecycleScope.wasVetoed());
                        DeferredSemanticLifecycleScope.recordVeto();
                        return DeferredSemanticLifecycleScope.wasVetoed();
                    });
                    assertTrue(edtSawVeto);
                    callerObservedVeto.set(DeferredSemanticLifecycleScope.wasVetoed());
                    callerObservedActiveOnVeto.set(DeferredSemanticLifecycleScope.isActivatedOperation(opKey));
                    return null;
                });
        assertTrue(callerObservedVeto.get(), "Caller thread must observe veto recorded on EDT");
        assertFalse(callerObservedActiveOnVeto.get(), "Vetoed scope must not report activated");
        assertEquals(0, activatorCalls.get());
        assertEquals(0, runnerCalls.get());

        // Zero ThreadLocal residual on caller thread and EDT.
        assertFalse(DeferredSemanticLifecycleScope.wasVetoed());
        assertFalse(DeferredSemanticLifecycleScope.isActivatedOperation(opKey));
        assertFalse(DeferredSemanticLifecycleScope.activateBeforeIfPresent());
        EdtDispatch.call("test.edt.clean.after.veto", () -> {
            assertFalse(DeferredSemanticLifecycleScope.wasVetoed());
            assertFalse(DeferredSemanticLifecycleScope.isActivatedOperation(opKey));
            assertFalse(DeferredSemanticLifecycleScope.activateBeforeIfPresent());
            return null;
        });

        // 2. Staged activation on EDT is idempotent, blocks enterIfPresent, and is visible on caller thread.
        final AtomicBoolean callerObservedActive = new AtomicBoolean(false);
        DeferredSemanticLifecycleScope.withDeferredSemantic(
                outcome -> {
                    runnerCalls.incrementAndGet();
                    outcome.getAsBoolean();
                },
                activatorCalls::incrementAndGet,
                opKey,
                () -> {
                    final boolean firstActivated = EdtDispatch.call("test.edt.activate", () -> {
                        assertTrue(SwingUtilities.isEventDispatchThread());
                        final boolean first = DeferredSemanticLifecycleScope.activateBeforeIfPresent();
                        final boolean second = DeferredSemanticLifecycleScope.activateBeforeIfPresent();
                        assertFalse(second, "Repeated activateBeforeIfPresent must be idempotent");
                        assertTrue(DeferredSemanticLifecycleScope.isActivatedOperation(opKey));
                        assertFalse(DeferredSemanticLifecycleScope.isActivatedOperation("op.other"));
                        final String passthrough =
                                DeferredSemanticLifecycleScope.enterIfPresent(() -> "direct", ignored -> true);
                        assertEquals("direct", passthrough);
                        return first;
                    });
                    assertTrue(firstActivated);
                    callerObservedActive.set(DeferredSemanticLifecycleScope.isActivatedOperation(opKey));
                    assertFalse(DeferredSemanticLifecycleScope.wasVetoed());
                    return null;
                });
        assertTrue(callerObservedActive.get(), "Caller thread must observe staged activation performed on EDT");
        assertEquals(1, activatorCalls.get());
        assertEquals(0, runnerCalls.get(), "Staged activation must prevent double-claiming via enterIfPresent");

        // Zero ThreadLocal residual on caller thread and EDT after normal exit.
        assertFalse(DeferredSemanticLifecycleScope.wasVetoed());
        assertFalse(DeferredSemanticLifecycleScope.isActivatedOperation(opKey));
        EdtDispatch.call("test.edt.clean.after.activate", () -> {
            assertFalse(DeferredSemanticLifecycleScope.wasVetoed());
            assertFalse(DeferredSemanticLifecycleScope.isActivatedOperation(opKey));
            assertFalse(DeferredSemanticLifecycleScope.activateBeforeIfPresent());
            return null;
        });
    }
}
