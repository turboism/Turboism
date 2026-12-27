package dev.turboism.adapter.cubism.mirror;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.runtime.RuntimeScheduler;
import dev.turboism.permissions.PermissionChecker;
import dev.turboism.sdk.cubism.mirror.MirrorAxisSpec;
import dev.turboism.sdk.cubism.mirror.MirrorConflictEvent;
import dev.turboism.sdk.cubism.mirror.MirrorDefaultParamPolicy;
import dev.turboism.sdk.cubism.mirror.MirrorObjectKind;
import dev.turboism.sdk.cubism.mirror.MirrorParameterRule;
import dev.turboism.sdk.cubism.mirror.MirrorParametersAutoMappedEvent;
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

    @Test
    void closedScopeRollsBackCoordinatorRelationAndBrokerSubscriptions() throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        final DisposableScope scope = new DisposableScope();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            final RuntimeEventBroker.Owner owner = broker.admit("dev.example.mirror-closed-scope");
            owner.activate();

            final MirrorRelationCoordinator coordinator = new MirrorRelationCoordinator();
            coordinator.attachEventBroker(broker);

            final PermissionChecker allowAll = (permissionId, operation) -> {};
            final RuntimeObjectMirrorRelationService service = new RuntimeObjectMirrorRelationService(
                    "dev.example.mirror-closed-scope", allowAll, coordinator, scope, broker, owner.key());

            scope.seal();

            final AtomicInteger leakedCalls = new AtomicInteger();
            final MirrorRelationListener listener = new MirrorRelationListener() {
                @Override
                public void onSimultaneousEditBlocked(final MirrorConflictEvent event) {
                    leakedCalls.incrementAndGet();
                }

                @Override
                public void onHealthChanged(final MirrorRelationHealthEvent event) {
                    leakedCalls.incrementAndGet();
                }

                @Override
                public void onParametersAutoMapped(
                        final String relationId, final List<MirrorParameterRule> updatedRules) {
                    leakedCalls.incrementAndGet();
                }
            };

            assertThrows(
                    IllegalStateException.class,
                    () -> service.activateRelation(relation("rel-sealed", "model-sealed"), listener));

            assertFalse(coordinator.hasAnyRelations(), "coordinator relation must be rolled back on scope rejection");

            // Publish matching events directly on the broker to verify all 3 subscriptions were unsubscribed.
            broker.publishRuntime(new MirrorConflictEvent("rel-sealed", "model-sealed", "L", "R", "conflict"));
            broker.publishRuntime(new MirrorRelationHealthEvent(
                    "rel-sealed", "model-sealed", MirrorRelationHealthStatus.MISSING_LEFT, "health"));
            broker.publishRuntime(new MirrorParametersAutoMappedEvent(
                    "rel-sealed",
                    "model-sealed",
                    List.of(MirrorParameterRule.existingCounterpart("ParamL", "ParamR", false, false))));
            broker.awaitPendingDeliveries(Duration.ofSeconds(1));

            assertEquals(0, leakedCalls.get(), "broker subscriptions must be rolled back on scope rejection");
            coordinator.close();
        } finally {
            scope.close();
            scheduler.shutdown();
        }
    }

    @Test
    void replacingRelationWithoutClosingOldHandleRetiresStaleListener() throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        final DisposableScope scope = new DisposableScope();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            final RuntimeEventBroker.Owner owner = broker.admit("dev.example.mirror-replace");
            owner.activate();

            final MirrorRelationCoordinator coordinator = new MirrorRelationCoordinator();
            coordinator.attachEventBroker(broker);

            final PermissionChecker allowAll = (permissionId, operation) -> {};
            final RuntimeObjectMirrorRelationService service = new RuntimeObjectMirrorRelationService(
                    "dev.example.mirror-replace", allowAll, coordinator, scope, broker, owner.key());

            final AtomicInteger staleCalls = new AtomicInteger();
            final CountDownLatch replacementDelivered = new CountDownLatch(3);
            final List<String> replacementReceived = new CopyOnWriteArrayList<>();

            // Activate initial relation and intentionally do NOT close reg1 before replacing it.
            final Registration reg1 =
                    service.activateRelation(relation("rel-1", "model-replace"), new MirrorRelationListener() {
                        @Override
                        public void onSimultaneousEditBlocked(final MirrorConflictEvent event) {
                            staleCalls.incrementAndGet();
                        }

                        @Override
                        public void onHealthChanged(final MirrorRelationHealthEvent event) {
                            staleCalls.incrementAndGet();
                        }

                        @Override
                        public void onParametersAutoMapped(
                                final String relationId, final List<MirrorParameterRule> updatedRules) {
                            staleCalls.incrementAndGet();
                        }
                    });

            final Registration reg2 =
                    service.activateRelation(relation("rel-1", "model-replace"), new MirrorRelationListener() {
                        @Override
                        public void onSimultaneousEditBlocked(final MirrorConflictEvent event) {
                            replacementReceived.add("conflict");
                            replacementDelivered.countDown();
                        }

                        @Override
                        public void onHealthChanged(final MirrorRelationHealthEvent event) {
                            replacementReceived.add("health");
                            replacementDelivered.countDown();
                        }

                        @Override
                        public void onParametersAutoMapped(
                                final String relationId, final List<MirrorParameterRule> updatedRules) {
                            replacementReceived.add("auto");
                            replacementDelivered.countDown();
                        }
                    });

            coordinator.notifySimultaneousEditBlocked(
                    new MirrorConflictEvent("rel-1", "model-replace", "Eye L", "Eye R", "conflict"));
            coordinator.notifyHealthChanged(new MirrorRelationHealthEvent(
                    "rel-1", "model-replace", MirrorRelationHealthStatus.MISSING_RIGHT, "health"));
            coordinator.appendAutoMappedRules(
                    "model-replace",
                    "rel-1",
                    List.of(MirrorParameterRule.existingCounterpart("ParamL", "ParamR", false, false)));

            assertTrue(replacementDelivered.await(5, TimeUnit.SECONDS));
            broker.awaitPendingDeliveries(Duration.ofSeconds(2));

            assertEquals(0, staleCalls.get(), "replaced listener must not receive events");
            assertEquals(3, replacementReceived.size());

            // Closing the already-replaced handle must not deactivate the active replacement.
            reg1.close();
            assertTrue(coordinator.hasAnyRelations());

            // Evicting via same endpoint pair with a new relationId must also retire reg2's listener.
            final CountDownLatch evictedNewDelivered = new CountDownLatch(1);
            service.activateRelation(relation("rel-2", "model-replace"), new MirrorRelationListener() {
                @Override
                public void onHealthChanged(final MirrorRelationHealthEvent event) {
                    evictedNewDelivered.countDown();
                }
            });
            broker.publishRuntime(new MirrorRelationHealthEvent(
                    "rel-1", "model-replace", MirrorRelationHealthStatus.HEALTHY, "stale rel-1 event"));
            coordinator.notifyHealthChanged(new MirrorRelationHealthEvent(
                    "rel-2", "model-replace", MirrorRelationHealthStatus.HEALTHY, "active rel-2 event"));

            assertTrue(evictedNewDelivered.await(5, TimeUnit.SECONDS));
            broker.awaitPendingDeliveries(Duration.ofSeconds(2));

            assertEquals(3, replacementReceived.size(), "evicted relation listener must not receive further events");
            reg2.close();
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
