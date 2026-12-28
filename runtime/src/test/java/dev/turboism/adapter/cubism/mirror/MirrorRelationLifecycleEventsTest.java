package dev.turboism.adapter.cubism.mirror;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.lifecycle.SemanticOperationLifecycleCoordinator;
import dev.turboism.adapter.host.HostSession;
import dev.turboism.core.event.LifecycleOperationVetoedException;
import dev.turboism.core.event.PluginEventBus;
import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.runtime.RuntimeScheduler;
import dev.turboism.permissions.PermissionChecker;
import dev.turboism.sdk.cubism.event.CubismOperationLifecycleEvent;
import dev.turboism.sdk.cubism.event.MirrorRelationLifecycleEvent;
import dev.turboism.sdk.cubism.mirror.DuplicateMirroredRequest;
import dev.turboism.sdk.cubism.mirror.DuplicateMirroredResult;
import dev.turboism.sdk.cubism.mirror.MirrorAxisSpec;
import dev.turboism.sdk.cubism.mirror.MirrorDefaultParamPolicy;
import dev.turboism.sdk.cubism.mirror.MirrorDirection;
import dev.turboism.sdk.cubism.mirror.MirrorObjectKind;
import dev.turboism.sdk.cubism.mirror.MirrorRelationDefinition;
import dev.turboism.sdk.cubism.mirror.MirrorRelationListener;
import dev.turboism.sdk.cubism.mirror.MirrorSyncChannels;
import dev.turboism.sdk.cubism.mirror.MirrorSyncResult;
import dev.turboism.sdk.permission.CubismPermissionException;
import dev.turboism.sdk.permission.PermissionIds;
import dev.turboism.sdk.plugin.DisposableScope;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.testkit.RuntimeTestKit;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

/**
 * Verifies {@link MirrorRelationLifecycleEvent} and deferred {@link CubismOperationLifecycleEvent}
 * integration in {@link RuntimeObjectMirrorRelationService}, including all five write entrypoints,
 * fail-closed {@code BeforeVeto} cancellation, permission boundaries, reentrancy guarding, and
 * {@link HostSession} wiring and teardown.
 */
final class MirrorRelationLifecycleEventsTest {

    private static final PermissionChecker ALLOW_ALL = (permissionId, operation) -> {};

    @Test
    void allFiveWriteEntrypointsEmitOrderedDomainAndSemanticLifecycleEventsWhenAdmitted() throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        final DisposableScope scope = new DisposableScope();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            final RuntimeEventBroker.Owner owner = broker.admit("dev.example.mirror.lifecycle");
            owner.activate();

            final List<String> events = new CopyOnWriteArrayList<>();
            subscribeAll(broker, owner, events);

            final MirrorRelationCoordinator coordinator = new MirrorRelationCoordinator();
            coordinator.attachEventBroker(broker);
            final SemanticOperationLifecycleCoordinator semantic = new SemanticOperationLifecycleCoordinator();
            semantic.attachEventBroker(broker);
            final MirrorRelationLifecycleEvents lifecycleEvents = new MirrorRelationLifecycleEvents();
            lifecycleEvents.attachEventBroker(broker);

            final AtomicInteger duplicateCalls = new AtomicInteger();
            final AtomicInteger syncCalls = new AtomicInteger();
            final AtomicInteger selectCalls = new AtomicInteger();

            final RuntimeObjectMirrorRelationService service = new RuntimeObjectMirrorRelationService(
                    "dev.example.mirror.lifecycle",
                    ALLOW_ALL,
                    coordinator,
                    scope,
                    broker,
                    owner.key(),
                    semanticRunner(semantic),
                    lifecycleEvents,
                    req -> {
                        duplicateCalls.incrementAndGet();
                        events.add("WORK:DUPLICATE_MIRRORED");
                        return new DuplicateMirroredResult(
                                true, "ok", "dup-guid", "ArtMesh_R", "Eye R", List.of(), List.of(0, 1));
                    },
                    (rel, dir) -> {
                        syncCalls.incrementAndGet();
                        events.add("WORK:SYNC_NOW");
                        return new MirrorSyncResult(true, "ok", 2, List.of());
                    },
                    (modelGuid, guids) -> {
                        selectCalls.incrementAndGet();
                        events.add("WORK:SELECT_TARGETS");
                    });

