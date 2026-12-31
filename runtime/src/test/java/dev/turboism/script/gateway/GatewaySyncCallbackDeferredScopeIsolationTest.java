package dev.turboism.script.gateway;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.core.event.DeferredSemanticLifecycleScope;
import dev.turboism.sdk.plugin.DisposableScope;
import dev.turboism.test.plugin.FakePluginContext;
import dev.turboism.ui.host.EdtDispatch;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;

/**
 * Verifies that {@link GatewaySyncCallbackCoordinator} isolates {@link DeferredSemanticLifecycleScope}
 * with {@link DeferredSemanticLifecycleScope#emptySnapshot()} across inline RPCs, cross-EDT dispatch,
 * and worker-pumped RPCs via {@link GatewaySyncCallbackCoordinator.SyncCallbackTurn#executeOnOwnerThread},
 * restoring the outer scope unconditionally in {@code finally}.
 */
final class GatewaySyncCallbackDeferredScopeIsolationTest {

    private static final String OWNER_ID = "exec:gateway-deferred-scope-isolation-test";

    private static PythonSdkGatewaySession newSession(
            final DisposableScope scope, final PythonSdkGatewaySession.CallbackSender sender) {
        final ObjectHandleRegistry handles = new ObjectHandleRegistry();
        handles.openBucket(OWNER_ID, scope);
        return new PythonSdkGatewaySession(
                OWNER_ID,
                FakePluginContext.builder().build(),
                null,
                handles,
                GeneratedSdkDispatcher.INSTANCE,
                null,
                sender,
                Duration.ofSeconds(5));
    }

