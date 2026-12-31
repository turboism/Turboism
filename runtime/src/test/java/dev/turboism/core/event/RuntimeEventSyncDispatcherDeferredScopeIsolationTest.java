package dev.turboism.core.event;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.core.runtime.RuntimeScheduler;
import dev.turboism.sdk.config.PluginConfigChangedEvent;
import dev.turboism.sdk.event.CancellableEvent;
import dev.turboism.sdk.event.EventBus;
import dev.turboism.testkit.RuntimeTestKit;
import dev.turboism.ui.host.EdtDispatch;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;

/**
 * Verifies that {@link RuntimeEventSyncDispatcher} isolates {@link DeferredSemanticLifecycleScope}
 * with {@link DeferredSemanticLifecycleScope#emptySnapshot()} around synchronous {@code BeforeVeto}
 * and transform listeners, preventing nested host calls from claiming or vetoing the outer scope.
 */
final class RuntimeEventSyncDispatcherDeferredScopeIsolationTest {

    private static final class TestTransformEvent implements EventBus.TurboismEvent, CancellableEvent {
        private int value;
        private boolean cancelled;
        private String reason;

        private TestTransformEvent(final int value) {
            this.value = value;
        }

        @Override
        public boolean isCancelled() {
            return cancelled;
        }

        @Override
        public void cancel(final String reason) {
            this.cancelled = true;
            this.reason = reason;
        }

        @Override
        public Optional<String> cancellationReason() {
            return Optional.ofNullable(reason);
        }
    }

    private static final class TestTransformCallback implements RuntimeEventBroker.TransformCallback {
        private final TestTransformEvent event;

        private TestTransformCallback(final int value) {
            this.event = new TestTransformEvent(value);
        }

        @Override
        public EventBus.TurboismEvent event() {
            return event;
        }

        @Override
        public void close() {}
    }

