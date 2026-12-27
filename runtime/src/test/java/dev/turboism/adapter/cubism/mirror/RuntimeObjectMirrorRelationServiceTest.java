package dev.turboism.adapter.cubism.mirror;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.runtime.RuntimeScheduler;
import dev.turboism.permissions.PermissionChecker;
import dev.turboism.sdk.cubism.mirror.MirrorAxisSpec;
import dev.turboism.sdk.cubism.mirror.MirrorConflictEvent;
import dev.turboism.sdk.cubism.mirror.MirrorDefaultParamPolicy;
import dev.turboism.sdk.cubism.mirror.MirrorObjectKind;
import dev.turboism.sdk.cubism.mirror.MirrorParameterRule;
import dev.turboism.sdk.cubism.mirror.MirrorRelationDefinition;
import dev.turboism.sdk.cubism.mirror.MirrorRelationHealthEvent;
import dev.turboism.sdk.cubism.mirror.MirrorRelationHealthStatus;
import dev.turboism.sdk.cubism.mirror.MirrorRelationListener;
import dev.turboism.sdk.cubism.mirror.MirrorSyncChannels;
import dev.turboism.sdk.permission.CubismPermissionException;
import dev.turboism.sdk.permission.PermissionIds;
import dev.turboism.sdk.plugin.DisposableScope;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.testkit.RuntimeTestKit;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

final class RuntimeObjectMirrorRelationServiceTest {

    @Test
    void bridgesListenerCallbacksAsynchronouslyWithWriteOnlyPermissionAndRelationFiltering() throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        final DisposableScope scope = new DisposableScope();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            final RuntimeEventBroker.Owner owner = broker.admit("dev.example.write-only-mirror");
            owner.activate();

            final MirrorRelationCoordinator coordinator = new MirrorRelationCoordinator();
            coordinator.attachEventBroker(broker);

            // Legacy plugin holding only TURBOISM_CUBISM_MODEL_WRITE (without MODEL_OBSERVE).
            final PermissionChecker writeOnly = (permissionId, operation) -> {
                if (!PermissionIds.TURBOISM_CUBISM_MODEL_WRITE.equals(permissionId)) {
                    throw new CubismPermissionException(permissionId + " denied for " + operation);
                }
            };
            final RuntimeObjectMirrorRelationService service = new RuntimeObjectMirrorRelationService(
                    "dev.example.write-only-mirror", writeOnly, coordinator, scope, broker, owner.key());

            final CountDownLatch delivered = new CountDownLatch(3);
            final List<String> received = new CopyOnWriteArrayList<>();
            final AtomicReference<Thread> callbackThread = new AtomicReference<>();
            final Thread publisherThread = Thread.currentThread();

            final Registration registration =
                    service.activateRelation(relation("rel-1", "model-1"), new MirrorRelationListener() {
                        @Override
                        public void onSimultaneousEditBlocked(final MirrorConflictEvent event) {
                            callbackThread.set(Thread.currentThread());
                            received.add("conflict:" + event.relationId());
                            delivered.countDown();
                        }

                        @Override
                        public void onHealthChanged(final MirrorRelationHealthEvent event) {
                            received.add("health:" + event.relationId() + ":" + event.status());
                            delivered.countDown();
                        }

                        @Override
                        public void onParametersAutoMapped(
                                final String relationId, final List<MirrorParameterRule> updatedRules) {
                            received.add("auto:" + relationId + ":" + updatedRules.size());
                            delivered.countDown();
                        }
                    });

            // Unrelated events for other models / relations must be filtered out.
            coordinator.notifySimultaneousEditBlocked(
                    new MirrorConflictEvent("rel-other", "model-1", "A", "B", "other relation"));
            coordinator.notifyHealthChanged(new MirrorRelationHealthEvent(
                    "rel-1", "model-other", MirrorRelationHealthStatus.MISSING_LEFT, "other model"));

            // Matching events for rel-1 / model-1 must be delivered asynchronously.
            coordinator.notifySimultaneousEditBlocked(
                    new MirrorConflictEvent("rel-1", "model-1", "Eye L", "Eye R", "both selected"));
            coordinator.notifyHealthChanged(new MirrorRelationHealthEvent(
                    "rel-1", "model-1", MirrorRelationHealthStatus.MISSING_RIGHT, "missing right"));
            coordinator.appendAutoMappedRules(
                    "model-1",
                    "rel-1",
                    List.of(MirrorParameterRule.existingCounterpart("ParamEyeL", "ParamEyeR", false, false)));

            assertTrue(delivered.await(5, TimeUnit.SECONDS));
            broker.awaitPendingDeliveries(Duration.ofSeconds(2));

            assertNotEquals(publisherThread, callbackThread.get(), "listener must run asynchronously on broker thread");
            assertEquals(3, received.size());
            assertTrue(received.contains("conflict:rel-1"));
            assertTrue(received.contains("health:rel-1:MISSING_RIGHT"));
            assertTrue(received.contains("auto:rel-1:1"));