    @Test
    void inlineRpcIsolatesDeferredScopeOnCallerThreadAndAcrossEdtDispatch() throws Exception {
        assertFalse(SwingUtilities.isEventDispatchThread(), "Test must start on a non-EDT caller thread");

        final DisposableScope scope = new DisposableScope();
        final AtomicReference<DeferredSemanticLifecycleScope.Snapshot> inlineCallerSnapshot = new AtomicReference<>();
        final AtomicReference<DeferredSemanticLifecycleScope.Snapshot> inlineEdtSnapshot = new AtomicReference<>();
        final AtomicBoolean inlineCallerActivated = new AtomicBoolean(true);
        final AtomicBoolean inlineEdtActivated = new AtomicBoolean(true);
        final AtomicBoolean inlineCallerVetoed = new AtomicBoolean(true);
        final AtomicBoolean inlineEdtVetoed = new AtomicBoolean(true);
        final AtomicBoolean inlineRpcRan = new AtomicBoolean(false);

        final PythonSdkGatewaySession.CallbackSender sender = new PythonSdkGatewaySession.CallbackSender() {
            @Override
            public void sendAsyncCallback(
                    final int callbackId, final long rootContextHandleId, final List<Object> wireArgs) {
                throw new AssertionError("Expected synchronous callback dispatch");
            }

            @Override
            public CompletableFuture<Object> startSyncCallback(
                    final int callbackId,
                    final String methodName,
                    final long rootContextHandleId,
                    final List<Object> wireArgs,
                    final Duration timeout,
                    final PythonSdkGatewaySession.InlineRpcAcceptor inlineRpcAcceptor) {
                final CompletableFuture<Object> future = new CompletableFuture<>();
                final boolean accepted = inlineRpcAcceptor.offer(
                        () -> {
                            inlineRpcRan.set(true);
                            inlineCallerSnapshot.set(DeferredSemanticLifecycleScope.capture());
                            DeferredSemanticLifecycleScope.enterIfPresent(() -> "inline-write", ignored -> true);
                            DeferredSemanticLifecycleScope.enterConfirmedIfPresent(() -> {});
                            inlineCallerActivated.set(DeferredSemanticLifecycleScope.activateBeforeIfPresent());
                            DeferredSemanticLifecycleScope.recordVeto();
                            inlineCallerVetoed.set(DeferredSemanticLifecycleScope.wasVetoed());

                            EdtDispatch.call("test.inline.rpc.edt", () -> {
                                assertTrue(SwingUtilities.isEventDispatchThread());
                                inlineEdtSnapshot.set(DeferredSemanticLifecycleScope.capture());
                                DeferredSemanticLifecycleScope.enterIfPresent(() -> "edt-write", ignored -> true);
                                DeferredSemanticLifecycleScope.enterConfirmedIfPresent(() -> {});
                                inlineEdtActivated.set(DeferredSemanticLifecycleScope.activateBeforeIfPresent());
                                DeferredSemanticLifecycleScope.recordVeto();
                                inlineEdtVetoed.set(DeferredSemanticLifecycleScope.wasVetoed());
                                return null;
                            });
                            future.complete(callbackId == 1 ? "veto" : "admit");
                        },
                        () -> future.completeExceptionally(new IllegalStateException("turn closed early")));
                assertTrue(accepted, "Inline RPC must be accepted by active sync callback turn");
                return future;
            }
        };

        final PythonSdkGatewaySession session = newSession(scope, sender);
        try {
            final GatewaySyncCallbackCoordinator coordinator = session.components().syncCoordinator;

            // Case 1: Outer callback vetoes -> outer semantic runner and activator must execute 0 times.
            final AtomicInteger vetoCaseRunnerCalls = new AtomicInteger();
            final AtomicInteger vetoCaseActivatorCalls = new AtomicInteger();
            DeferredSemanticLifecycleScope.withDeferredSemantic(
                    outcome -> {
                        vetoCaseRunnerCalls.incrementAndGet();
                        outcome.getAsBoolean();
                    },
                    vetoCaseActivatorCalls::incrementAndGet,
                    "op.veto",
                    () -> {
                        final Object result =
                                coordinator.dispatchSyncCallback("BeforeVeto#accept", 1, "accept", null, List.of());
                        assertEquals("veto", result);
                        assertFalse(
                                DeferredSemanticLifecycleScope.wasVetoed(),
                                "Inline RPC recordVeto must not pollute outer deferred scope");
                        assertFalse(DeferredSemanticLifecycleScope.isActivatedOperation("op.veto"));
                        assertEquals(0, vetoCaseRunnerCalls.get());
                        assertEquals(0, vetoCaseActivatorCalls.get());
                        // Outer now records its own veto and aborts without entering semantic lifecycle.
                        DeferredSemanticLifecycleScope.recordVeto();
                        assertTrue(DeferredSemanticLifecycleScope.wasVetoed());
                        return null;
                    });
            assertTrue(inlineRpcRan.get());
            assertSame(DeferredSemanticLifecycleScope.emptySnapshot(), inlineCallerSnapshot.get());
            assertSame(DeferredSemanticLifecycleScope.emptySnapshot(), inlineEdtSnapshot.get());
            assertFalse(inlineCallerActivated.get());
            assertFalse(inlineEdtActivated.get());
            assertFalse(inlineCallerVetoed.get());
            assertFalse(inlineEdtVetoed.get());
            assertEquals(0, vetoCaseRunnerCalls.get(), "Vetoed outer operation must not trigger semantic runner");
            assertEquals(0, vetoCaseActivatorCalls.get(), "Vetoed outer operation must not trigger staged Before");

            // Case 2: Outer callback admits -> outer scope is restored and claims Before/On/After in order.
            final List<String> lifecycleOrder = new ArrayList<>();
            DeferredSemanticLifecycleScope.withDeferredSemantic(
                    outcome -> {
                        lifecycleOrder.add("Before");
                        final boolean confirmed = outcome.getAsBoolean();
                        assertTrue(confirmed);
                        lifecycleOrder.add("After");
                    },
                    () -> lifecycleOrder.add("StagedBefore"),
                    "op.admit",
                    () -> {
                        lifecycleOrder.add("BeforeVeto");
                        final Object result =
                                coordinator.dispatchSyncCallback("BeforeVeto#accept", 2, "accept", null, List.of());
                        assertEquals("admit", result);
                        assertFalse(DeferredSemanticLifecycleScope.wasVetoed());
                        DeferredSemanticLifecycleScope.enterConfirmedIfPresent(() -> lifecycleOrder.add("On"));
                        return null;
                    });
            assertEquals(List.of("BeforeVeto", "Before", "On", "After"), lifecycleOrder);
        } finally {
            session.close();
            scope.close();
        }
    }

