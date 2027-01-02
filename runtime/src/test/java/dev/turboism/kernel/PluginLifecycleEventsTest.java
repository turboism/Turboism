package dev.turboism.kernel;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.runtime.RuntimeScheduler;
import dev.turboism.kernel.lifecycle.PluginLifecycleEvents;
import dev.turboism.sdk.event.TurboismEvent;
import dev.turboism.sdk.runtime.PluginLifecycleEvent;
import dev.turboism.testkit.RuntimeTestKit;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class PluginLifecycleEventsTest {

    @TempDir
    Path temporary;

    @Test
    void familySubscriptionReceivesThreePhasesAndSkipsOuterRecordWithoutExactObserver() throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try (KernelLog log = new KernelLog(temporary.resolve("turboism.log"))) {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            final RuntimeEventBroker.Owner observer = broker.admit("plugin.lifecycle-family");
            final List<String> familyPhases = new CopyOnWriteArrayList<>();
            final List<Class<?>> allPublished = new CopyOnWriteArrayList<>();
            final CountDownLatch settled = new CountDownLatch(6);

            broker.subscribe(observer.key(), PluginLifecycleEvent.Family.class, event -> {
                if (event instanceof PluginLifecycleEvent.Before) {
                    familyPhases.add("before");
                } else if (event instanceof PluginLifecycleEvent.On) {
                    familyPhases.add("on");
                } else if (event instanceof PluginLifecycleEvent.After) {
                    familyPhases.add("after");
                }
                settled.countDown();
            });
            broker.subscribe(observer.key(), TurboismEvent.class, event -> {
                allPublished.add(event.getClass());
                settled.countDown();
            });
            observer.activate();

            final PluginLifecycleEvents events = new PluginLifecycleEvents(broker, log);
            events.phaseStarted("plugin.target", 1L, PluginLifecycleEvent.Phase.ENABLE);
            events.phaseReached("plugin.target", 1L, PluginLifecycleEvent.Phase.ENABLE);
            events.enabled("plugin.target", 1L);

            assertTrue(settled.await(2, TimeUnit.SECONDS));
            observer.beginClosing();
            assertTrue(observer.awaitQuiescence(Duration.ofSeconds(1)));
            assertEquals(List.of("before", "on", "after"), familyPhases);
            assertEquals(
                    List.of(
                            PluginLifecycleEvent.Before.class,
                            PluginLifecycleEvent.On.class,
                            PluginLifecycleEvent.After.class),
                    allPublished);
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void exactOuterRecordSubscriberStillReceivesVerdictWithoutDuplicatingFamilySubscriber() throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try (KernelLog log = new KernelLog(temporary.resolve("turboism.log"))) {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            final RuntimeEventBroker.Owner observer = broker.admit("plugin.lifecycle-compat");
            final List<Class<?>> familyEvents = new CopyOnWriteArrayList<>();
            final List<PluginLifecycleEvent> legacyVerdicts = new CopyOnWriteArrayList<>();
            final CountDownLatch settled = new CountDownLatch(4);

            broker.subscribe(observer.key(), PluginLifecycleEvent.Family.class, event -> {
                familyEvents.add(event.getClass());
                settled.countDown();
            });
            broker.subscribe(observer.key(), PluginLifecycleEvent.class, event -> {
                legacyVerdicts.add(event);
                settled.countDown();
            });
            observer.activate();

            final PluginLifecycleEvents events = new PluginLifecycleEvents(broker, log);
            events.phaseStarted("plugin.target", 2L, PluginLifecycleEvent.Phase.LOAD);
            events.phaseReached("plugin.target", 2L, PluginLifecycleEvent.Phase.LOAD);
            events.loaded("plugin.target", 2L);

            assertTrue(settled.await(2, TimeUnit.SECONDS));
            observer.beginClosing();
            assertTrue(observer.awaitQuiescence(Duration.ofSeconds(1)));
            assertEquals(
                    List.of(
                            PluginLifecycleEvent.Before.class,
                            PluginLifecycleEvent.On.class,
                            PluginLifecycleEvent.After.class),
                    familyEvents);
            assertEquals(
                    List.of(new PluginLifecycleEvent(
                            "plugin.target",
                            2L,
                            PluginLifecycleEvent.Phase.LOAD,
                            PluginLifecycleEvent.Outcome.SUCCEEDED)),
                    legacyVerdicts);
        } finally {
            scheduler.shutdown();
        }
    }
}