            final MirrorRelationDefinition rel = relation("rel-1", "model-1");

            // 1. duplicateMirrored
            final DuplicateMirroredResult dupResult = service.duplicateMirrored(duplicateRequest("model-1"));
            assertTrue(dupResult.succeeded());
            broker.awaitPendingDeliveries(Duration.ofSeconds(2));
            assertEquals(1, duplicateCalls.get());
            assertEquals(
                    List.of(
                            "Domain:BeforeVeto:DUPLICATE_MIRRORED:model-1::left-1->Eye R",
                            "Semantic:Before:DUPLICATE_MIRRORED_OBJECT:TURBOISM_API:left-1",
                            "Domain:Before:DUPLICATE_MIRRORED:model-1::left-1->Eye R",
                            "WORK:DUPLICATE_MIRRORED",
                            "Domain:On:DUPLICATE_MIRRORED:model-1::left-1->Eye R",
                            "Domain:After:DUPLICATE_MIRRORED:true",
                            "Semantic:On:DUPLICATE_MIRRORED_OBJECT",
                            "Semantic:After:DUPLICATE_MIRRORED_OBJECT:true"),
                    events);

            // 2. syncNow
            events.clear();
            final MirrorSyncResult syncResult = service.syncNow(rel, MirrorDirection.LEFT_TO_RIGHT);
            assertTrue(syncResult.succeeded());
            broker.awaitPendingDeliveries(Duration.ofSeconds(2));
            assertEquals(1, syncCalls.get());
            assertEquals(
                    List.of(
                            "Domain:BeforeVeto:SYNC_NOW:model-1:rel-1:LEFT_TO_RIGHT",
                            "Semantic:Before:SYNC_MIRROR_RELATION:TURBOISM_API:rel-1",
                            "Domain:Before:SYNC_NOW:model-1:rel-1:LEFT_TO_RIGHT",
                            "WORK:SYNC_NOW",
                            "Domain:On:SYNC_NOW:model-1:rel-1:LEFT_TO_RIGHT",
                            "Domain:After:SYNC_NOW:true",
                            "Semantic:On:SYNC_MIRROR_RELATION",
                            "Semantic:After:SYNC_MIRROR_RELATION:true"),
                    events);

            // 3. activateRelation
            events.clear();
            final Registration reg = service.activateRelation(rel, new MirrorRelationListener() {});
            assertNotNull(reg);
            broker.awaitPendingDeliveries(Duration.ofSeconds(2));
            assertEquals(
                    List.of(
                            "Domain:BeforeVeto:ACTIVATE_RELATION:model-1:rel-1:Eye L <-> Eye R",
                            "Semantic:Before:ACTIVATE_MIRROR_RELATION:TURBOISM_API:rel-1",
                            "Domain:Before:ACTIVATE_RELATION:model-1:rel-1:Eye L <-> Eye R",
                            "Domain:On:ACTIVATE_RELATION:model-1:rel-1:Eye L <-> Eye R",
                            "Domain:After:ACTIVATE_RELATION:true",
                            "Semantic:On:ACTIVATE_MIRROR_RELATION",
                            "Semantic:After:ACTIVATE_MIRROR_RELATION:true"),
                    events);

            // 4. updateRelation
            events.clear();
            service.updateRelation(rel);
            broker.awaitPendingDeliveries(Duration.ofSeconds(2));
            assertEquals(
                    List.of(
                            "Domain:BeforeVeto:UPDATE_RELATION:model-1:rel-1:Eye L <-> Eye R",
                            "Semantic:Before:UPDATE_MIRROR_RELATION:TURBOISM_API:rel-1",
                            "Domain:Before:UPDATE_RELATION:model-1:rel-1:Eye L <-> Eye R",
                            "Domain:On:UPDATE_RELATION:model-1:rel-1:Eye L <-> Eye R",
                            "Domain:After:UPDATE_RELATION:true",
                            "Semantic:On:UPDATE_MIRROR_RELATION",
                            "Semantic:After:UPDATE_MIRROR_RELATION:true"),
                    events);

