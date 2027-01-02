package dev.turboism.adapter.cubism.lifecycle;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.command.export.ImportLifecycleCoordinator;
import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.runtime.RuntimeScheduler;
import dev.turboism.sdk.cubism.export.ExportLifecycleEvent;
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

class ExportLifecycleCoordinatorTest {

    @Test
    void publishesFourPhasesInOrderOnSuccessAndIdempotentlyIgnoresSecondComplete() throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            final ExportLifecycleCoordinator coordinator = new ExportLifecycleCoordinator(broker);
            final List<String> phases = new CopyOnWriteArrayList<>();
            final CountDownLatch settled = new CountDownLatch(1);
            final var owner = broker.pluginOwner("test.export");

            broker.subscribe(owner, ExportLifecycleEvent.BeforeVeto.class, e -> phases.add("BeforeVeto"));
            broker.subscribe(owner, ExportLifecycleEvent.Before.class, e -> phases.add("Before"));
            broker.subscribe(owner, ExportLifecycleEvent.On.class, e -> phases.add("On"));
            broker.subscribe(owner, ExportLifecycleEvent.After.class, e -> {
                phases.add("After:" + e.succeeded());
                settled.countDown();
            });

            final ExportLifecycleEvent.Descriptor descriptor = new ExportLifecycleEvent.Descriptor(
                    ExportLifecycleEvent.Kind.EMBEDDED_MODEL,
                    ExportLifecycleEvent.Origin.SDK_FILE_COMMAND,
                    Optional.of("doc-1"),
                    Optional.of("model-1"),
                    Optional.of("character.moc3"),
                    Optional.of("file.exportEmbeddedModel"));

