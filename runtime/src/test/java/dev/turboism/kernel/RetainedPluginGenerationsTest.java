package dev.turboism.kernel;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.core.descriptor.ShellManifest;
import dev.turboism.kernel.lifecycle.PluginGenerationGuard;
import dev.turboism.kernel.lifecycle.PluginLifecycleLane;
import dev.turboism.kernel.lifecycle.RetainedPluginGenerations;
import dev.turboism.test.concurrent.Await;
import dev.turboism.testkit.RuntimeTestKit;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class RetainedPluginGenerationsTest {

    @TempDir
    Path temporary;

    private static final PluginLifecyclePolicy POLICY = new PluginLifecyclePolicy(
            1,
            8,
            Duration.ofSeconds(5),
            Duration.ofSeconds(5),
            Duration.ofSeconds(2),
            Duration.ofSeconds(5),
            Duration.ofMillis(20),
            Duration.ofMillis(30));

    @Test
    void retainedGenerationReclaimsOnlyAfterWorkerExits() throws Exception {
        final PluginLifecycleLane lane = new PluginLifecycleLane(POLICY.toBounds());
        final KernelLog log = new KernelLog(temporary.resolve("logs/t.log"));
        final RetainedPluginGenerations retention = new RetainedPluginGenerations(lane, POLICY.toBounds(), log);
        try {
            final CompletableFuture<Void> worker = new CompletableFuture<>();
            final AtomicBoolean reclaimed = new AtomicBoolean();
            retention.retain(
                    new RetainedPluginGenerations.RetainedGeneration("p", worker, null, null, () -> true, () -> {
                        reclaimed.set(true);
                        return true;
                    }));
            // Intentionally assert nothing happens: reclaim must not run while worker is in flight.
            Thread.sleep(200);
            assertFalse(reclaimed.get(), "reclaim must not run while the lifecycle worker is still in flight");
            assertEquals(1, retention.retainedCount());
            worker.complete(null);
            awaitTrue(reclaimed::get);
            awaitTrue(() -> retention.retainedCount() == 0);
        } finally {
            retention.retire(lane::shutdown);
            log.close();
        }
    }

    @Test
    void retainedGenerationWaitsForAdmittedCallsToDrain() throws Exception {
        final PluginLifecycleLane lane = new PluginLifecycleLane(POLICY.toBounds());
        final KernelLog log = new KernelLog(temporary.resolve("logs/t2.log"));
        final RetainedPluginGenerations retention = new RetainedPluginGenerations(lane, POLICY.toBounds(), log);
        try {
            final PluginGenerationGuard guard = new PluginGenerationGuard("p");
            final CountDownLatch entered = new CountDownLatch(1);
            final CountDownLatch release = new CountDownLatch(1);
            final GuardedServiceFixtureHolder service = new GuardedServiceFixtureHolder(entered, release);
            final dev.turboism.sdk.plugin.GuardedServiceFixture guarded =
                    guard.wrapForTesting(service, dev.turboism.sdk.plugin.GuardedServiceFixture.class);
            final Thread caller = new Thread(() -> guarded.mutate("x"));
            caller.start();
            assertTrue(entered.await(5, TimeUnit.SECONDS));

            final AtomicBoolean reclaimed = new AtomicBoolean();
            retention.retain(new RetainedPluginGenerations.RetainedGeneration(
                    "p", CompletableFuture.completedFuture(null), null, guard, () -> true, () -> {
                        reclaimed.set(true);
                        return true;
                    }));
            // Intentionally assert nothing happens: disposal must wait for admitted SDK calls to drain.
            Thread.sleep(200);
            assertFalse(reclaimed.get(), "disposal must wait for admitted SDK calls to drain");
            release.countDown();
            caller.join(5_000);
            awaitTrue(reclaimed::get);
        } finally {
            retention.retire(lane::shutdown);
            log.close();
        }
    }

    @Test
    void unquiescedEventOwnerBlocksReclaimUntilQuiescence() throws Exception {
        final PluginLifecycleLane lane = new PluginLifecycleLane(POLICY.toBounds());
        final KernelLog log = new KernelLog(temporary.resolve("logs/t3.log"));
        final RetainedPluginGenerations retention = new RetainedPluginGenerations(lane, POLICY.toBounds(), log);
        final dev.turboism.core.runtime.RuntimeScheduler scheduler = scheduler();
        try {
            final dev.turboism.core.event.RuntimeEventBroker broker =
                    new dev.turboism.core.event.RuntimeEventBroker(scheduler);
            final dev.turboism.core.event.RuntimeEventBroker.Owner owner = broker.admit("p");
            final AtomicBoolean reclaimed = new AtomicBoolean();
            retention.retain(new RetainedPluginGenerations.RetainedGeneration(
                    "p", CompletableFuture.completedFuture(null), owner, null, () -> true, () -> {
                        reclaimed.set(true);
                        return true;
                    }));
            // Intentionally assert nothing happens: an owner that never began closing must stay retained.
            Thread.sleep(200);
            assertFalse(reclaimed.get(), "an owner that never began closing must stay retained");
            owner.beginClosing();
            awaitTrue(reclaimed::get);
            awaitTrue(() -> retention.retainedCount() == 0);
        } finally {
            retention.retire(lane::shutdown);
            scheduler.shutdown();
            log.close();
        }
    }

    @Test
    void drainBarrierHoldsForGenerationsWithPendingStages() throws Exception {
        final PluginLifecycleLane lane = new PluginLifecycleLane(POLICY.toBounds());
        final KernelLog log = new KernelLog(temporary.resolve("logs/t5.log"));
        final RetainedPluginGenerations retention = new RetainedPluginGenerations(lane, POLICY.toBounds(), log);
        try {
            // An idle retained generation whose reclaim has unexecuted stages is not
            // inert: nothing is in flight, yet the barrier must still hold.
            final AtomicBoolean dormant = new AtomicBoolean();
            retention.retain(new RetainedPluginGenerations.RetainedGeneration(
                    "pending", CompletableFuture.completedFuture(null), null, null, dormant::get, dormant::get));
            retention.retain(new RetainedPluginGenerations.RetainedGeneration(
                    ShellManifest.ID, CompletableFuture.completedFuture(null), null, null, () -> true, () -> true));
            // Intentionally assert nothing happens: retained generation with unattempted cleanup stages holds barrier.
            Thread.sleep(200);
            assertFalse(
                    retention.drainedExcept(ShellManifest.ID),
                    "a retained generation with unattempted cleanup stages must hold the barrier");
            // The barrier's own generation is excluded from the drain check.
            assertTrue(retention.drainedExcept("pending"));
            dormant.set(true);
            awaitTrue(() -> retention.drainedExcept(ShellManifest.ID));
        } finally {
            retention.retire(lane::shutdown);
            log.close();
        }
    }

    @Test
    void failedReclaimIsRetriedAndDrainCallbackFiresOnceEmpty() throws Exception {
        final PluginLifecycleLane lane = new PluginLifecycleLane(POLICY.toBounds());
        final KernelLog log = new KernelLog(temporary.resolve("logs/t4.log"));
        final RetainedPluginGenerations retention = new RetainedPluginGenerations(lane, POLICY.toBounds(), log);
        try {
            final AtomicInteger attempts = new AtomicInteger();
            retention.retain(new RetainedPluginGenerations.RetainedGeneration(
                    "p",
                    CompletableFuture.completedFuture(null),
                    null,
                    null,
                    () -> true,
                    () -> attempts.incrementAndGet() >= 2));
            awaitTrue(() -> attempts.get() >= 2);
            awaitTrue(() -> retention.retainedCount() == 0);

            final CountDownLatch drained = new CountDownLatch(1);
            retention.retire(() -> drained.countDown());
            assertTrue(drained.await(5, TimeUnit.SECONDS));
        } finally {
            lane.shutdown();
            log.close();
        }
    }

    @Test
    void emptyQueueParksWatcherInWaitingStateWithoutTimedPolling() throws Exception {
        final PluginLifecycleLane lane = new PluginLifecycleLane(POLICY.toBounds());
        final KernelLog log = new KernelLog(temporary.resolve("logs/t-empty-waiting.log"));
        final RetainedPluginGenerations retention = new RetainedPluginGenerations(lane, POLICY.toBounds(), log);
        try {
            final Thread watcher = retention.watcherThread();
            assertEquals("turboism-plugin-retention", watcher.getName());
            awaitTrue(() -> watcher.getState() == Thread.State.WAITING);
            // Sample across multiple old 50ms scan intervals to prove the idle watcher never enters TIMED_WAITING.
            for (int sample = 0; sample < 15; sample++) {
                Thread.sleep(10);
                assertEquals(
                        Thread.State.WAITING,
                        watcher.getState(),
                        "idle retention watcher must park in WAITING rather than TIMED_WAITING");
            }

            final CountDownLatch drained = new CountDownLatch(1);
            retention.retire(drained::countDown);
            assertTrue(drained.await(5, TimeUnit.SECONDS));
            watcher.join(5_000);
            assertFalse(watcher.isAlive(), "watcher thread must exit once retired with an empty queue");
        } finally {
            lane.shutdown();
            log.close();
        }
    }

    @Test
    void asyncPrerequisitesParkWatcherInWaitingStateAndWakeOnAllEventPaths() throws Exception {
        final PluginLifecycleLane lane = new PluginLifecycleLane(POLICY.toBounds());
        final KernelLog log = new KernelLog(temporary.resolve("logs/t-all-events.log"));
        final RetainedPluginGenerations retention = new RetainedPluginGenerations(lane, POLICY.toBounds(), log);
        final dev.turboism.core.runtime.RuntimeScheduler scheduler = scheduler();
        try {
            final CompletableFuture<Void> worker = new CompletableFuture<>();

            final PluginGenerationGuard guard = new PluginGenerationGuard("p");
            final CountDownLatch guardEntered = new CountDownLatch(1);
            final CountDownLatch guardRelease = new CountDownLatch(1);
            final GuardedServiceFixtureHolder service = new GuardedServiceFixtureHolder(guardEntered, guardRelease);
            final dev.turboism.sdk.plugin.GuardedServiceFixture guarded =
                    guard.wrapForTesting(service, dev.turboism.sdk.plugin.GuardedServiceFixture.class);
            final Thread guardCaller = new Thread(() -> guarded.mutate("x"));
            guardCaller.start();
            assertTrue(guardEntered.await(5, TimeUnit.SECONDS));

            final dev.turboism.core.event.RuntimeEventBroker broker =
                    new dev.turboism.core.event.RuntimeEventBroker(scheduler);
            final dev.turboism.core.event.RuntimeEventBroker.Owner owner = broker.admit("p");
            owner.activate();
            final CountDownLatch deliveryEntered = new CountDownLatch(1);
            final CountDownLatch deliveryRelease = new CountDownLatch(1);
            broker.subscribe(owner.key(), TestRetentionEvent.class, event -> {
                deliveryEntered.countDown();
                try {
                    deliveryRelease.await(30, TimeUnit.SECONDS);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                }
            });
            broker.publishRuntime(new TestRetentionEvent());
            assertTrue(deliveryEntered.await(5, TimeUnit.SECONDS));

            final AtomicBoolean reclaimed = new AtomicBoolean();
            retention.retain(
                    new RetainedPluginGenerations.RetainedGeneration("p", worker, owner, guard, () -> true, () -> {
                        reclaimed.set(true);
                        return true;
                    }));

            final Thread watcher = retention.watcherThread();
            awaitTrue(() -> watcher.getState() == Thread.State.WAITING);
            for (int sample = 0; sample < 10; sample++) {
                Thread.sleep(10);
                assertEquals(
                        Thread.State.WAITING,
                        watcher.getState(),
                        "watcher waiting on async prerequisites must park in WAITING rather than TIMED_WAITING");
            }
            assertFalse(reclaimed.get());

            // 1. Complete worker future; guard and event delivery still block reclaim.
            worker.complete(null);
            awaitTrue(() -> watcher.getState() == Thread.State.WAITING);
            assertFalse(reclaimed.get());

            // 2. Release admitted SDK call; event delivery still blocks reclaim.
            guardRelease.countDown();
            guardCaller.join(5_000);
            awaitTrue(() -> watcher.getState() == Thread.State.WAITING);
            assertFalse(reclaimed.get());

            // 3. Begin closing owner while delivery is still running; still must wait for quiescence.
            owner.beginClosing();
            awaitTrue(() -> watcher.getState() == Thread.State.WAITING);
            assertFalse(reclaimed.get());

            // 4. Finish the in-flight event delivery; whenQuiesced callback wakes the watcher and reclaims.
            deliveryRelease.countDown();
            awaitTrue(reclaimed::get);
            awaitTrue(() -> retention.retainedCount() == 0);
        } finally {
            retention.retire(lane::shutdown);
            scheduler.shutdown();
            log.close();
        }
    }

    @Test
    void saturatedLaneRejectionRetriesAfterBackoff() throws Exception {
        final PluginLifecyclePolicy tightPolicy = new PluginLifecyclePolicy(
                1,
                1,
                Duration.ofSeconds(5),
                Duration.ofSeconds(5),
                Duration.ofSeconds(2),
                Duration.ofSeconds(5),
                Duration.ofMillis(20),
                Duration.ofMillis(30));
        final PluginLifecycleLane lane = new PluginLifecycleLane(tightPolicy.toBounds());
        final KernelLog log = new KernelLog(temporary.resolve("logs/t-rejected.log"));
        final RetainedPluginGenerations retention = new RetainedPluginGenerations(lane, tightPolicy.toBounds(), log);
        final CountDownLatch blockerStarted = new CountDownLatch(1);
        final CountDownLatch blockerRelease = new CountDownLatch(1);
        try {
            // Fill the single worker + single queue slot so the first retained dispatch is rejected.
            lane.submit("blocker-1", "hold", () -> {
                blockerStarted.countDown();
                blockerRelease.await(30, TimeUnit.SECONDS);
                return null;
            });
            assertTrue(blockerStarted.await(5, TimeUnit.SECONDS));
            lane.submit("blocker-2", "hold", () -> null);

            final AtomicBoolean reclaimed = new AtomicBoolean();
            retention.retain(new RetainedPluginGenerations.RetainedGeneration(
                    "p", CompletableFuture.completedFuture(null), null, null, () -> true, () -> {
                        reclaimed.set(true);
                        return true;
                    }));
            Thread.sleep(60);
            assertFalse(reclaimed.get(), "reclaim must wait while lane is saturated");

            blockerRelease.countDown();
            awaitTrue(reclaimed::get);
            awaitTrue(() -> retention.retainedCount() == 0);
        } finally {
            blockerRelease.countDown();
            retention.retire(lane::shutdown);
            log.close();
        }
    }

    private record TestRetentionEvent() implements dev.turboism.sdk.event.TurboismEvent {}

    private static void awaitTrue(final java.util.function.BooleanSupplier condition) {
        Await.condition("condition did not become true in time", condition, Duration.ofSeconds(10));
    }

    private static dev.turboism.core.runtime.RuntimeScheduler scheduler() {
        return RuntimeTestKit.scheduler(Clock.systemUTC(), 1, 4);
    }

    private static final class GuardedServiceFixtureHolder implements dev.turboism.sdk.plugin.GuardedServiceFixture {
        private final CountDownLatch entered;
        private final CountDownLatch release;

        private GuardedServiceFixtureHolder(final CountDownLatch entered, final CountDownLatch release) {
            this.entered = entered;
            this.release = release;
        }

        @Override
        public String mutate(final String value) {
            entered.countDown();
            try {
                release.await(30, TimeUnit.SECONDS);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            }
            return value;
        }

        @Override
        public GuardedServiceFixtureHolder child() {
            return this;
        }

        @Override
        public void close() {}
    }
}