    @Test
    void inlineRpcExceptionStillRestoresOuterDeferredScope() throws Exception {
        final DisposableScope scope = new DisposableScope();
        final PythonSdkGatewaySession.CallbackSender sender = new PythonSdkGatewaySession.CallbackSender() {
            @Override
            public void sendAsyncCallback(
                    final int callbackId, final long rootContextHandleId, final List<Object> wireArgs) {
                throw new AssertionError("Expected synchronous callback dispatch");
            }

            @Override
            public CompletableFuture<Object> startSyncCallback(
                    final int callbackId,
                    final String methodName,
                    final long rootContextHandleId,
                    final List<Object> wireArgs,
                    final Duration timeout,
                    final PythonSdkGatewaySession.InlineRpcAcceptor inlineRpcAcceptor) {
                final CompletableFuture<Object> future = new CompletableFuture<>();
                assertTrue(inlineRpcAcceptor.offer(
                        () -> {
                            assertSame(
                                    DeferredSemanticLifecycleScope.emptySnapshot(),
                                    DeferredSemanticLifecycleScope.capture());
                            throw new IllegalStateException("inline-rpc-boom");
                        },
                        null));
                return future;
            }
        };

        final PythonSdkGatewaySession session = newSession(scope, sender);
        try {
            final GatewaySyncCallbackCoordinator coordinator = session.components().syncCoordinator;
            final AtomicInteger outerClaims = new AtomicInteger();

            DeferredSemanticLifecycleScope.withDeferredSemantic(
                    outcome -> {
                        outerClaims.incrementAndGet();
                        outcome.getAsBoolean();
                    },
                    () -> {
                        final IllegalStateException thrown = assertThrows(
                                IllegalStateException.class,
                                () -> coordinator.dispatchSyncCallback(
                                        "BeforeVeto#accept", 3, "accept", null, List.of()));
                        assertEquals("inline-rpc-boom", thrown.getMessage());
                        // Outer scope must be restored and still claimable after inline RPC throws.
                        assertFalse(DeferredSemanticLifecycleScope.wasVetoed());
                        DeferredSemanticLifecycleScope.enterConfirmedIfPresent(() -> {});
                        return null;
                    });
            assertEquals(1, outerClaims.get(), "Outer deferred scope must be restored after inline RPC failure");
        } finally {
            session.close();
            scope.close();
        }
    }