    @Test
    void syncBeforeVetoListenerCannotClaimOrVetoOuterDeferredScope() {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            final RuntimeEventBroker.Owner owner = broker.admit("dev.example.java.sync.veto");
            final AtomicReference<DeferredSemanticLifecycleScope.Snapshot> listenerSnapshot = new AtomicReference<>();
            final AtomicReference<DeferredSemanticLifecycleScope.Snapshot> listenerEdtSnapshot =
                    new AtomicReference<>();
            final AtomicBoolean shouldCancel = new AtomicBoolean(false);
            final AtomicBoolean shouldThrow = new AtomicBoolean(false);

            broker.subscribe(owner.key(), PluginConfigChangedEvent.Before.class, event -> {
                listenerSnapshot.set(DeferredSemanticLifecycleScope.capture());
                DeferredSemanticLifecycleScope.enterIfPresent(() -> "nested-write", ignored -> true);
                DeferredSemanticLifecycleScope.enterConfirmedIfPresent(() -> {});
                assertFalse(DeferredSemanticLifecycleScope.activateBeforeIfPresent());
                DeferredSemanticLifecycleScope.recordVeto();
                assertFalse(DeferredSemanticLifecycleScope.wasVetoed());

                EdtDispatch.call("test.java.listener.edt", () -> {
                    assertTrue(SwingUtilities.isEventDispatchThread());
                    listenerEdtSnapshot.set(DeferredSemanticLifecycleScope.capture());
                    DeferredSemanticLifecycleScope.enterConfirmedIfPresent(() -> {});
                    assertFalse(DeferredSemanticLifecycleScope.activateBeforeIfPresent());
                    DeferredSemanticLifecycleScope.recordVeto();
                    return null;
                });

                if (shouldCancel.get()) {
                    event.cancel("java-veto");
                }
                if (shouldThrow.get()) {
                    throw new IllegalStateException("listener-boom");
                }
            });
            owner.activate();

            // 1. Admitted path: listener cannot claim or veto outer scope; outer emits Before -> On -> After.
            final List<String> lifecycleOrder = new ArrayList<>();
            DeferredSemanticLifecycleScope.withDeferredSemantic(
                    outcome -> {
                        lifecycleOrder.add("Before");
                        assertTrue(outcome.getAsBoolean());
                        lifecycleOrder.add("After");
                    },
                    () -> lifecycleOrder.add("StagedBefore"),
                    "op.config.admit",
                    () -> {
                        lifecycleOrder.add("BeforeVeto");
                        final Optional<String> veto = publishConfigBefore(broker);
                        assertEquals(Optional.empty(), veto);
                        assertFalse(DeferredSemanticLifecycleScope.wasVetoed());
                        assertFalse(DeferredSemanticLifecycleScope.isActivatedOperation("op.config.admit"));
                        DeferredSemanticLifecycleScope.enterConfirmedIfPresent(() -> lifecycleOrder.add("On"));
                        return null;
                    });
            assertSame(DeferredSemanticLifecycleScope.emptySnapshot(), listenerSnapshot.get());
            assertSame(DeferredSemanticLifecycleScope.emptySnapshot(), listenerEdtSnapshot.get());
            assertEquals(List.of("BeforeVeto", "Before", "On", "After"), lifecycleOrder);

            // 2. Veto + exception path: outer scope is still restored cleanly and records zero semantic events.
            shouldCancel.set(true);
            shouldThrow.set(true);
            final AtomicInteger vetoRunnerCalls = new AtomicInteger();
            final AtomicInteger vetoActivatorCalls = new AtomicInteger();
            DeferredSemanticLifecycleScope.withDeferredSemantic(
                    outcome -> {
                        vetoRunnerCalls.incrementAndGet();
                        outcome.getAsBoolean();
                    },
                    vetoActivatorCalls::incrementAndGet,
                    "op.config.veto",
                    () -> {
                        final Optional<String> veto = publishConfigBefore(broker);
                        assertEquals(Optional.of("java-veto"), veto);
                        assertFalse(
                                DeferredSemanticLifecycleScope.wasVetoed(),
                                "Listener recordVeto must not leak to outer scope");
                        assertFalse(DeferredSemanticLifecycleScope.isActivatedOperation("op.config.veto"));
                        DeferredSemanticLifecycleScope.recordVeto();
                        assertTrue(DeferredSemanticLifecycleScope.wasVetoed());
                        return null;
                    });
            assertEquals(0, vetoRunnerCalls.get());
            assertEquals(0, vetoActivatorCalls.get());
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void syncTransformListenerCannotClaimOrVetoOuterDeferredScope() {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            final RuntimeEventBroker.Owner owner = broker.admit("dev.example.java.sync.transform");
            final AtomicReference<DeferredSemanticLifecycleScope.Snapshot> listenerSnapshot = new AtomicReference<>();
            final AtomicBoolean shouldThrow = new AtomicBoolean(false);

            broker.subscribe(owner.key(), TestTransformEvent.class, event -> {
                listenerSnapshot.set(DeferredSemanticLifecycleScope.capture());
                DeferredSemanticLifecycleScope.enterIfPresent(() -> "nested-transform-write", ignored -> true);
                DeferredSemanticLifecycleScope.enterConfirmedIfPresent(() -> {});
                assertFalse(DeferredSemanticLifecycleScope.activateBeforeIfPresent());
                DeferredSemanticLifecycleScope.recordVeto();
                assertFalse(DeferredSemanticLifecycleScope.wasVetoed());
                event.value += 10;
                if (shouldThrow.get()) {
                    event.cancel("transform-veto");
                    throw new IllegalStateException("transform-listener-boom");
                }
            });
            owner.activate();

            // 1. Normal transform preserves outer scope for subsequent claim.
            final AtomicInteger outerClaims = new AtomicInteger();
            final AtomicInteger outerActivations = new AtomicInteger();
            final int transformed = DeferredSemanticLifecycleScope.withDeferredSemantic(
                    outcome -> {
                        outerClaims.incrementAndGet();
                        outcome.getAsBoolean();
                    },
                    outerActivations::incrementAndGet,
                    "op.transform",
                    () -> {
                        final RuntimeEventBroker.TransformResult<Integer> result =
                                broker.publishRuntimeCancellableTransform(
                                        TestTransformEvent.class,
                                        5,
                                        TestTransformCallback::new,
                                        e -> ((TestTransformEvent) e).value,
                                        ignored -> true);
                        assertEquals(Optional.empty(), result.cancellationReason());
                        assertFalse(DeferredSemanticLifecycleScope.wasVetoed());
                        assertFalse(DeferredSemanticLifecycleScope.isActivatedOperation("op.transform"));
                        assertEquals(0, outerClaims.get());
                        assertEquals(0, outerActivations.get());
                        return DeferredSemanticLifecycleScope.enterIfPresent(result::value, ignored -> true);
                    });
            assertEquals(15, transformed);
            assertSame(DeferredSemanticLifecycleScope.emptySnapshot(), listenerSnapshot.get());
            assertEquals(1, outerClaims.get());
            assertEquals(0, outerActivations.get());

            // 2. Throwing transform listener still restores outer scope cleanly.
            shouldThrow.set(true);
            final AtomicInteger exceptionCaseClaims = new AtomicInteger();
            DeferredSemanticLifecycleScope.withDeferredSemantic(
                    outcome -> {
                        exceptionCaseClaims.incrementAndGet();
                        outcome.getAsBoolean();
                    },
                    () -> {
                        final RuntimeEventBroker.TransformResult<Integer> result =
                                broker.publishRuntimeCancellableTransform(
                                        TestTransformEvent.class,
                                        5,
                                        TestTransformCallback::new,
                                        e -> ((TestTransformEvent) e).value,
                                        ignored -> true);
                        assertEquals(Optional.of("transform-veto"), result.cancellationReason());
                        assertFalse(DeferredSemanticLifecycleScope.wasVetoed());
                        DeferredSemanticLifecycleScope.recordVeto();
                        assertTrue(DeferredSemanticLifecycleScope.wasVetoed());
                        return null;
                    });
            assertEquals(0, exceptionCaseClaims.get());
        } finally {
            scheduler.shutdown();
        }
    }

    private static Optional<String> publishConfigBefore(final RuntimeEventBroker broker) {
        return broker.publishRuntimeCancellableScoped(PluginConfigChangedEvent.Before.class, () -> {
            final var cb =
                    PluginConfigChangedEvent.Before.openCallback("dev.example.p", "settings.json", Optional.empty());
            return new RuntimeEventBroker.CancellableCallback() {
                @Override
                public CancellableEvent event() {
                    return cb.event();
                }

                @Override
                public void close() {
                    cb.close();
                }
            };
        });
    }
}
