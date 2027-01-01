package dev.turboism.adapter.cubism.lifecycle;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.runtime.RuntimeScheduler;
import dev.turboism.sdk.cubism.EditorExitResult;
import dev.turboism.sdk.cubism.EditorLifecycleSnapshot;
import dev.turboism.sdk.cubism.event.EditorExitEvent;
import dev.turboism.sdk.cubism.event.EditorStartupEvent;
import dev.turboism.sdk.cubism.hook.EditorLifecycleHooks;
import dev.turboism.sdk.event.EventPriority;
import dev.turboism.sdk.event.EventThreadAffinity;
import dev.turboism.sdk.plugin.PluginDescriptor;
import dev.turboism.sdk.plugin.PluginLogger;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.test.Stubs;
import dev.turboism.testkit.RuntimeTestKit;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;

class EditorLifecycleCoordinatorTest {

    @Test
    void startupAndAcceptedExitUseBeforeOnAfterOrder() {
        final List<String> events = new CopyOnWriteArrayList<>();
        final EditorLifecycleCoordinator coordinator = new EditorLifecycleCoordinator();
        coordinator.register(plugin(new EditorLifecycleHooks() {
            @Override
            public void beforeEditorStartup(final EditorLifecycleSnapshot editor) {
                events.add("before-start:" + editor.hostVersion());
            }

            @Override
            public void onEditorStarted(final EditorLifecycleSnapshot editor) {
                events.add("on-start");
            }

            @Override
            public void afterEditorStartup(final EditorLifecycleSnapshot editor) {
                events.add("after-start");
            }

            @Override
            public void beforeEditorExit(final EditorLifecycleSnapshot editor) {
                events.add("before-exit");
            }

            @Override
            public void onEditorExiting(final EditorLifecycleSnapshot editor) {
                events.add("on-exit");
            }

            @Override
            public void afterEditorExit(final EditorExitResult result) {
                events.add("after-exit:" + result.accepted());
            }
        }));

        coordinator.publishStartup("5.3.02");
        coordinator.awaitIdle();
        final EditorLifecycleCoordinator.ExitInvocation exit = coordinator.beginExit("5.3.02");
        assertEquals(List.of("before-start:5.3.02", "on-start", "after-start", "before-exit"), events);
        coordinator.completeExit(exit, true, null);
        coordinator.awaitIdle();

        assertEquals(
                List.of("before-start:5.3.02", "on-start", "after-start", "before-exit", "on-exit", "after-exit:true"),
                events);
        coordinator.close();
    }

    @Test
    void rejectedOrFailedExitDoesNotPublishOnExiting() {
        final List<String> events = new CopyOnWriteArrayList<>();
        final EditorLifecycleCoordinator coordinator = new EditorLifecycleCoordinator();
        coordinator.register(plugin(new EditorLifecycleHooks() {
            @Override
            public void beforeEditorExit(final EditorLifecycleSnapshot editor) {
                events.add("before");
            }

            @Override
            public void onEditorExiting(final EditorLifecycleSnapshot editor) {
                events.add("unexpected-on");
            }

            @Override
            public void afterEditorExit(final EditorExitResult result) {
                events.add("after:" + result.accepted() + ":"
                        + result.failureType().orElse("none"));
            }
        }));

        final var rejected = coordinator.beginExit("5.3.02");
        coordinator.completeExit(rejected, false, null);
        final var failed = coordinator.beginExit("5.3.02");
        coordinator.completeExit(failed, false, new IllegalStateException("native"));
        coordinator.awaitIdle();

        assertEquals(
                List.of("before", "after:false:none", "before", "after:false:java.lang.IllegalStateException"), events);
        coordinator.close();
    }

    @Test
    void pluginRegisteredAfterStartupReceivesCurrentStartupSnapshot() {
        final List<String> events = new CopyOnWriteArrayList<>();
        final EditorLifecycleCoordinator coordinator = new EditorLifecycleCoordinator();
        coordinator.publishStartup("5.2.03");
        coordinator.register(plugin(new EditorLifecycleHooks() {
            @Override
            public void beforeEditorStartup(final EditorLifecycleSnapshot editor) {
                events.add("before:" + editor.hostVersion());
            }

            @Override
            public void onEditorStarted(final EditorLifecycleSnapshot editor) {
                events.add("on");
            }

            @Override
            public void afterEditorStartup(final EditorLifecycleSnapshot editor) {
                events.add("after");
            }
        }));
        coordinator.awaitIdle();

        assertEquals(List.of("before:5.2.03", "on", "after"), events);
        coordinator.close();
    }

    @Test
    void scopeBoundPluginRegisteredAfterStartupReceivesCurrent5303Snapshot() {
        final List<String> events = new CopyOnWriteArrayList<>();
        final EditorLifecycleCoordinator coordinator = new EditorLifecycleCoordinator();
        coordinator.publishStartup("5.3.03");
        coordinator.register(new Object(), plugin(new EditorLifecycleHooks() {
            @Override
            public void beforeEditorStartup(final EditorLifecycleSnapshot editor) {
                events.add("before:" + editor.hostVersion());
            }

            @Override
            public void onEditorStarted(final EditorLifecycleSnapshot editor) {
                events.add("on");
            }

            @Override
            public void afterEditorStartup(final EditorLifecycleSnapshot editor) {
                events.add("after");
            }
        }));
        coordinator.awaitIdle();

        assertEquals(List.of("before:5.3.03", "on", "after"), events);
        coordinator.close();
    }

