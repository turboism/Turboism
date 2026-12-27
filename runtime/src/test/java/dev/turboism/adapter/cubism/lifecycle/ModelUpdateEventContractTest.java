package dev.turboism.adapter.cubism.lifecycle;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.core.event.EntrypointSubscriberCatalog;
import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.runtime.RuntimeScheduler;
import dev.turboism.sdk.cubism.event.CubismOperation;
import dev.turboism.sdk.cubism.event.CubismOperationOrigin;
import dev.turboism.sdk.cubism.event.ModelUpdateEvent;
import dev.turboism.sdk.event.SubscribeEvent;
import dev.turboism.testkit.RuntimeTestKit;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

class ModelUpdateEventContractTest {
    @Test
    void projectsUpdateModelSemanticLifecycleIntoTypedStates() throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            final SemanticOperationLifecycleCoordinator coordinator = new SemanticOperationLifecycleCoordinator();
            coordinator.attachEventBroker(broker);
            final RuntimeEventBroker.Owner owner = broker.admit("model-update-events");
            final CountDownLatch completion = new CountDownLatch(3);
            final List<String> events = new java.util.concurrent.CopyOnWriteArrayList<>();
            owner.registerAnnotated(
                    new EntrypointSubscriberCatalog().inspect(List.of(new Subscriber(events, completion))));
            owner.activate();

            coordinator.runConfirmed(
                    CubismOperation.UPDATE_MODEL, CubismOperationOrigin.TURBOISM_API, Optional.of("ModelA"), () -> {});

            assertTrue(completion.await(1, TimeUnit.SECONDS));
            assertEquals(List.of("before:ModelA", "on:ModelA", "after:ModelA:true"), events);
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void pairsBeforeAndUnconfirmedAfterWithoutOnWhenUpdateModelIsNotConfirmed() throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            final SemanticOperationLifecycleCoordinator coordinator = new SemanticOperationLifecycleCoordinator();
            coordinator.attachEventBroker(broker);
            final RuntimeEventBroker.Owner owner = broker.admit("model-update-unconfirmed");
            final CountDownLatch completion = new CountDownLatch(2);
            final List<String> events = new java.util.concurrent.CopyOnWriteArrayList<>();
            owner.registerAnnotated(
                    new EntrypointSubscriberCatalog().inspect(List.of(new Subscriber(events, completion))));
            owner.activate();

            coordinator.runWithOutcome(
                    CubismOperation.UPDATE_MODEL,
                    CubismOperationOrigin.TURBOISM_API,
                    Optional.of("ModelB"),
                    () -> Boolean.FALSE,
                    Boolean::booleanValue);

            assertTrue(completion.await(1, TimeUnit.SECONDS));
            assertEquals(List.of("before:ModelB", "after:ModelB:false"), events);
        } finally {
            scheduler.shutdown();
        }
    }

    public static final class Subscriber {
        private final List<String> events;
        private final CountDownLatch completion;

        private Subscriber(final List<String> events, final CountDownLatch completion) {
            this.events = events;
            this.completion = completion;
        }

        @SubscribeEvent
        public void before(final ModelUpdateEvent.Before event) {
            events.add("before:" + event.operation().subjectId().orElseThrow());
            completion.countDown();
        }

        @SubscribeEvent
        public void on(final ModelUpdateEvent.On event) {
            events.add("on:" + event.operation().subjectId().orElseThrow());
            completion.countDown();
        }

        @SubscribeEvent
        public void after(final ModelUpdateEvent.After event) {
            events.add("after:" + event.operation().subjectId().orElseThrow() + ":" + event.confirmed());
            completion.countDown();
        }
    }
}
