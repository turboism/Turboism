package dev.turboism.kernel.context;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.core.event.PluginEventBus;
import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.runtime.RuntimeScheduler;
import dev.turboism.performance.RuntimePerformanceEventPublisher;
import dev.turboism.performance.RuntimePerformanceProbeService;
import dev.turboism.permissions.PermissionChecker;
import dev.turboism.sdk.event.EventPriority;
import dev.turboism.sdk.performance.PerformanceSampleEvent;
import dev.turboism.sdk.plugin.DisposableScope;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.test.concurrent.Await;
import dev.turboism.testkit.RuntimeTestKit;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

@ResourceLock("chart-data-registry")
final class CorePluginPermissionScopedServicesTest {

    @Test
    void slowPerformanceSampleCallbackDoesNotBlockOtherPluginsOrEventPublisher() throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler, 64, ignored -> {}, ignored -> {});
        final RuntimeEventBroker.Owner ownerA = broker.admit("perf-slow-plugin");
        final RuntimeEventBroker.Owner ownerB = broker.admit("perf-fast-plugin");
        final RuntimeEventBroker.Owner ownerObserver = broker.admit("perf-event-observer");
        ownerA.activate();
        ownerB.activate();
        ownerObserver.activate();

        final RuntimePerformanceProbeService shared = new RuntimePerformanceProbeService(
                "runtime.performance", PermissionChecker.allowAll(), Clock.systemUTC());
        final RuntimePerformanceEventPublisher publisher =
                new RuntimePerformanceEventPublisher(shared, broker, scheduler);
        final DisposableScope scopeA = new DisposableScope();
        final DisposableScope scopeB = new DisposableScope();
        final CountDownLatch pluginABlocked = new CountDownLatch(1);
        final CountDownLatch releasePluginA = new CountDownLatch(1);
        final CountDownLatch pluginBSamples = new CountDownLatch(3);
        final CountDownLatch eventSamples = new CountDownLatch(1);

        try {
            final PluginEventBus observerBus =
                    new PluginEventBus(broker, ownerObserver.key(), PermissionChecker.allowAll());
            observerBus.subscribe(PerformanceSampleEvent.class, event -> eventSamples.countDown());

            final CorePluginPermissionScopedServices.ScopedPerformanceProbe probeA =
                    CorePluginPermissionScopedServices.ScopedPerformanceProbe.bind(
                            shared, scopeA, null, broker, ownerA.key());
            final CorePluginPermissionScopedServices.ScopedPerformanceProbe probeB =
                    CorePluginPermissionScopedServices.ScopedPerformanceProbe.bind(
                            shared, scopeB, null, broker, ownerB.key());

            probeA.sample(Duration.ofMillis(20), snapshot -> {
                pluginABlocked.countDown();
                try {
                    releasePluginA.await(5, TimeUnit.SECONDS);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                }
            });
            probeB.sample(Duration.ofMillis(20), snapshot -> pluginBSamples.countDown());

            assertTrue(pluginABlocked.await(3, TimeUnit.SECONDS), "slow plugin should receive its first sample");
            assertTrue(
                    pluginBSamples.await(3, TimeUnit.SECONDS),
                    "healthy plugin must keep receiving samples while slow plugin callback is blocked");
            assertTrue(
                    eventSamples.await(3, TimeUnit.SECONDS),
                    "RuntimePerformanceEventPublisher must keep publishing PerformanceSampleEvent while slow plugin is blocked");
        } finally {
            releasePluginA.countDown();
            scopeA.close();
            scopeB.close();
            publisher.close();
            shared.close();
            closeOwner(ownerA);
            closeOwner(ownerB);
            closeOwner(ownerObserver);
        }
    }

    @Test
    void throwingAndSlowPerformanceSampleCallbacksReportDiagnosticsWithExactOwnerAndOperationId() throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        final List<RuntimeEventBroker.DeliveryDiagnostic> diagnostics = new CopyOnWriteArrayList<>();
        final List<RuntimeEventBroker.SubscriberFailure> failures = new CopyOnWriteArrayList<>();
        final RuntimeEventBroker broker =
                new RuntimeEventBroker(scheduler, 64, diagnostics::add, failures::add, Duration.ofMillis(10));
        final RuntimeEventBroker.Owner ownerThrowing = broker.admit("perf-throwing-plugin");
        final RuntimeEventBroker.Owner ownerSlow = broker.admit("perf-slow-diag-plugin");
        ownerThrowing.activate();
        ownerSlow.activate();

        final RuntimePerformanceProbeService shared = new RuntimePerformanceProbeService(
                "runtime.performance", PermissionChecker.allowAll(), Clock.systemUTC());
        final DisposableScope scopeThrowing = new DisposableScope();
        final DisposableScope scopeSlow = new DisposableScope();
        final CountDownLatch slowWait = new CountDownLatch(1);
        final AtomicInteger throwingCalls = new AtomicInteger();
        final AtomicInteger slowCalls = new AtomicInteger();

        try {
            final CorePluginPermissionScopedServices.ScopedPerformanceProbe probeThrowing =
                    CorePluginPermissionScopedServices.ScopedPerformanceProbe.bind(
                            shared, scopeThrowing, null, broker, ownerThrowing.key());
            final CorePluginPermissionScopedServices.ScopedPerformanceProbe probeSlow =
                    CorePluginPermissionScopedServices.ScopedPerformanceProbe.bind(
                            shared, scopeSlow, null, broker, ownerSlow.key());

            probeThrowing.sample(Duration.ofMillis(20), snapshot -> {
                if (throwingCalls.incrementAndGet() == 1) {
                    throw new RuntimeException("perf sample callback boom");
                }
            });
            probeSlow.sample(Duration.ofMillis(20), snapshot -> {
                if (slowCalls.incrementAndGet() == 1) {
                    try {
                        slowWait.await(40, TimeUnit.MILLISECONDS);
                    } catch (InterruptedException interrupted) {
                        Thread.currentThread().interrupt();
                    }
                }
            });

            Await.condition(
                    "throwing performance sample callback must record failure attributed to ownerThrowing",
                    () -> failures.stream()
                            .anyMatch(f -> ownerThrowing.key().equals(f.owner())
                                    && CorePluginPermissionScopedServices.PERFORMANCE_SAMPLE_OPERATION_ID.equals(
                                            f.operationId())),
                    Duration.ofSeconds(3));
            Await.condition(
                    "slow performance sample callback must emit SUBSCRIBER_SLOW diagnostic attributed to ownerSlow",
                    () -> diagnostics.stream()
                            .anyMatch(d -> ownerSlow.key().equals(d.owner())
                                    && d.code() == RuntimeEventBroker.DeliveryDiagnostic.Code.SUBSCRIBER_SLOW),
                    Duration.ofSeconds(3));
        } finally {
            slowWait.countDown();
            scopeThrowing.close();
            scopeSlow.close();
            shared.close();
            closeOwner(ownerThrowing);
            closeOwner(ownerSlow);
        }
    }

    @Test
    void disposableScopeCloseAndOwnerRetirementSilencePendingPerformanceSamples() throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler, 64, ignored -> {}, ignored -> {});
        final RuntimeEventBroker.Owner ownerScoped = broker.admit("perf-scope-close");
        final RuntimeEventBroker.Owner ownerRetired = broker.admit("perf-owner-retire");
        ownerScoped.activate();
        ownerRetired.activate();

        final RuntimePerformanceProbeService shared = new RuntimePerformanceProbeService(
                "runtime.performance", PermissionChecker.allowAll(), Clock.systemUTC());
        final DisposableScope scopeClosed = new DisposableScope();
        final DisposableScope scopeRetired = new DisposableScope();
        final CountDownLatch firstScoped = new CountDownLatch(1);
        final CountDownLatch retiredBlocked = new CountDownLatch(1);
        final CountDownLatch releaseRetired = new CountDownLatch(1);
        final AtomicInteger scopedCount = new AtomicInteger();
        final AtomicInteger retiredCount = new AtomicInteger();

        try {
            final CorePluginPermissionScopedServices.ScopedPerformanceProbe probeScoped =
                    CorePluginPermissionScopedServices.ScopedPerformanceProbe.bind(
                            shared, scopeClosed, null, broker, ownerScoped.key());
            final CorePluginPermissionScopedServices.ScopedPerformanceProbe probeRetired =
                    CorePluginPermissionScopedServices.ScopedPerformanceProbe.bind(
                            shared, scopeRetired, null, broker, ownerRetired.key());

            final Registration regScoped = probeScoped.sample(Duration.ofMillis(15), snapshot -> {
                scopedCount.incrementAndGet();
                firstScoped.countDown();
            });
            probeRetired.sample(Duration.ofMillis(15), snapshot -> {
                final int call = retiredCount.incrementAndGet();
                if (call == 1) {
                    retiredBlocked.countDown();
                    try {
                        releaseRetired.await(5, TimeUnit.SECONDS);
                    } catch (InterruptedException interrupted) {
                        Thread.currentThread().interrupt();
                    }
                }
            });

            assertTrue(firstScoped.await(3, TimeUnit.SECONDS), "scoped plugin should receive initial sample");
            scopeClosed.close();
            regScoped.close();
            final int countAfterScopeClose = scopedCount.get();

            assertTrue(retiredBlocked.await(3, TimeUnit.SECONDS), "retired plugin should enter first sample");
            // Let additional samples enqueue behind the blocked first delivery, then retire the owner.
            final CountDownLatch waitEnqueue = new CountDownLatch(1);
            waitEnqueue.await(60, TimeUnit.MILLISECONDS);
            ownerRetired.beginClosing();
            releaseRetired.countDown();
            ownerRetired.awaitQuiescence(Duration.ofSeconds(2));
            ownerRetired.close();

            broker.awaitPendingDeliveries(Duration.ofSeconds(2));
            assertEquals(
                    1,
                    retiredCount.get(),
                    "queued performance samples must not execute after owner enters closing/retirement");
            assertFalse(
                    scopedCount.get() > countAfterScopeClose + 1,
                    "closed DisposableScope must stop delivering subsequent performance samples");
        } finally {
            releaseRetired.countDown();
            scopeClosed.close();
            scopeRetired.close();
            shared.close();
            closeOwner(ownerScoped);
            closeOwner(ownerRetired);
        }
    }

    @Test
    void synchronousOnlyFallbackRetriesUnknownOwnerWhileAsyncBrokerRejectsRetiredOwner() throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        final RuntimeEventBroker asyncBroker = new RuntimeEventBroker(scheduler, 64, ignored -> {}, ignored -> {});
        final RuntimeEventBroker syncBroker = RuntimeEventBroker.synchronousOnly();
        final RuntimeEventBroker.Owner foreignOwner = asyncBroker.admit("perf-sync-fallback");
        foreignOwner.activate();

        final RuntimePerformanceProbeService shared = new RuntimePerformanceProbeService(
                "runtime.performance", PermissionChecker.allowAll(), Clock.systemUTC());
        final DisposableScope syncScope = new DisposableScope();
        final DisposableScope asyncScope = new DisposableScope();
        final CountDownLatch delivered = new CountDownLatch(1);

        try {
            // Confirm the foreign owner key is unknown to syncBroker so subscribeDelivery exercises its retry branch.
            assertThrows(
                    IllegalStateException.class,
                    () -> syncBroker.subscribeInternal(
                            foreignOwner.key(),
                            PerformanceSampleEvent.class,
                            EventPriority.NORMAL,
                            CorePluginPermissionScopedServices.PERFORMANCE_SAMPLE_OPERATION_ID,
                            ignored -> {}));

            final CorePluginPermissionScopedServices.ScopedPerformanceProbe syncProbe =
                    CorePluginPermissionScopedServices.ScopedPerformanceProbe.bind(
                            shared, syncScope, null, syncBroker, foreignOwner.key());
            syncProbe.sample(Duration.ofMillis(15), snapshot -> delivered.countDown());

            assertTrue(
                    delivered.await(3, TimeUnit.SECONDS),
                    "synchronousOnly broker must fall back to pluginOwner(pluginId) and deliver snapshots");

            closeOwner(foreignOwner);
            final CorePluginPermissionScopedServices.ScopedPerformanceProbe asyncProbe =
                    CorePluginPermissionScopedServices.ScopedPerformanceProbe.bind(
                            shared, asyncScope, null, asyncBroker, foreignOwner.key());
            assertThrows(
                    IllegalStateException.class,
                    () -> asyncProbe.sample(Duration.ofMillis(15), snapshot -> {}),
                    "async broker must reject retired owner key without falling back to pluginOwner(pluginId)");
        } finally {
            syncScope.close();
            asyncScope.close();
            shared.close();
            closeOwner(foreignOwner);
        }
    }

    private static void closeOwner(final RuntimeEventBroker.Owner owner) {
        owner.beginClosing();
        owner.awaitQuiescence(Duration.ofSeconds(2));
        owner.close();
    }
}