            final ExportLifecycleCoordinator.Invocation invocation = coordinator.begin(descriptor);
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
    void cancellingBeforeVetoShortCircuitsAndPublishesNoSubsequentPhases() {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            final ExportLifecycleCoordinator coordinator = new ExportLifecycleCoordinator(broker);
            final List<String> phases = new CopyOnWriteArrayList<>();
            final AtomicReference<ExportLifecycleEvent.BeforeVeto> escaped = new AtomicReference<>();

            broker.subscribe(broker.pluginOwner("test.veto.first"), ExportLifecycleEvent.BeforeVeto.class, e -> {
                phases.add("BeforeVeto:1");
                escaped.set(e);
                e.cancel("policy-blocked");
            });
            broker.subscribe(
                    broker.pluginOwner("test.veto.second"),
                    ExportLifecycleEvent.BeforeVeto.class,
                    e -> phases.add("BeforeVeto:2"));
            final var obs = broker.pluginOwner("test.observe");
            broker.subscribe(obs, ExportLifecycleEvent.Before.class, e -> phases.add("Before"));
            broker.subscribe(obs, ExportLifecycleEvent.On.class, e -> phases.add("On"));
            broker.subscribe(obs, ExportLifecycleEvent.After.class, e -> phases.add("After"));

            final ExportLifecycleEvent.Descriptor descriptor = new ExportLifecycleEvent.Descriptor(
                    ExportLifecycleEvent.Kind.MODEL_PNG,
                    ExportLifecycleEvent.Origin.SDK_PARAMETERIZED_COMMAND,
                    Optional.of("doc-1"),
                    Optional.of("model-1"),
                    Optional.of("preview.png"),
                    Optional.of("export.modelAsPng"));

            final ExportLifecycleCoordinator.Invocation invocation = coordinator.begin(descriptor);
            assertTrue(invocation.isCancelled());
            assertEquals(Optional.of("policy-blocked"), invocation.cancellationReason());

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
    void failureSettlementSkipsOnAndPublishesAfterWithFailureSummaryAndSanitizedTargetName() throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            final ExportLifecycleCoordinator coordinator = new ExportLifecycleCoordinator(broker);
            final List<ExportLifecycleEvent> received = new CopyOnWriteArrayList<>();
            final CountDownLatch settled = new CountDownLatch(1);
            final var obs = broker.pluginOwner("test.observe");

            broker.subscribe(obs, ExportLifecycleEvent.On.class, received::add);
            broker.subscribe(obs, ExportLifecycleEvent.After.class, e -> {
                received.add(e);
                settled.countDown();
            });

            final ExportLifecycleEvent.Descriptor descriptor = new ExportLifecycleEvent.Descriptor(
                    ExportLifecycleEvent.Kind.EMBEDDED_MODEL,
                    ExportLifecycleEvent.Origin.PROTECTED_EXPORT_ORCHESTRATOR,
                    Optional.of("doc-2"),
                    Optional.of("model-2"),
                    Optional.empty(),
                    Optional.empty());

            final ExportLifecycleCoordinator.Invocation invocation = coordinator.begin(descriptor);
            coordinator.complete(
                    invocation,
                    false,
                    Optional.of("validation.failed"),
                    Optional.of("/secret/user/dir/exported_model.moc3"));

            assertTrue(settled.await(2, TimeUnit.SECONDS));
            assertEquals(1, received.size());
            final ExportLifecycleEvent.After after = (ExportLifecycleEvent.After) received.get(0);
            assertFalse(after.succeeded());
            assertEquals(Optional.of("validation.failed"), after.failureSummary());
            assertEquals(Optional.of("exported_model.moc3"), after.descriptor().targetName());
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void sanitizesTargetNamesAndRejectsFullPathsInDescriptor() {
        assertEquals(
                Optional.of("out.png"), ExportLifecycleCoordinator.sanitizeTargetName(Path.of("/tmp/secret/out.png")));
        assertEquals(
                Optional.of("model.moc3"),
                ExportLifecycleCoordinator.sanitizeTargetName(new File("C:\\users\\alice\\model.moc3")));
        assertEquals(Optional.empty(), ExportLifecycleCoordinator.sanitizeTargetName("   "));

        assertThrows(
                IllegalArgumentException.class,
                () -> new ExportLifecycleEvent.Descriptor(
                        ExportLifecycleEvent.Kind.MODEL_PNG,
                        ExportLifecycleEvent.Origin.SDK_PARAMETERIZED_COMMAND,
                        Optional.empty(),
                        Optional.empty(),
                        Optional.of("/tmp/leak.png"),
                        Optional.empty()));
    }

    @Test
    void importAndExportActiveScopesRemainIsolatedOnSameThread() {
        final ExportLifecycleCoordinator exportCoordinator = new ExportLifecycleCoordinator();
        final ImportLifecycleCoordinator importCoordinator = new ImportLifecycleCoordinator();

        assertFalse(exportCoordinator.isActiveOnCurrentThread());
        assertFalse(importCoordinator.isActiveOnCurrentThread());

        final String exportOuter = exportCoordinator.runWithinActiveScope(() -> {
            assertTrue(exportCoordinator.isActiveOnCurrentThread());
            assertFalse(importCoordinator.isActiveOnCurrentThread());
            final String importInner = importCoordinator.runWithinActiveScope(() -> {
                assertTrue(exportCoordinator.isActiveOnCurrentThread());
                assertTrue(importCoordinator.isActiveOnCurrentThread());
                return "both-active";
            });
            assertEquals("both-active", importInner);
            assertTrue(exportCoordinator.isActiveOnCurrentThread());
            assertFalse(importCoordinator.isActiveOnCurrentThread());
            return "export-outer";
        });

        assertEquals("export-outer", exportOuter);
        assertFalse(exportCoordinator.isActiveOnCurrentThread());
        assertFalse(importCoordinator.isActiveOnCurrentThread());

        final String importOuter = importCoordinator.runWithinActiveScope(() -> {
            assertTrue(importCoordinator.isActiveOnCurrentThread());
            assertFalse(exportCoordinator.isActiveOnCurrentThread());
            final String exportInner = exportCoordinator.runWithinActiveScope(() -> {
                assertTrue(importCoordinator.isActiveOnCurrentThread());
                assertTrue(exportCoordinator.isActiveOnCurrentThread());
                return "nested-export";
            });
            assertEquals("nested-export", exportInner);
            assertTrue(importCoordinator.isActiveOnCurrentThread());
            assertFalse(exportCoordinator.isActiveOnCurrentThread());
            return "import-outer";
        });

        assertEquals("import-outer", importOuter);
        assertFalse(exportCoordinator.isActiveOnCurrentThread());
        assertFalse(importCoordinator.isActiveOnCurrentThread());
    }

    @Test
    void detachedBeginMarksBeforePublishedWhileBeginDeferredDoesNot() {
        final ExportLifecycleCoordinator coordinator = new ExportLifecycleCoordinator();
        final ExportLifecycleEvent.Descriptor descriptor = new ExportLifecycleEvent.Descriptor(
                ExportLifecycleEvent.Kind.EMBEDDED_MODEL,
                ExportLifecycleEvent.Origin.SDK_FILE_COMMAND,
                Optional.of("doc-detached"),
                Optional.of("model-detached"),
                Optional.of("detached.moc3"),
                Optional.of("file.exportEmbeddedModel"));

        final ExportLifecycleCoordinator.Invocation eager = coordinator.begin(descriptor);
        assertFalse(eager.isCancelled());
        assertTrue(eager.isBeforePublished());
        assertFalse(coordinator.activateBefore(eager));

        final ExportLifecycleCoordinator.Invocation deferred = coordinator.beginDeferred(descriptor);
        assertFalse(deferred.isCancelled());
        assertFalse(deferred.isBeforePublished());
        assertTrue(coordinator.activateBefore(deferred));
        assertTrue(deferred.isBeforePublished());
        assertFalse(coordinator.activateBefore(deferred));
        assertFalse(coordinator.activateBefore(null));
    }

    @Test
    void beginDeferredAndActivateBeforeIsIdempotentAndGatesSettlement() throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            final ExportLifecycleCoordinator coordinator = new ExportLifecycleCoordinator(broker);
            final List<String> phases = new CopyOnWriteArrayList<>();
            final CountDownLatch settled = new CountDownLatch(1);
            final var owner = broker.pluginOwner("test.export.deferred");

            broker.subscribe(owner, ExportLifecycleEvent.BeforeVeto.class, e -> phases.add("BeforeVeto"));
            broker.subscribe(owner, ExportLifecycleEvent.Before.class, e -> phases.add("Before"));
            broker.subscribe(owner, ExportLifecycleEvent.On.class, e -> phases.add("On"));
            broker.subscribe(owner, ExportLifecycleEvent.After.class, e -> {
                phases.add("After:" + e.succeeded());
                settled.countDown();
            });

            final ExportLifecycleEvent.Descriptor descriptor = new ExportLifecycleEvent.Descriptor(
                    ExportLifecycleEvent.Kind.EMBEDDED_MODEL,
                    ExportLifecycleEvent.Origin.NATIVE_EMBEDDED_DIALOG,
                    Optional.of("doc-deferred"),
                    Optional.of("model-deferred"),
                    Optional.of("deferred.moc3"),
                    Optional.empty());

            final ExportLifecycleCoordinator.Invocation deferred = coordinator.beginDeferred(descriptor);
            assertFalse(deferred.isCancelled());
            assertFalse(deferred.isBeforePublished());
            assertEquals(List.of("BeforeVeto"), phases);

            // Completing before activation must remain a no-op.
            coordinator.complete(deferred, true, Optional.empty());
            assertEquals(List.of("BeforeVeto"), phases);

            assertTrue(coordinator.activateBefore(deferred));
            assertTrue(deferred.isBeforePublished());
            assertFalse(coordinator.activateBefore(deferred));
            assertEquals(List.of("BeforeVeto", "Before"), phases);

            coordinator.complete(deferred, true, Optional.empty());
            assertTrue(settled.await(2, TimeUnit.SECONDS));
            assertEquals(List.of("BeforeVeto", "Before", "On", "After:true"), phases);
            assertFalse(coordinator.activateBefore(deferred));
        } finally {
            scheduler.shutdown();
        }
    }
}
