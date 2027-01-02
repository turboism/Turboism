package dev.turboism.adapter.cubism.command.export;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.runtime.RuntimeScheduler;
import dev.turboism.sdk.cubism.modeling.ImportLifecycleEvent;
import dev.turboism.testkit.RuntimeTestKit;
import java.io.File;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

class ImportLifecycleCoordinatorTest {

    @Test
    void publishesFourPhasesInOrderOnSuccessAndIdempotentlyIgnoresSecondComplete() throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            final ImportLifecycleCoordinator coordinator = new ImportLifecycleCoordinator(broker);
            final List<String> phases = new CopyOnWriteArrayList<>();
            final CountDownLatch settled = new CountDownLatch(1);
            final var owner = broker.pluginOwner("test.import");

            broker.subscribe(owner, ImportLifecycleEvent.BeforeVeto.class, e -> phases.add("BeforeVeto"));
            broker.subscribe(owner, ImportLifecycleEvent.Before.class, e -> phases.add("Before"));
            broker.subscribe(owner, ImportLifecycleEvent.On.class, e -> phases.add("On"));
            broker.subscribe(owner, ImportLifecycleEvent.After.class, e -> {
                phases.add("After:" + e.succeeded());
                settled.countDown();
            });

            final ImportLifecycleEvent.Descriptor descriptor = new ImportLifecycleEvent.Descriptor(
                    ImportLifecycleEvent.Kind.MODEL_PART_PACKAGE,
                    ImportLifecycleEvent.Origin.SDK_FILE_COMMAND,
                    Optional.of("doc-1"),
                    Optional.of("model-1"),
                    Optional.of("eyes.cmp3"),
                    Optional.of("file.importModelPartPackage"),
                    false);

            final ImportLifecycleCoordinator.Invocation invocation = coordinator.begin(descriptor);
            assertFalse(invocation.isCancelled());
            assertEquals(List.of("BeforeVeto", "Before"), phases);

            coordinator.complete(invocation, true, Optional.empty());
            coordinator.complete(invocation, false, Optional.of("duplicate-ignored"));
            assertTrue(settled.await(2, TimeUnit.SECONDS));
            assertEquals(List.of("BeforeVeto", "Before", "On", "After:true"), phases);
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void cancellingBeforeVetoShortCircuitsAndRejectsOutOfScopeAndCrossThreadCancel() throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            final ImportLifecycleCoordinator coordinator = new ImportLifecycleCoordinator(broker);
            final List<String> phases = new CopyOnWriteArrayList<>();
            final AtomicReference<ImportLifecycleEvent.BeforeVeto> escaped = new AtomicReference<>();
            final AtomicReference<Throwable> crossThreadError = new AtomicReference<>();

            broker.subscribe(broker.pluginOwner("test.veto.first"), ImportLifecycleEvent.BeforeVeto.class, e -> {
                phases.add("BeforeVeto:1");
                escaped.set(e);
                final Thread worker = new Thread(() -> {
                    try {
                        e.cancel("cross-thread");
                    } catch (Throwable thrown) {
                        crossThreadError.set(thrown);
                    }
                });
                worker.start();
                try {
                    worker.join(2_000L);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                }
                e.cancel("policy-blocked");
            });
            broker.subscribe(
                    broker.pluginOwner("test.veto.second"),
                    ImportLifecycleEvent.BeforeVeto.class,
                    e -> phases.add("BeforeVeto:2"));
            final var obs = broker.pluginOwner("test.observe");
            broker.subscribe(obs, ImportLifecycleEvent.Before.class, e -> phases.add("Before"));
            broker.subscribe(obs, ImportLifecycleEvent.On.class, e -> phases.add("On"));
            broker.subscribe(obs, ImportLifecycleEvent.After.class, e -> phases.add("After"));

            final ImportLifecycleEvent.Descriptor descriptor = new ImportLifecycleEvent.Descriptor(
                    ImportLifecycleEvent.Kind.MOTION,
                    ImportLifecycleEvent.Origin.SDK_FILE_COMMAND,
                    Optional.of("doc-1"),
                    Optional.of("model-1"),
                    Optional.of("idle.motion3.json"),
                    Optional.of("file.importMotion"),
                    true);

