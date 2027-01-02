package dev.turboism.core.event;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.core.runtime.RuntimeScheduler;
import dev.turboism.sdk.cubism.backup.BackupCompletedEvent;
import dev.turboism.sdk.event.EventPriority;
import dev.turboism.sdk.event.EventThreadAffinity;
import dev.turboism.sdk.event.TurboismEvent;
import dev.turboism.testkit.RuntimeTestKit;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import org.junit.jupiter.api.Test;

/**
 * Regression coverage for the retained-observation consistency guarantees across an eviction.
 *
 * <p>Both cases interleave a retained publication with {@code publishRuntimeEvictingRetained} using
 * latches (never sleeps), so the ordering that used to leak a stale snapshot is reproduced
 * deterministically: the eviction lands while the stale snapshot is still between "retained" and
 * "executed".
 */
final class RetainedEventEvictionConsistencyTest {

    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-08-23T00:00:00Z"), ZoneOffset.UTC);
    private static final String RETENTION_KEY = "surface-1";
    private static final long EVICTED_COMPLETION_MILLIS = 1L;
    private static final long LIVE_COMPLETION_MILLIS = 2L;

    @Test
    void retainedPublishThatCrossesAnEvictionNeverReachesSubscribers() throws Exception {
        final RuntimeScheduler scheduler = scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            final RuntimeEventBroker.Owner owner = broker.admit("dev.example.retained-publish-evict-race");
            final CountDownLatch publishInFlight = new CountDownLatch(1);
            final CountDownLatch releasePublish = new CountDownLatch(1);
            final AtomicReference<Thread> publishingThread = new AtomicReference<>();
            final List<Long> delivered = new CopyOnWriteArrayList<>();

            broker.subscribe(
                    owner.key(), BackupCompletedEvent.class, event -> delivered.add(event.completedAtMillis()));
            owner.activate();
            // Delivery authorization is the only injectable seam between retaining a live snapshot
            // and admitting it into the owner mailbox; stalling the publisher there reproduces the
            // publish-versus-evict interleaving deterministically.
            broker.bindOwnerPermissions(owner.key(), (permission, operation) -> {
                if (Thread.currentThread() == publishingThread.get()) {
                    publishInFlight.countDown();
                    await(releasePublish);
                }
            });

            final Thread publisher = new Thread(
                    () -> broker.publishRuntimeRetained(backupCompleted(EVICTED_COMPLETION_MILLIS), RETENTION_KEY),
                    "retained-publisher");
            publishingThread.set(publisher);
            publisher.start();
            assertTrue(
                    publishInFlight.await(5, TimeUnit.SECONDS),
                    "publisher must stall inside delivery authorization before its snapshot is enqueued");

            broker.publishRuntimeEvictingRetained(backupCompleted(LIVE_COMPLETION_MILLIS), RETENTION_KEY);
            releasePublish.countDown();
            publisher.join(TimeUnit.SECONDS.toMillis(5));
            assertFalse(publisher.isAlive(), "stalled publisher must finish once the eviction completed");

            broker.awaitPendingDeliveries(Duration.ofSeconds(5));
            assertEquals(
                    List.of(LIVE_COMPLETION_MILLIS),
                    delivered,
                    "a live retained snapshot whose eviction landed before it was admitted must never be delivered");
            assertEquals(
                    0,
                    broker.retainedSequenceCount(owner.key()),
                    "the dropped snapshot must not leave a claimed retained sequence behind");
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void retainedSnapshotAlreadyHandedToTheUiThreadIsSuppressedAfterItsKeyIsEvicted() throws Exception {
        final RuntimeScheduler scheduler = scheduler();
        try {
            final BlockingQueue<Runnable> uiTurns = new LinkedBlockingQueue<>();
            final RuntimeEventBroker broker = new RuntimeEventBroker(
                    scheduler,
                    64,
                    ignored -> {},
                    ignored -> {},
                    Duration.ofSeconds(1),
                    (label, task) -> uiTurns.add(task));
            final RuntimeEventBroker.Owner owner = broker.admit("dev.example.retained-ui-evict");
            final List<String> observed = new CopyOnWriteArrayList<>();

            broker.subscribe(
                    owner.key(),
                    Snapshot.class,
                    EventPriority.NORMAL,
                    EventThreadAffinity.UI,
                    event -> observed.add(event.value()));
            owner.activate();

            broker.publishRuntimeRetained(new Snapshot("stale"), RETENTION_KEY);
            final Runnable staleTurn = uiTurns.poll(5, TimeUnit.SECONDS);
            assertNotNull(staleTurn, "the retained snapshot must be handed off to the UI thread");

            // The eviction and the live replacement are admitted while the hand-off is still un-run,
            // so the captured turn is the only remaining place the stale snapshot could run.
            broker.publishRuntimeEvictingRetained(new Snapshot("closed"), RETENTION_KEY);

            staleTurn.run();
            runPendingUiTurns(uiTurns);

            assertEquals(
                    List.of("closed"),
                    observed,
                    "a retained snapshot evicted before its UI turn must not run, and the live replacement must");
            assertEquals(
                    0,
                    broker.retainedSequenceCount(owner.key()),
                    "the evicted snapshot must not stay claimed on the route");
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void evictionRejectsEverySnapshotOfTheKeyLifetimeWhileARetainAfterItStartsAFreshOne() {
        final RuntimeScheduler scheduler = scheduler();
        try {
            final RuntimeEventRetainedStore store = retainedStore(scheduler);
            final RetainedEventKey key = RetainedEventKey.of(Snapshot.class, RETENTION_KEY);

            final RuntimeEventRetainedStore.RetainedRuntimeEvent first =
                    store.retain(key, new Snapshot("stale"), false);
            final BooleanSupplier staleGuard = first.stillRetained();
            final RuntimeEventRetainedStore.RetainedRuntimeEvent second =
                    store.retain(key, new Snapshot("newer"), false);

            assertTrue(second.sequence() > first.sequence(), "each publication must take a strictly newer sequence");
            assertTrue(
                    staleGuard.getAsBoolean(),
                    "a newer snapshot of the same key lifetime must not invalidate the older one by itself");
            assertSame(
                    first.epoch(),
                    second.epoch(),
                    "snapshots of one key lifetime must share the epoch an eviction flips");

            store.evict(key);
            assertFalse(
                    staleGuard.getAsBoolean(),
                    "evicting the key lifetime must reject the superseded older snapshot too");
            assertFalse(second.stillRetained().getAsBoolean(), "evicting must reject the evicted snapshot itself");

            final RuntimeEventRetainedStore.RetainedRuntimeEvent reRetained =
                    store.retain(key, new Snapshot("closed"), false);
            assertTrue(
                    reRetained.stillRetained().getAsBoolean(),
                    "a retain after an eviction must start a fresh key lifetime that is not rejected");
            assertNotSame(first.epoch(), reRetained.epoch(), "the fresh lifetime must not reuse the evicted epoch");
            assertFalse(
                    staleGuard.getAsBoolean(),
                    "a late snapshot of the evicted key lifetime must stay rejected after the re-retain");
        } finally {
            scheduler.shutdown();
        }
    }

    /** Builds the store over throwaway collaborators; retained admission is exercised through the broker tests. */
    private static RuntimeEventRetainedStore retainedStore(final RuntimeScheduler scheduler) {
        final EventSubscriptionRegistry registry = new EventSubscriptionRegistry();
        final EventDeliveryDiagnostics diagnostics = new EventDeliveryDiagnostics(ignored -> {}, Duration.ofSeconds(5));
        final EventOwnerGenerations generations = new EventOwnerGenerations(scheduler, 64, diagnostics);
        final PublicEventRouteCatalog publicRoutes = new PublicEventRouteCatalog();
        return new RuntimeEventRetainedStore(
                registry,
                generations,
                new EventDeliveryPipeline(scheduler, generations, registry, diagnostics, publicRoutes, null),
                publicRoutes);
    }

    /** Runs every hand-off the turn already posted; posting happens inline, so polling stays non-blocking. */
    private static void runPendingUiTurns(final BlockingQueue<Runnable> uiTurns) {
        Runnable next = uiTurns.poll();
        while (next != null) {
            next.run();
            next = uiTurns.poll();
        }
    }

    private static BackupCompletedEvent backupCompleted(final long completedAtMillis) {
        return new BackupCompletedEvent(completedAtMillis, List.of(), List.of());
    }

    private static void await(final CountDownLatch latch) {
        boolean interrupted = false;
        while (true) {
            try {
                latch.await();
                break;
            } catch (InterruptedException ignored) {
                interrupted = true;
            }
        }
        if (interrupted) {
            Thread.currentThread().interrupt();
        }
    }

    private static RuntimeScheduler scheduler() {
        return RuntimeTestKit.scheduler(CLOCK, 1, 8);
    }

    /** Test-only retained observation carrying the single value a UI-affinity route observes. */
    record Snapshot(String value) implements TurboismEvent {}
}