            // 5. selectTargets
            events.clear();
            service.selectTargets("model-1", List.of("obj-a", "obj-b"));
            broker.awaitPendingDeliveries(Duration.ofSeconds(2));
            assertEquals(1, selectCalls.get());
            assertEquals(
                    List.of(
                            "Domain:BeforeVeto:SELECT_TARGETS:model-1::count=2",
                            "Semantic:Before:CHANGE_SELECTION:TURBOISM_API:model-1",
                            "Domain:Before:SELECT_TARGETS:model-1::count=2",
                            "WORK:SELECT_TARGETS",
                            "Domain:On:SELECT_TARGETS:model-1::count=2",
                            "Domain:After:SELECT_TARGETS:true",
                            "Semantic:On:CHANGE_SELECTION",
                            "Semantic:After:CHANGE_SELECTION:true"),
                    events);

            reg.close();
            coordinator.close();
        } finally {
            scope.close();
            scheduler.shutdown();
        }
    }

    @Test
    void failedAdmittedWritesEmitAfterWithSucceededFalseAndNoOnPhase() throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        final DisposableScope scope = new DisposableScope();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            final RuntimeEventBroker.Owner owner = broker.admit("dev.example.mirror.failure");
            owner.activate();

            final List<String> events = new CopyOnWriteArrayList<>();
            subscribeAll(broker, owner, events);

            final MirrorRelationCoordinator coordinator = new MirrorRelationCoordinator();
            coordinator.attachEventBroker(broker);
            final SemanticOperationLifecycleCoordinator semantic = new SemanticOperationLifecycleCoordinator();
            semantic.attachEventBroker(broker);
            final MirrorRelationLifecycleEvents lifecycleEvents = new MirrorRelationLifecycleEvents();
            lifecycleEvents.attachEventBroker(broker);

            final RuntimeObjectMirrorRelationService service = new RuntimeObjectMirrorRelationService(
                    "dev.example.mirror.failure",
                    ALLOW_ALL,
                    coordinator,
                    scope,
                    broker,
                    owner.key(),
                    semanticRunner(semantic),
                    lifecycleEvents,
                    req -> DuplicateMirroredResult.failed("host rejected duplicate"),
                    (rel, dir) -> MirrorSyncResult.failed("host rejected sync"),
                    (modelGuid, guids) -> {
                        throw new IllegalStateException("host rejected select");
                    });

            final MirrorRelationDefinition rel = relation("rel-fail", "model-1");

            // duplicateMirrored returns failed result
            final DuplicateMirroredResult dup = service.duplicateMirrored(duplicateRequest("model-1"));
            assertFalse(dup.succeeded());
            broker.awaitPendingDeliveries(Duration.ofSeconds(2));
            assertEquals(
                    List.of(
                            "Domain:BeforeVeto:DUPLICATE_MIRRORED:model-1::left-1->Eye R",
                            "Semantic:Before:DUPLICATE_MIRRORED_OBJECT:TURBOISM_API:left-1",
                            "Domain:Before:DUPLICATE_MIRRORED:model-1::left-1->Eye R",
                            "Domain:After:DUPLICATE_MIRRORED:false",
                            "Semantic:After:DUPLICATE_MIRRORED_OBJECT:false"),
                    events);

            // syncNow returns failed result
            events.clear();
            final MirrorSyncResult sync = service.syncNow(rel, MirrorDirection.RIGHT_TO_LEFT);
            assertFalse(sync.succeeded());
            broker.awaitPendingDeliveries(Duration.ofSeconds(2));
            assertEquals(
                    List.of(
                            "Domain:BeforeVeto:SYNC_NOW:model-1:rel-fail:RIGHT_TO_LEFT",
                            "Semantic:Before:SYNC_MIRROR_RELATION:TURBOISM_API:rel-fail",
                            "Domain:Before:SYNC_NOW:model-1:rel-fail:RIGHT_TO_LEFT",
                            "Domain:After:SYNC_NOW:false",
                            "Semantic:After:SYNC_MIRROR_RELATION:false"),
                    events);

            // selectTargets throws exception
            events.clear();
            assertThrows(IllegalStateException.class, () -> service.selectTargets("model-1", List.of("obj-a")));
            broker.awaitPendingDeliveries(Duration.ofSeconds(2));
            assertEquals(
                    List.of(
                            "Domain:BeforeVeto:SELECT_TARGETS:model-1::count=1",
                            "Semantic:Before:CHANGE_SELECTION:TURBOISM_API:model-1",
                            "Domain:Before:SELECT_TARGETS:model-1::count=1",
                            "Domain:After:SELECT_TARGETS:false",
                            "Semantic:After:CHANGE_SELECTION:false"),
                    events);

            coordinator.close();
        } finally {
            scope.close();
            scheduler.shutdown();
        }
    }

    @Test
    void beforeVetoCancelsAllFiveWritesWithZeroHostMutationsAndZeroDownstreamEvents() throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        final DisposableScope scope = new DisposableScope();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            final RuntimeEventBroker.Owner owner = broker.admit("dev.example.mirror.veto");
            owner.activate();

            final List<String> downstream = new CopyOnWriteArrayList<>();
            broker.subscribe(
                    owner.key(), MirrorRelationLifecycleEvent.BeforeVeto.class, e -> e.cancel("blocked by policy"));
            broker.subscribe(owner.key(), MirrorRelationLifecycleEvent.Before.class, e -> downstream.add("Before"));
            broker.subscribe(owner.key(), MirrorRelationLifecycleEvent.On.class, e -> downstream.add("On"));
            broker.subscribe(owner.key(), MirrorRelationLifecycleEvent.After.class, e -> downstream.add("After"));
            broker.subscribe(
                    owner.key(), CubismOperationLifecycleEvent.Before.class, e -> downstream.add("SemanticBefore"));
            broker.subscribe(owner.key(), CubismOperationLifecycleEvent.On.class, e -> downstream.add("SemanticOn"));
            broker.subscribe(
                    owner.key(), CubismOperationLifecycleEvent.After.class, e -> downstream.add("SemanticAfter"));

            final MirrorRelationCoordinator coordinator = new MirrorRelationCoordinator();
            coordinator.attachEventBroker(broker);
            final SemanticOperationLifecycleCoordinator semantic = new SemanticOperationLifecycleCoordinator();
            semantic.attachEventBroker(broker);
            final MirrorRelationLifecycleEvents lifecycleEvents = new MirrorRelationLifecycleEvents();
            lifecycleEvents.attachEventBroker(broker);

            final AtomicInteger hostMutations = new AtomicInteger();
            final RuntimeObjectMirrorRelationService service = new RuntimeObjectMirrorRelationService(
                    "dev.example.mirror.veto",
                    ALLOW_ALL,
                    coordinator,
                    scope,
                    broker,
                    owner.key(),
                    semanticRunner(semantic),
                    lifecycleEvents,
                    req -> {
                        hostMutations.incrementAndGet();
                        return new DuplicateMirroredResult(
                                true, "ok", "dup", "ArtMesh_R", "Eye R", List.of(), List.of());
                    },
                    (rel, dir) -> {
                        hostMutations.incrementAndGet();
                        return new MirrorSyncResult(true, "ok", 1, List.of());
                    },
                    (modelGuid, guids) -> hostMutations.incrementAndGet());

            final MirrorRelationDefinition rel = relation("rel-veto", "model-1");

            // 1. duplicateMirrored -> failed result
            final DuplicateMirroredResult dup = service.duplicateMirrored(duplicateRequest("model-1"));
            assertFalse(dup.succeeded());
            assertTrue(dup.message().contains("blocked by policy"));

            // 2. syncNow -> failed result
            final MirrorSyncResult sync = service.syncNow(rel, MirrorDirection.LEFT_TO_RIGHT);
            assertFalse(sync.succeeded());
            assertTrue(sync.message().contains("blocked by policy"));

            // 3. activateRelation -> throws LifecycleOperationVetoedException
            final LifecycleOperationVetoedException activateEx = assertThrows(
                    LifecycleOperationVetoedException.class,
                    () -> service.activateRelation(rel, new MirrorRelationListener() {}));
            assertEquals("blocked by policy", activateEx.vetoReason());
            assertFalse(coordinator.hasAnyRelations(), "Vetoed activateRelation must not register relation");

            // 4. updateRelation -> throws LifecycleOperationVetoedException
            final LifecycleOperationVetoedException updateEx =
                    assertThrows(LifecycleOperationVetoedException.class, () -> service.updateRelation(rel));
            assertEquals("blocked by policy", updateEx.vetoReason());

            // 5. selectTargets -> throws LifecycleOperationVetoedException
            final LifecycleOperationVetoedException selectEx = assertThrows(
                    LifecycleOperationVetoedException.class, () -> service.selectTargets("model-1", List.of("obj-a")));
            assertEquals("blocked by policy", selectEx.vetoReason());

            broker.awaitPendingDeliveries(Duration.ofSeconds(2));
            assertEquals(0, hostMutations.get(), "Vetoed operations must perform zero host mutations");
            assertTrue(downstream.isEmpty(), "Vetoed operations must emit zero downstream events: " + downstream);
            coordinator.close();
        } finally {
            scope.close();
            scheduler.shutdown();
        }
    }

    @Test
    void beforeVetoSubscriptionRequiresMirrorRelationInterceptPermission() {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);

            final RuntimeEventBroker.Owner observeOnly = broker.admit("dev.example.observe-only");
            observeOnly.activate();
            final PluginEventBus observeBus = new PluginEventBus(
                    broker,
                    observeOnly.key(),
                    checkerFor(Set.of(
                            PermissionIds.TURBOISM_EVENT_SUBSCRIBE, PermissionIds.TURBOISM_CUBISM_MODEL_OBSERVE)));

            assertDoesNotThrow(() -> observeBus.subscribe(MirrorRelationLifecycleEvent.Before.class, e -> {}));
            assertDoesNotThrow(() -> observeBus.subscribe(MirrorRelationLifecycleEvent.On.class, e -> {}));
            assertDoesNotThrow(() -> observeBus.subscribe(MirrorRelationLifecycleEvent.After.class, e -> {}));
            assertThrows(
                    CubismPermissionException.class,
                    () -> observeBus.subscribe(MirrorRelationLifecycleEvent.BeforeVeto.class, e -> {}));

            final RuntimeEventBroker.Owner interceptor = broker.admit("dev.example.interceptor");
            interceptor.activate();
            final PluginEventBus interceptBus = new PluginEventBus(
                    broker,
                    interceptor.key(),
                    checkerFor(Set.of(
                            PermissionIds.TURBOISM_EVENT_SUBSCRIBE,
                            PermissionIds.TURBOISM_CUBISM_MIRROR_RELATION_INTERCEPT)));

            assertDoesNotThrow(() -> interceptBus.subscribe(MirrorRelationLifecycleEvent.BeforeVeto.class, e -> {}));
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void reentrancyGuardPreventsDoublePublicationForNestedWritesOnSameThread() throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        final DisposableScope scope = new DisposableScope();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            final RuntimeEventBroker.Owner owner = broker.admit("dev.example.mirror.reentrant");
            owner.activate();

            final AtomicInteger beforeVetoCount = new AtomicInteger();
            final AtomicInteger beforeCount = new AtomicInteger();
            final AtomicInteger afterCount = new AtomicInteger();
            broker.subscribe(
                    owner.key(), MirrorRelationLifecycleEvent.BeforeVeto.class, e -> beforeVetoCount.incrementAndGet());
            broker.subscribe(
                    owner.key(), MirrorRelationLifecycleEvent.Before.class, e -> beforeCount.incrementAndGet());
            broker.subscribe(owner.key(), MirrorRelationLifecycleEvent.After.class, e -> afterCount.incrementAndGet());

            final MirrorRelationCoordinator coordinator = new MirrorRelationCoordinator();
            coordinator.attachEventBroker(broker);
            final MirrorRelationLifecycleEvents lifecycleEvents = new MirrorRelationLifecycleEvents();
            lifecycleEvents.attachEventBroker(broker);

            final AtomicInteger innerSelectCalls = new AtomicInteger();
            final RuntimeObjectMirrorRelationService[] holder = new RuntimeObjectMirrorRelationService[1];
            final RuntimeObjectMirrorRelationService service = new RuntimeObjectMirrorRelationService(
                    "dev.example.mirror.reentrant",
                    ALLOW_ALL,
                    coordinator,
                    scope,
                    broker,
                    owner.key(),
                    null,
                    lifecycleEvents,
                    req -> {
                        // Nested write on the same thread should execute without double-publishing lifecycle events.
                        holder[0].selectTargets("model-1", List.of("nested-obj"));
                        return new DuplicateMirroredResult(
                                true, "ok", "dup-1", "ArtMesh_R", "Eye R", List.of(), List.of());
                    },
                    (rel, dir) -> new MirrorSyncResult(true, "ok", 0, List.of()),
                    (modelGuid, guids) -> innerSelectCalls.incrementAndGet());
            holder[0] = service;

            final DuplicateMirroredResult res = service.duplicateMirrored(duplicateRequest("model-1"));
            assertTrue(res.succeeded());
            broker.awaitPendingDeliveries(Duration.ofSeconds(2));

            assertEquals(1, innerSelectCalls.get(), "Nested write must still execute its body");
            assertEquals(1, beforeVetoCount.get(), "Nested write must not re-emit BeforeVeto");
            assertEquals(1, beforeCount.get(), "Nested write must not re-emit Before");
            assertEquals(1, afterCount.get(), "Nested write must not re-emit After");
            assertFalse(lifecycleEvents.isActiveOnCurrentThread(), "Reentrancy depth must unwind cleanly");
            coordinator.close();
        } finally {
            scope.close();
            scheduler.shutdown();
        }
    }

    @Test
    void hostSessionWiresMirrorRelationLifecycleEventsAndDetachesOnClose() throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        final DisposableScope scope = new DisposableScope();
        try (HostSession session = new HostSession(Optional::empty)) {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            final RuntimeEventBroker.Owner owner = broker.admit("dev.example.mirror.session");
            owner.activate();

            session.attachEventBroker(broker);
            session.editorObjectLifecycle().semantic().attachEventBroker(broker);

            final List<String> seen = new CopyOnWriteArrayList<>();
            broker.subscribe(
                    owner.key(),
                    MirrorRelationLifecycleEvent.BeforeVeto.class,
                    e -> seen.add("BeforeVeto:" + e.operation()));
            broker.subscribe(
                    owner.key(), MirrorRelationLifecycleEvent.Before.class, e -> seen.add("Before:" + e.operation()));
            broker.subscribe(
                    owner.key(),
                    MirrorRelationLifecycleEvent.After.class,
                    e -> seen.add("After:" + e.operation() + ":" + e.succeeded()));
            broker.subscribe(
                    owner.key(),
                    CubismOperationLifecycleEvent.Before.class,
                    e -> seen.add("SemanticBefore:" + e.operation().operation()));

            final RuntimeObjectMirrorRelationService service = new RuntimeObjectMirrorRelationService(
                    "dev.example.mirror.session",
                    ALLOW_ALL,
                    session.adapterAccess().mirrorRelations(),
                    scope,
                    broker,
                    owner.key(),
                    semanticRunner(
                            session.adapterAccess().editorObjectLifecycle().semantic()),
                    session.adapterAccess().mirrorRelationLifecycleEvents());

            final Registration reg =
                    service.activateRelation(relation("rel-session", "model-session"), new MirrorRelationListener() {});
            broker.awaitPendingDeliveries(Duration.ofSeconds(2));

            assertEquals(
                    List.of(
                            "BeforeVeto:ACTIVATE_RELATION",
                            "SemanticBefore:ACTIVATE_MIRROR_RELATION",
                            "Before:ACTIVATE_RELATION",
                            "After:ACTIVATE_RELATION:true"),
                    seen);
            reg.close();

            // Closing HostSession detaches the broker from MirrorRelationLifecycleEvents.
            session.close();
            seen.clear();
            session.mirrorRelationLifecycleEvents()
                    .before(
                            MirrorRelationLifecycleEvent.Operation.SYNC_NOW,
                            "model-session",
                            Optional.of("rel-session"),
                            Optional.empty());
            broker.awaitPendingDeliveries(Duration.ofSeconds(1));
            assertTrue(seen.isEmpty(), "Detached MirrorRelationLifecycleEvents must not publish after session close");
        } finally {
            scope.close();
            scheduler.shutdown();
        }
    }

    private static void subscribeAll(
            final RuntimeEventBroker broker, final RuntimeEventBroker.Owner owner, final List<String> sink) {
        broker.subscribe(
                owner.key(),
                MirrorRelationLifecycleEvent.BeforeVeto.class,
                e -> sink.add("Domain:BeforeVeto:" + e.operation() + ":" + e.modelGuid() + ":"
                        + e.relationId().orElse("") + ":" + e.detail().orElse("")));
        broker.subscribe(
                owner.key(),
                MirrorRelationLifecycleEvent.Before.class,
                e -> sink.add("Domain:Before:" + e.operation() + ":" + e.modelGuid() + ":"
                        + e.relationId().orElse("") + ":" + e.detail().orElse("")));
        broker.subscribe(
                owner.key(),
                MirrorRelationLifecycleEvent.On.class,
                e -> sink.add("Domain:On:" + e.operation() + ":" + e.modelGuid() + ":"
                        + e.relationId().orElse("") + ":" + e.detail().orElse("")));
        broker.subscribe(
                owner.key(),
                MirrorRelationLifecycleEvent.After.class,
                e -> sink.add("Domain:After:" + e.operation() + ":" + e.succeeded()));
        broker.subscribe(
                owner.key(),
                CubismOperationLifecycleEvent.Before.class,
                e -> sink.add("Semantic:Before:" + e.operation().operation() + ":"
                        + e.operation().origin() + ":"
                        + e.operation().subjectId().orElse("")));
        broker.subscribe(
                owner.key(),
                CubismOperationLifecycleEvent.On.class,
                e -> sink.add("Semantic:On:" + e.operation().operation()));
        broker.subscribe(
                owner.key(),
                CubismOperationLifecycleEvent.After.class,
                e -> sink.add("Semantic:After:" + e.operation().operation() + ":" + e.confirmed()));
    }

    private static DuplicateMirroredRequest duplicateRequest(final String modelGuid) {
        return new DuplicateMirroredRequest(
                modelGuid,
                MirrorObjectKind.ART_MESH,
                "left-1",
                "Eye R",
                Optional.empty(),
                MirrorAxisSpec.canvasVertical(),
                List.of(),
                MirrorSyncChannels.all());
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

    private static PermissionChecker checkerFor(final Set<String> granted) {
        return (permissionId, operation) -> {
            if (!granted.contains(permissionId)) {
                throw new CubismPermissionException("Missing " + permissionId + " for " + operation);
            }
        };
    }

    private static RuntimeObjectMirrorRelationService.SemanticLifecycleRunner semanticRunner(
            final SemanticOperationLifecycleCoordinator coordinator) {
        return (operation, origin, subjectId, admittedOutcome) -> coordinator.runWithOutcome(
                operation, origin, subjectId, admittedOutcome::getAsBoolean, Boolean::booleanValue);
    }

    private static void assertDoesNotThrow(final Runnable runnable) {
        org.junit.jupiter.api.Assertions.assertDoesNotThrow(runnable::run);
    }
}