    @Test
    void cancelledExitInvocationPublishesNoPhaseAfterTheVeto() {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            final RuntimeEventBroker.Owner owner = broker.admit("dev.example.editor-exit.veto");
            broker.subscribe(owner.key(), EditorExitEvent.BeforeVeto.class, event -> event.cancel("vetoed"));
            final List<String> phases = new CopyOnWriteArrayList<>();
            broker.subscribe(owner.key(), EditorExitEvent.Before.class, event -> phases.add("before"));
            broker.subscribe(owner.key(), EditorExitEvent.On.class, event -> phases.add("on"));
            broker.subscribe(owner.key(), EditorExitEvent.After.class, event -> phases.add("after"));
            owner.activate();

            try (EditorLifecycleCoordinator coordinator = new EditorLifecycleCoordinator()) {
                coordinator.attachEventBroker(broker);
                final EditorLifecycleCoordinator.ExitInvocation exit = coordinator.beginExit("5.3.02");
                assertTrue(exit.isCancelled());
                coordinator.completeExit(exit, false, null);
                broker.awaitPendingDeliveries(java.time.Duration.ofSeconds(1));

                assertTrue(phases.isEmpty(), () -> "a vetoed exit must publish no further phase, but saw " + phases);
            }
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void cancelledExitInvocationSkipsLegacyHooks() {
        final List<String> events = new CopyOnWriteArrayList<>();
        final EditorLifecycleCoordinator coordinator = new EditorLifecycleCoordinator();
        coordinator.register(plugin(new EditorLifecycleHooks() {
            @Override
            public void beforeEditorExit(final EditorLifecycleSnapshot editor) {
                events.add("before-exit");
            }

            @Override
            public void onEditorExiting(final EditorLifecycleSnapshot editor) {
                events.add("on-exit");
            }

            @Override
            public void afterEditorExit(final EditorExitResult result) {
                events.add("after-exit");
            }
        }));

        coordinator.completeExit(
                new EditorLifecycleCoordinator.ExitInvocation(
                        new EditorLifecycleSnapshot("5.3.02", java.time.Instant.EPOCH), Optional.of("vetoed")),
                true,
                null);
        coordinator.awaitIdle();

        assertEquals(List.of(), events);
        coordinator.close();
    }

    @Test
    void lateStartupListenerWithAttachedBrokerReceivesBeforeSynchronouslyAndIsolatesFailure() {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        final List<RuntimeEventBroker.DeliveryDiagnostic> diagnostics = new CopyOnWriteArrayList<>();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler, 64, diagnostics::add);
            try (EditorLifecycleCoordinator coordinator = new EditorLifecycleCoordinator()) {
                coordinator.attachEventBroker(broker);
                coordinator.publishStartup("5.3.05");

                final AtomicReference<String> receivedVersion = new AtomicReference<>();
                final AtomicReference<Thread> callbackThread = new AtomicReference<>();
                final AtomicReference<String> nestedVersion = new AtomicReference<>();
                final Registration lateRegistration = coordinator.registerStartupListener(snapshot -> {
                    receivedVersion.set(snapshot.hostVersion());
                    callbackThread.set(Thread.currentThread());
                    final Registration nested =
                            coordinator.registerStartupListener(inner -> nestedVersion.set(inner.hostVersion()));
                    nested.close();
                });

                assertEquals(
                        "5.3.05",
                        receivedVersion.get(),
                        "late startup listener must receive EditorStartupEvent.Before before registerStartupListener returns");
                assertEquals(
                        Thread.currentThread(),
                        callbackThread.get(),
                        "late startup replay must execute synchronously on the caller thread");
                assertEquals(
                        "5.3.05",
                        nestedVersion.get(),
                        "reentrant registerStartupListener inside callback must succeed without deadlock");
                lateRegistration.close();

                final Registration failingRegistration = coordinator.registerStartupListener(snapshot -> {
                    throw new IllegalStateException("late startup listener boom");
                });
                failingRegistration.close();

                assertTrue(
                        diagnostics.stream()
                                .anyMatch(d -> d.code() == RuntimeEventBroker.DeliveryDiagnostic.Code.SUBSCRIBER_FAILED
                                        && EditorStartupEvent.Before.class
                                                .getName()
                                                .equals(d.eventType())),
                        "non-fatal failure during synchronous late startup replay must be isolated and diagnosed");
            }
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void reentrantRemoveDuringLateStartupReplayDoesNotLeakBrokerBinding() {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            try (EditorLifecycleCoordinator coordinator = new EditorLifecycleCoordinator()) {
                coordinator.attachEventBroker(broker);

                final AtomicReference<Registration> firstRegistration = new AtomicReference<>();
                final AtomicInteger invocations = new AtomicInteger();
                final Consumer<EditorLifecycleSnapshot> listener = snapshot -> {
                    if (invocations.incrementAndGet() == 2) {
                        // Re-entrantly remove the listener while the second registerStartupListener
                        // call is still inside synchronous replay before adding its binding.
                        firstRegistration.get().close();
                    }
                };
                firstRegistration.set(coordinator.registerStartupListener(listener));
                coordinator.publishStartup("5.3.05");
                assertEquals(1, invocations.get());

                // Second registration synchronously replays EditorStartupEvent.Before, which
                // re-entrantly invokes removeStartupListener(listener) before registration completes.
                coordinator.registerStartupListener(listener);

                assertEquals(2, invocations.get());
                assertFalse(
                        broker.hasExactObserversFor(EditorStartupEvent.Before.class),
                        "re-entrant removal during synchronous replay must close and not leak the broker binding");
            }
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void beginExitOnEdtCooperativelyDrainsUiAndAsyncDeliveriesBeforeBeforeVetoWithoutFreeze() throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeEventBroker broker =
                    new RuntimeEventBroker(scheduler, dev.turboism.ui.host.EdtDispatch::postDeferred);
            final RuntimeEventBroker.Owner uiOwner = broker.admit("dev.example.exit.ui");
            final RuntimeEventBroker.Owner asyncOwner = broker.admit("dev.example.exit.async");
            final List<String> sequence = new CopyOnWriteArrayList<>();
            final AtomicInteger uiStartupCount = new AtomicInteger();
            final AtomicBoolean uiStartupOnEdt = new AtomicBoolean();

            broker.subscribe(
                    uiOwner.key(),
                    EditorStartupEvent.After.class,
                    EventPriority.NORMAL,
                    EventThreadAffinity.UI,
                    event -> {
                        uiStartupOnEdt.set(SwingUtilities.isEventDispatchThread());
                        uiStartupCount.incrementAndGet();
                        sequence.add("startup-after-ui");
                    });
            broker.subscribe(
                    asyncOwner.key(),
                    EditorStartupEvent.After.class,
                    EventPriority.NORMAL,
                    EventThreadAffinity.ASYNC,
                    event -> sequence.add("startup-after-async"));
            broker.subscribe(
                    uiOwner.key(), EditorExitEvent.BeforeVeto.class, event -> sequence.add("exit-before-veto"));
            broker.subscribe(uiOwner.key(), EditorExitEvent.Before.class, event -> sequence.add("exit-before"));
            uiOwner.activate();
            asyncOwner.activate();

            final AtomicLong elapsedMillis = new AtomicLong();
            try (EditorLifecycleCoordinator coordinator = new EditorLifecycleCoordinator()) {
                coordinator.attachEventBroker(broker);
                SwingUtilities.invokeAndWait(() -> {
                    coordinator.publishStartup("5.3.05");
                    final long startedNanos = System.nanoTime();
                    final EditorLifecycleCoordinator.ExitInvocation exit = coordinator.beginExit("5.3.05");
                    elapsedMillis.set(TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startedNanos));
                    assertFalse(exit.isCancelled());
                });
            }

            // Flush Swing EventQueue to verify the original invokeLater runnable is now an idempotent no-op.
            SwingUtilities.invokeAndWait(() -> {});

            assertTrue(uiStartupOnEdt.get(), "UI startup callback must execute on Swing EDT");
            assertEquals(1, uiStartupCount.get(), "UI startup callback must execute exactly once");
            assertTrue(
                    elapsedMillis.get() < 500L,
                    () -> "beginExit on EDT must not suffer 1s self-deadlock, took " + elapsedMillis.get() + "ms");

            final int uiIndex = sequence.indexOf("startup-after-ui");
            final int asyncIndex = sequence.indexOf("startup-after-async");
            final int beforeVetoIndex = sequence.indexOf("exit-before-veto");
            final int beforeIndex = sequence.indexOf("exit-before");
            assertTrue(uiIndex >= 0 && asyncIndex >= 0, "both UI and ASYNC startup callbacks must run: " + sequence);
            assertTrue(
                    uiIndex < beforeVetoIndex && asyncIndex < beforeVetoIndex,
                    "queued UI and ASYNC callbacks must finish before EditorExitEvent.BeforeVeto: " + sequence);
            assertTrue(beforeVetoIndex < beforeIndex, "BeforeVeto must precede Before: " + sequence);
        } finally {
            scheduler.shutdown();
        }
    }

    private static EditorLifecycleCoordinator.PluginHooks plugin(final EditorLifecycleHooks hooks) {
        return new EditorLifecycleCoordinator.PluginHooks(descriptor(), List.of(hooks), logger(), true);
    }

    private static PluginDescriptor descriptor() {
        return Stubs.descriptorBuilder("plugin-editor").license("Test").build();
    }

    private static PluginLogger logger() {
        return Stubs.noopLogger();
    }
}