    @Test
    void workerPumpedRpcViaExecuteOnOwnerThreadIsolatesDeferredScopeOnBlockedEdt() throws Exception {
        final DisposableScope scope = new DisposableScope();
        final CountDownLatch edtTurnReady = new CountDownLatch(1);
        final AtomicReference<CompletableFuture<Object>> callbackFutureRef = new AtomicReference<>();

        final PythonSdkGatewaySession.CallbackSender sender = new PythonSdkGatewaySession.CallbackSender() {
            @Override
            public void sendAsyncCallback(
                    final int callbackId, final long rootContextHandleId, final List<Object> wireArgs) {
                throw new AssertionError("Expected synchronous callback dispatch");
            }

            @Override
            public CompletableFuture<Object> startSyncCallback(
                    final int callbackId,
                    final String methodName,
                    final long rootContextHandleId,
                    final List<Object> wireArgs,
                    final Duration timeout,
                    final PythonSdkGatewaySession.InlineRpcAcceptor inlineRpcAcceptor) {
                final CompletableFuture<Object> future = new CompletableFuture<>();
                callbackFutureRef.set(future);
                edtTurnReady.countDown();
                return future;
            }
        };

        final PythonSdkGatewaySession session = newSession(scope, sender);
        final ExecutorService workerPool = Executors.newSingleThreadExecutor();
        try {
            final GatewaySyncCallbackCoordinator coordinator = session.components().syncCoordinator;
            final AtomicInteger outerEdtClaims = new AtomicInteger();
            final AtomicInteger outerEdtActivations = new AtomicInteger();
            final AtomicReference<DeferredSemanticLifecycleScope.Snapshot> pumpedSnapshot = new AtomicReference<>();
            final AtomicReference<DeferredSemanticLifecycleScope.Snapshot> ownerDirectSnapshot =
                    new AtomicReference<>();

            final Future<Void> workerFuture = workerPool.submit(() -> {
                assertTrue(edtTurnReady.await(5, TimeUnit.SECONDS), "EDT callback turn must start");
                final GatewaySyncCallbackCoordinator.SyncCallbackTurn edtTurn = coordinator.findActiveEdtTurn();
                assertNotNull(edtTurn, "Active EDT turn must be visible to worker thread");

                // 1. Normal pumped task from worker thread to blocked EDT.
                final Object pumpedResult = edtTurn.executeOnOwnerThread(
                        () -> {
                            assertTrue(SwingUtilities.isEventDispatchThread());
                            pumpedSnapshot.set(DeferredSemanticLifecycleScope.capture());
                            DeferredSemanticLifecycleScope.enterIfPresent(() -> "pumped-write", ignored -> true);
                            DeferredSemanticLifecycleScope.enterConfirmedIfPresent(() -> {});
                            assertFalse(DeferredSemanticLifecycleScope.activateBeforeIfPresent());
                            DeferredSemanticLifecycleScope.recordVeto();
                            assertFalse(DeferredSemanticLifecycleScope.wasVetoed());

                            // 2. Direct owner-thread executeOnOwnerThread path must also stay isolated.
                            return edtTurn.executeOnOwnerThread(
                                    () -> {
                                        ownerDirectSnapshot.set(DeferredSemanticLifecycleScope.capture());
                                        DeferredSemanticLifecycleScope.enterConfirmedIfPresent(() -> {});
                                        DeferredSemanticLifecycleScope.recordVeto();
                                        return "pumped-ok";
                                    },
                                    Duration.ofSeconds(2));
                        },
                        Duration.ofSeconds(2));
                assertEquals("pumped-ok", pumpedResult);

                // 3. Exception thrown inside pumped task must still restore outer EDT scope.
                final IllegalStateException pumpedFailure = assertThrows(
                        IllegalStateException.class,
                        () -> edtTurn.executeOnOwnerThread(
                                () -> {
                                    assertSame(
                                            DeferredSemanticLifecycleScope.emptySnapshot(),
                                            DeferredSemanticLifecycleScope.capture());
                                    throw new IllegalStateException("pumped-boom");
                                },
                                Duration.ofSeconds(2)));
                assertEquals("pumped-boom", pumpedFailure.getMessage());

                callbackFutureRef.get().complete("done");
                return null;
            });

            EdtDispatch.call("test.edt.active.scope", () -> {
                assertTrue(SwingUtilities.isEventDispatchThread());
                return DeferredSemanticLifecycleScope.withDeferredSemantic(
                        outcome -> {
                            outerEdtClaims.incrementAndGet();
                            outcome.getAsBoolean();
                        },
                        outerEdtActivations::incrementAndGet,
                        "op.edt",
                        () -> {
                            final Object result = coordinator.dispatchSyncCallback(
                                    "ActiveScope#run",
                                    10,
                                    "run",
                                    null,
                                    List.of(),
                                    GatewaySyncCallbackCoordinator.EdtCallbackMode.ACTIVE_SCOPE);
                            assertEquals("done", result);
                            assertFalse(
                                    DeferredSemanticLifecycleScope.wasVetoed(),
                                    "Pumped worker RPC must not record veto on outer EDT scope");
                            assertFalse(DeferredSemanticLifecycleScope.isActivatedOperation("op.edt"));
                            assertEquals(0, outerEdtClaims.get());
                            assertEquals(0, outerEdtActivations.get());
                            // Outer EDT scope must still be intact and claimable.
                            DeferredSemanticLifecycleScope.enterConfirmedIfPresent(() -> {});
                            return null;
                        });
            });

            workerFuture.get(5, TimeUnit.SECONDS);
            assertSame(DeferredSemanticLifecycleScope.emptySnapshot(), pumpedSnapshot.get());
            assertSame(DeferredSemanticLifecycleScope.emptySnapshot(), ownerDirectSnapshot.get());
            assertEquals(1, outerEdtClaims.get(), "Outer EDT deferred scope must be claimed once after callback exits");
            assertEquals(0, outerEdtActivations.get());
        } finally {
            workerPool.shutdownNow();
            session.close();
            scope.close();
        }
    }
}