            // Closing the registration unsubscribes all bridged callbacks and deactivates the relation.
            registration.close();
            registration.close();
            coordinator.notifyHealthChanged(new MirrorRelationHealthEvent(
                    "rel-1", "model-1", MirrorRelationHealthStatus.HEALTHY, "after close"));
            broker.awaitPendingDeliveries(Duration.ofSeconds(1));
            assertEquals(3, received.size());
            coordinator.close();
        } finally {
            scope.close();
            scheduler.shutdown();
        }
    }

    @Test
    void bridgedListenerReportsSlowAndFailedCallbacksAndHonorsUnloadBarrier() throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        final DisposableScope scope = new DisposableScope();
        try {
            final List<RuntimeEventBroker.DeliveryDiagnostic> diagnostics = new CopyOnWriteArrayList<>();
            final List<RuntimeEventBroker.SubscriberFailure> failures = new CopyOnWriteArrayList<>();
            final RuntimeEventBroker broker =
                    new RuntimeEventBroker(scheduler, 64, diagnostics::add, failures::add, Duration.ofMillis(20));
            final RuntimeEventBroker.Owner owner = broker.admit("dev.example.mirror-diag");
            owner.activate();

            final MirrorRelationCoordinator coordinator = new MirrorRelationCoordinator();
            coordinator.attachEventBroker(broker);

            final PermissionChecker allowAll = (permissionId, operation) -> {};
            final RuntimeObjectMirrorRelationService service = new RuntimeObjectMirrorRelationService(
                    "dev.example.mirror-diag", allowAll, coordinator, scope, broker, owner.key());

            final CountDownLatch slowHold = new CountDownLatch(1);
            final CountDownLatch secondCallback = new CountDownLatch(1);
            final AtomicInteger afterUnloadCalls = new AtomicInteger();

            service.activateRelation(relation("rel-diag", "model-diag"), new MirrorRelationListener() {
                @Override
                public void onSimultaneousEditBlocked(final MirrorConflictEvent event) {
                    try {
                        slowHold.await(60, TimeUnit.MILLISECONDS);
                    } catch (final InterruptedException interrupted) {
                        Thread.currentThread().interrupt();
                    }
                    throw new IllegalStateException("listener boom");
                }

                @Override
                public void onHealthChanged(final MirrorRelationHealthEvent event) {
                    if (event.status() == MirrorRelationHealthStatus.HEALTHY) {
                        secondCallback.countDown();
                    } else {
                        afterUnloadCalls.incrementAndGet();
                    }
                }
            });

            coordinator.notifySimultaneousEditBlocked(
                    new MirrorConflictEvent("rel-diag", "model-diag", "L", "R", "conflict"));
            coordinator.notifyHealthChanged(new MirrorRelationHealthEvent(
                    "rel-diag", "model-diag", MirrorRelationHealthStatus.HEALTHY, "still alive"));

            assertTrue(secondCallback.await(5, TimeUnit.SECONDS));
            broker.awaitPendingDeliveries(Duration.ofSeconds(2));

            assertTrue(
                    diagnostics.stream()
                            .anyMatch(d -> d.code() == RuntimeEventBroker.DeliveryDiagnostic.Code.SUBSCRIBER_FAILED),
                    "expected SUBSCRIBER_FAILED diagnostic: " + diagnostics);
            assertTrue(
                    diagnostics.stream()
                            .anyMatch(d -> d.code() == RuntimeEventBroker.DeliveryDiagnostic.Code.SUBSCRIBER_SLOW),
                    "expected SUBSCRIBER_SLOW diagnostic: " + diagnostics);

            // Plugin unload barrier stops any further deliveries.
            owner.beginClosing();
            coordinator.notifyHealthChanged(new MirrorRelationHealthEvent(
                    "rel-diag", "model-diag", MirrorRelationHealthStatus.TOPOLOGY_MISMATCH, "after unload"));
            broker.awaitPendingDeliveries(Duration.ofSeconds(1));
            assertEquals(0, afterUnloadCalls.get());
            coordinator.close();
        } finally {
            scope.close();
            scheduler.shutdown();
        }
    }

    private static MirrorRelationDefinition relation(final String relationId, final String modelGuid) {
        return new MirrorRelationDefinition(
                relationId,
                modelGuid,
                "Eye L <-> Eye R",
                MirrorObjectKind.ART_MESH,
                "guid-a",
                "guid-b",
                "ArtMesh_L",
                "ArtMesh_R",
                Optional.empty(),
                MirrorAxisSpec.canvasVertical(),
                List.of(0, 1),
                List.of(),
                MirrorDefaultParamPolicy.AUTO_PAIR_OR_SAME,
                false,
                MirrorSyncChannels.all(),
                true);
    }
}