            final ImportLifecycleCoordinator.Invocation invocation = coordinator.begin(descriptor);
            assertTrue(invocation.isCancelled());
            assertEquals(Optional.of("policy-blocked"), invocation.cancellationReason());
            assertTrue(
                    crossThreadError.get() instanceof IllegalStateException,
                    () -> "Expected IllegalStateException for cross-thread cancel, got: " + crossThreadError.get());

            // Settling a cancelled invocation must remain a strict no-op.
            coordinator.complete(invocation, false, Optional.of("ignored"));
            // Escaped BeforeVeto reference must reject cancel() outside the callback scope.
            assertThrows(IllegalStateException.class, () -> escaped.get().cancel("late"));

            assertEquals(List.of("BeforeVeto:1"), phases);
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void failureSettlementSkipsOnAndPublishesAfterWithFailureSummaryAndSanitizedSourceName() throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            final ImportLifecycleCoordinator coordinator = new ImportLifecycleCoordinator(broker);
            final List<ImportLifecycleEvent> received = new CopyOnWriteArrayList<>();
            final CountDownLatch settled = new CountDownLatch(1);
            final var obs = broker.pluginOwner("test.observe");

            broker.subscribe(obs, ImportLifecycleEvent.On.class, received::add);
            broker.subscribe(obs, ImportLifecycleEvent.After.class, e -> {
                received.add(e);
                settled.countDown();
            });

            final ImportLifecycleEvent.Descriptor descriptor = new ImportLifecycleEvent.Descriptor(
                    ImportLifecycleEvent.Kind.CSV_PARAMETER_VALUES,
                    ImportLifecycleEvent.Origin.SDK_FILE_COMMAND,
                    Optional.of("doc-2"),
                    Optional.of("model-2"),
                    Optional.empty(),
                    Optional.of("file.csvImportModelIdsParameter"),
                    true);

            final ImportLifecycleCoordinator.Invocation invocation = coordinator.begin(descriptor);
            coordinator.complete(invocation, false, Optional.of("FAILED"), Optional.of("/secret/user/dir/params.csv"));

