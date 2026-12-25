package dev.turboism.adapter.cubism.lifecycle;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.core.event.EntrypointSubscriberCatalog;
import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.runtime.RuntimeScheduler;
import dev.turboism.sdk.cubism.event.EditorExitEvent;
import dev.turboism.sdk.cubism.event.EditorStartupEvent;
import dev.turboism.sdk.event.SubscribeEvent;
import dev.turboism.testkit.RuntimeTestKit;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

class EditorLifecycleEventContractTest {
    @Test
    void publishesStartupAndAcceptedExitStates() throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            final EditorLifecycleCoordinator coordinator = new EditorLifecycleCoordinator();
            coordinator.attachEventBroker(broker);
            final RuntimeEventBroker.Owner owner = broker.admit("editor-events");
            final CountDownLatch startupCompletion = new CountDownLatch(3);
            final CountDownLatch exitCompletion = new CountDownLatch(3);
            final List<String> events = new CopyOnWriteArrayList<>();
            owner.registerAnnotated(new EntrypointSubscriberCatalog()
                    .inspect(List.of(new Subscriber(events, startupCompletion, exitCompletion))));
            owner.activate();

            coordinator.publishStartup("5.3.02");
            assertTrue(startupCompletion.await(1, TimeUnit.SECONDS));
            final EditorLifecycleCoordinator.ExitInvocation exit = coordinator.beginExit("5.3.02");
            coordinator.completeExit(exit, true, null);

            assertTrue(exitCompletion.await(1, TimeUnit.SECONDS));
            assertEquals(
                    List.of(
                            "startup-before",
                            "startup-on",
                            "startup-after",
                            "exit-before",
                            "exit-on",
                            "exit-after:true"),
                    events);
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void exitPhasesAndStartupBeforeExecuteSynchronouslyOnCallerThread() {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            final EditorLifecycleCoordinator coordinator = new EditorLifecycleCoordinator();
            coordinator.attachEventBroker(broker);
            final RuntimeEventBroker.Owner owner = broker.admit("editor-sync");
            final List<String> observed = new ArrayList<>();
            final AtomicReference<Thread> startupBeforeThread = new AtomicReference<>();
            final AtomicReference<Thread> exitBeforeThread = new AtomicReference<>();
            final AtomicReference<Thread> exitOnThread = new AtomicReference<>();
            final AtomicReference<Thread> exitAfterThread = new AtomicReference<>();
            broker.subscribe(owner.key(), EditorStartupEvent.Before.class, ignored -> {
                startupBeforeThread.set(Thread.currentThread());
                observed.add("startup-before");
            });
            broker.subscribe(owner.key(), EditorExitEvent.Before.class, ignored -> {
                exitBeforeThread.set(Thread.currentThread());
                observed.add("exit-before");
            });
            broker.subscribe(owner.key(), EditorExitEvent.On.class, ignored -> {
                exitOnThread.set(Thread.currentThread());
                observed.add("exit-on");
            });
            broker.subscribe(owner.key(), EditorExitEvent.After.class, event -> {
                exitAfterThread.set(Thread.currentThread());
                observed.add("exit-after:" + event.result().accepted());
            });
            owner.activate();

            coordinator.publishStartup("5.3.02");
            observed.add("after-publish-startup");
            final EditorLifecycleCoordinator.ExitInvocation exit = coordinator.beginExit("5.3.02");
            observed.add("after-begin-exit");
            coordinator.completeExit(exit, true, null);
            observed.add("after-complete-exit");

            assertEquals(
                    List.of(
                            "startup-before",
                            "after-publish-startup",
                            "exit-before",
                            "after-begin-exit",
                            "exit-on",
                            "exit-after:true",
                            "after-complete-exit"),
                    observed);
            assertEquals(Thread.currentThread(), startupBeforeThread.get());
            assertEquals(Thread.currentThread(), exitBeforeThread.get());
            assertEquals(Thread.currentThread(), exitOnThread.get());
            assertEquals(Thread.currentThread(), exitAfterThread.get());
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void lateSubscriberReceivesRetainedStartupAfterEvent() throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            final EditorLifecycleCoordinator coordinator = new EditorLifecycleCoordinator();
            coordinator.attachEventBroker(broker);

            coordinator.publishStartup("5.3.02");

            final RuntimeEventBroker.Owner lateOwner = broker.admit("editor-late-subscriber");
            final CountDownLatch received = new CountDownLatch(1);
            final AtomicReference<String> version = new AtomicReference<>();
            broker.subscribe(lateOwner.key(), EditorStartupEvent.After.class, event -> {
                version.set(event.editor().hostVersion());
                received.countDown();
            });
            lateOwner.activate();

            assertTrue(received.await(1, TimeUnit.SECONDS));
            assertEquals("5.3.02", version.get());
        } finally {
            scheduler.shutdown();
        }
    }

    public static final class Subscriber {
        private final List<String> events;
        private final CountDownLatch startupCompletion;
        private final CountDownLatch exitCompletion;

        private Subscriber(
                final List<String> events,
                final CountDownLatch startupCompletion,
                final CountDownLatch exitCompletion) {
            this.events = events;
            this.startupCompletion = startupCompletion;
            this.exitCompletion = exitCompletion;
        }

        @SubscribeEvent
        public void startupBefore(final EditorStartupEvent.Before event) {
            events.add("startup-before");
            startupCompletion.countDown();
        }

        @SubscribeEvent
        public void startupOn(final EditorStartupEvent.On event) {
            events.add("startup-on");
            startupCompletion.countDown();
        }

        @SubscribeEvent
        public void startupAfter(final EditorStartupEvent.After event) {
            events.add("startup-after");
            startupCompletion.countDown();
        }

        @SubscribeEvent
        public void exitBefore(final EditorExitEvent.Before event) {
            events.add("exit-before");
            exitCompletion.countDown();
        }

        @SubscribeEvent
        public void exitOn(final EditorExitEvent.On event) {
            events.add("exit-on");
            exitCompletion.countDown();
        }

        @SubscribeEvent
        public void exitAfter(final EditorExitEvent.After event) {
            events.add("exit-after:" + event.result().accepted());
            exitCompletion.countDown();
        }
    }
}