            assertTrue(settled.await(2, TimeUnit.SECONDS));
            assertEquals(1, received.size());
            final ImportLifecycleEvent.After after = (ImportLifecycleEvent.After) received.get(0);
            assertFalse(after.succeeded());
            assertEquals(Optional.of("FAILED"), after.failureSummary());
            assertEquals(Optional.of("params.csv"), after.descriptor().sourceName());
            assertTrue(after.descriptor().destructiveReplace());
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void observationalBeforeFailureIsIsolatedAndActiveScopeTracksNesting() {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            final ImportLifecycleCoordinator coordinator = new ImportLifecycleCoordinator(broker);
            final var obs = broker.pluginOwner("test.observe");
            broker.subscribe(obs, ImportLifecycleEvent.Before.class, e -> {
                throw new IllegalStateException("observer-boom");
            });

            final ImportLifecycleEvent.Descriptor descriptor = new ImportLifecycleEvent.Descriptor(
                    ImportLifecycleEvent.Kind.CSV_MODEL_IDS,
                    ImportLifecycleEvent.Origin.SDK_FILE_COMMAND,
                    Optional.empty(),
                    Optional.empty(),
                    Optional.of("ids.csv"),
                    Optional.of("file.csvImportModelIds"),
                    false);

            final ImportLifecycleCoordinator.Invocation invocation = coordinator.begin(descriptor);
            assertFalse(invocation.isCancelled());
            assertFalse(coordinator.isActiveOnCurrentThread());
            final String inside = coordinator.runWithinActiveScope(() -> {
                assertTrue(coordinator.isActiveOnCurrentThread());
                return coordinator.runWithinActiveScope(() -> {
                    assertTrue(coordinator.isActiveOnCurrentThread());
                    return "nested";
                });
            });
            assertEquals("nested", inside);
            assertFalse(coordinator.isActiveOnCurrentThread());
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void sanitizesSourceNamesAndRejectsPathSeparatorsInDescriptor() {
        assertEquals(
                Optional.of("scene.can3"),
                ImportLifecycleCoordinator.sanitizeSourceName(Path.of("/tmp/secret/scene.can3")));
        assertEquals(
                Optional.of("parts.cmp3"),
                ImportLifecycleCoordinator.sanitizeSourceName(new File("C:\\users\\alice\\parts.cmp3")));
        assertEquals(Optional.empty(), ImportLifecycleCoordinator.sanitizeSourceName("   "));

        assertThrows(
                IllegalArgumentException.class,
                () -> new ImportLifecycleEvent.Descriptor(
                        ImportLifecycleEvent.Kind.MODEL_PART_PACKAGE,
                        ImportLifecycleEvent.Origin.SDK_PART_PACKAGE_SERVICE,
                        Optional.empty(),
                        Optional.empty(),
                        Optional.of("/tmp/leak.cmp3"),
                        Optional.empty(),
                        false));
        assertThrows(
                IllegalArgumentException.class,
                () -> new ImportLifecycleEvent.Descriptor(
                        ImportLifecycleEvent.Kind.MODEL_PART_PACKAGE,
                        ImportLifecycleEvent.Origin.SDK_PART_PACKAGE_SERVICE,
                        Optional.empty(),
                        Optional.empty(),
                        Optional.of("C:\\secret\\leak.cmp3"),
                        Optional.empty(),
                        false));
    }

    @Test
    void detachedBeginDoesNotPublishOrphanedOnOrAfterIfBrokerAttachedLater() throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try {
            final ImportLifecycleCoordinator coordinator = new ImportLifecycleCoordinator();
            final ImportLifecycleEvent.Descriptor descriptor = new ImportLifecycleEvent.Descriptor(
                    ImportLifecycleEvent.Kind.CSV_MODEL_IDS,
                    ImportLifecycleEvent.Origin.SDK_FILE_COMMAND,
                    Optional.of("doc-detached"),
                    Optional.of("model-detached"),
                    Optional.of("ids.csv"),
                    Optional.of("file.csvImportModelIds"),
                    false);

            final ImportLifecycleCoordinator.Invocation detached = coordinator.begin(descriptor);
            assertFalse(detached.isCancelled());
            assertFalse(detached.isBeforePublished());

            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            final List<String> phases = new CopyOnWriteArrayList<>();
            final CountDownLatch secondSettled = new CountDownLatch(1);
            final var owner = broker.pluginOwner("test.import.detached");
            broker.subscribe(owner, ImportLifecycleEvent.BeforeVeto.class, e -> phases.add("BeforeVeto"));
            broker.subscribe(owner, ImportLifecycleEvent.Before.class, e -> phases.add("Before"));
            broker.subscribe(owner, ImportLifecycleEvent.On.class, e -> phases.add("On"));
            broker.subscribe(owner, ImportLifecycleEvent.After.class, e -> {
                phases.add("After:" + e.succeeded());
                secondSettled.countDown();
            });

            coordinator.attachEventBroker(broker);
            coordinator.complete(detached, true, Optional.empty());

            // Subsequent invocation after attachment publishes all 4 phases cleanly with no orphaned events ahead of
            // it.
            final ImportLifecycleCoordinator.Invocation attached = coordinator.begin(descriptor);
            assertTrue(attached.isBeforePublished());
            coordinator.complete(attached, true, Optional.empty());
            assertTrue(secondSettled.await(2, TimeUnit.SECONDS));
            assertEquals(List.of("BeforeVeto", "Before", "On", "After:true"), phases);
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void activeScopeRemainsIsolatedFromOtherLifecycleScopesOnSameThread() {
        final ImportLifecycleCoordinator coordinator = new ImportLifecycleCoordinator();
        final FourPhaseLifecycleSupport.ActiveScope siblingScope = new FourPhaseLifecycleSupport.ActiveScope();

        assertFalse(coordinator.isActiveOnCurrentThread());
        assertFalse(siblingScope.isActiveOnCurrentThread());

        final String result = coordinator.runWithinActiveScope(() -> {
            assertTrue(coordinator.isActiveOnCurrentThread());
            assertFalse(siblingScope.isActiveOnCurrentThread());
            return siblingScope.runWithinActiveScope(() -> {
                assertTrue(coordinator.isActiveOnCurrentThread());
                assertTrue(siblingScope.isActiveOnCurrentThread());
                return "isolated";
            });
        });

        assertEquals("isolated", result);
        assertFalse(coordinator.isActiveOnCurrentThread());
        assertFalse(siblingScope.isActiveOnCurrentThread());
    }
}
