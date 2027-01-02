package dev.turboism.adapter.cubism.deformbrush;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.lifecycle.SemanticOperationLifecycleCoordinator;
import dev.turboism.core.event.DeferredSemanticLifecycleScope;
import dev.turboism.core.event.LifecycleOperationVetoedException;
import dev.turboism.core.event.PluginEventBus;
import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.runtime.RuntimeScheduler;
import dev.turboism.mapping.verification.DeformBrushVerificationManifest;
import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.deformbrush.DeformBrushKind;
import dev.turboism.sdk.cubism.deformbrush.DeformBrushSettingsSnapshot;
import dev.turboism.sdk.cubism.deformbrush.DeformBrushSettingsUpdate;
import dev.turboism.sdk.cubism.deformbrush.DeformBrushShape;
import dev.turboism.sdk.cubism.event.CubismOperation;
import dev.turboism.sdk.cubism.event.CubismOperationLifecycleEvent;
import dev.turboism.sdk.cubism.event.CubismOperationOrigin;
import dev.turboism.sdk.cubism.modeling.DeformBrushLifecycleEvent;
import dev.turboism.sdk.permission.CubismPermissionException;
import dev.turboism.sdk.permission.PermissionIds;
import dev.turboism.testkit.RuntimeTestKit;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.Test;

/**
 * Verifies {@link DeformBrushLifecycleEvent} and deferred {@link CubismOperationLifecycleEvent}
 * integration in {@link RuntimeDeformBrushService}.
 */
final class DeformBrushLifecycleEventsTest {

    private static final RuntimeDeformBrushService.EdtExecutor DIRECT_EDT =
            new RuntimeDeformBrushService.EdtExecutor() {
                @Override
                public <T> T run(final java.util.function.Supplier<T> action) {
                    return action.get();
                }
            };

    @Test
    void updateSetShapeAndSetRotationEmitSingleOrderedDomainAndSemanticLifecycleSequences() throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            final RuntimeEventBroker.Owner owner = broker.admit("dev.example.deformbrush.lifecycle");
            owner.activate();

            final List<String> events = new CopyOnWriteArrayList<>();
            subscribeAll(broker, owner, events);

            final SemanticOperationLifecycleCoordinator semantic = new SemanticOperationLifecycleCoordinator();
            semantic.attachEventBroker(broker);
            final DeformBrushLifecycleEvents lifecycleEvents = new DeformBrushLifecycleEvents();
            lifecycleEvents.attachEventBroker(broker);

            final RuntimeDeformBrushService service = newV5305Service(lifecycleEvents);
            assertTrue(service.isVetoGuarded());

            // 1. update -> UPDATE_SETTINGS
            final DeformBrushSettingsSnapshot updated = DeferredSemanticLifecycleScope.withDeferredSemantic(
                    admitted -> semantic.runWithOutcome(
                            CubismOperation.UPDATE_DEFORM_BRUSH_SETTINGS,
                            CubismOperationOrigin.TURBOISM_API,
                            Optional.of(DeformBrushKind.DEFORM.name()),
                            admitted::getAsBoolean,
                            Boolean::booleanValue),
                    () -> service.update(
                            DeformBrushKind.DEFORM,
                            DeformBrushSettingsUpdate.builder().size(180.0F).build()));
            broker.awaitPendingDeliveries(Duration.ofSeconds(2));
            assertEquals(180.0F, updated.size());
            assertEquals(
                    List.of(
                            "Domain:BeforeVeto:UPDATE_SETTINGS:DEFORM",
                            "Semantic:Before:UPDATE_DEFORM_BRUSH_SETTINGS:TURBOISM_API:DEFORM",
                            "Domain:Before:UPDATE_SETTINGS:DEFORM",
                            "Domain:On:UPDATE_SETTINGS:DEFORM",
                            "Domain:After:UPDATE_SETTINGS:DEFORM:true",
                            "Semantic:On:UPDATE_DEFORM_BRUSH_SETTINGS",
                            "Semantic:After:UPDATE_DEFORM_BRUSH_SETTINGS:true"),
                    events);

            // 2. setShape -> SET_SHAPE (single emission, no duplicate UPDATE_SETTINGS)
            events.clear();
            final DeformBrushSettingsSnapshot shaped = DeferredSemanticLifecycleScope.withDeferredSemantic(
                    admitted -> semantic.runWithOutcome(
                            CubismOperation.UPDATE_DEFORM_BRUSH_SETTINGS,
                            CubismOperationOrigin.TURBOISM_API,
                            Optional.of(DeformBrushKind.EXPANSION.name()),
                            admitted::getAsBoolean,
                            Boolean::booleanValue),
                    () -> service.setShape(DeformBrushKind.EXPANSION, DeformBrushShape.SQUARE));
            broker.awaitPendingDeliveries(Duration.ofSeconds(2));
            assertEquals(Optional.of(DeformBrushShape.SQUARE), shaped.shape());
            assertEquals(
                    List.of(
                            "Domain:BeforeVeto:SET_SHAPE:EXPANSION",
                            "Semantic:Before:UPDATE_DEFORM_BRUSH_SETTINGS:TURBOISM_API:EXPANSION",
                            "Domain:Before:SET_SHAPE:EXPANSION",
                            "Domain:On:SET_SHAPE:EXPANSION",
                            "Domain:After:SET_SHAPE:EXPANSION:true",
                            "Semantic:On:UPDATE_DEFORM_BRUSH_SETTINGS",
                            "Semantic:After:UPDATE_DEFORM_BRUSH_SETTINGS:true"),
                    events);

            // 3. setRotationDegrees -> SET_ROTATION (single emission, no duplicate UPDATE_SETTINGS)
            events.clear();
            final DeformBrushSettingsSnapshot rotated = DeferredSemanticLifecycleScope.withDeferredSemantic(
                    admitted -> semantic.runWithOutcome(
                            CubismOperation.UPDATE_DEFORM_BRUSH_SETTINGS,
                            CubismOperationOrigin.TURBOISM_API,
                            Optional.of(DeformBrushKind.EXPANSION.name()),
                            admitted::getAsBoolean,
                            Boolean::booleanValue),
                    () -> service.setRotationDegrees(DeformBrushKind.EXPANSION, 45.0F));
            broker.awaitPendingDeliveries(Duration.ofSeconds(2));
            assertEquals(Optional.of(45.0F), rotated.rotationDegrees());
            assertEquals(
                    List.of(
                            "Domain:BeforeVeto:SET_ROTATION:EXPANSION",
                            "Semantic:Before:UPDATE_DEFORM_BRUSH_SETTINGS:TURBOISM_API:EXPANSION",
                            "Domain:Before:SET_ROTATION:EXPANSION",
                            "Domain:On:SET_ROTATION:EXPANSION",
                            "Domain:After:SET_ROTATION:EXPANSION:true",
                            "Semantic:On:UPDATE_DEFORM_BRUSH_SETTINGS",
                            "Semantic:After:UPDATE_DEFORM_BRUSH_SETTINGS:true"),
                    events);
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void beforeVetoBlocksMutationLeavesBrushUnchangedAndEmitsNoDownstreamOrSemanticEvents() throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            final RuntimeEventBroker.Owner owner = broker.admit("dev.example.deformbrush.veto");
            owner.activate();

            final List<String> downstream = new CopyOnWriteArrayList<>();
            broker.subscribe(owner.key(), DeformBrushLifecycleEvent.BeforeVeto.class, e -> e.cancel("brush locked"));
            broker.subscribe(owner.key(), DeformBrushLifecycleEvent.Before.class, e -> downstream.add("Before"));
            broker.subscribe(owner.key(), DeformBrushLifecycleEvent.On.class, e -> downstream.add("On"));
            broker.subscribe(owner.key(), DeformBrushLifecycleEvent.After.class, e -> downstream.add("After"));
            broker.subscribe(
                    owner.key(), CubismOperationLifecycleEvent.Before.class, e -> downstream.add("Semantic:Before"));
            broker.subscribe(owner.key(), CubismOperationLifecycleEvent.On.class, e -> downstream.add("Semantic:On"));
            broker.subscribe(
                    owner.key(), CubismOperationLifecycleEvent.After.class, e -> downstream.add("Semantic:After"));

            final SemanticOperationLifecycleCoordinator semantic = new SemanticOperationLifecycleCoordinator();
            semantic.attachEventBroker(broker);
            final DeformBrushLifecycleEvents lifecycleEvents = new DeformBrushLifecycleEvents();
            lifecycleEvents.attachEventBroker(broker);

            final RuntimeDeformBrushService service = newV5305Service(lifecycleEvents);
            final float beforeSize = service.read(DeformBrushKind.DEFORM).size();

            final LifecycleOperationVetoedException ex = assertThrows(
                    LifecycleOperationVetoedException.class,
                    () -> DeferredSemanticLifecycleScope.withDeferredSemantic(
                            admitted -> semantic.runWithOutcome(
                                    CubismOperation.UPDATE_DEFORM_BRUSH_SETTINGS,
                                    CubismOperationOrigin.TURBOISM_API,
                                    Optional.of(DeformBrushKind.DEFORM.name()),
                                    admitted::getAsBoolean,
                                    Boolean::booleanValue),
                            () -> service.update(
                                    DeformBrushKind.DEFORM,
                                    DeformBrushSettingsUpdate.builder()
                                            .size(222.0F)
                                            .build())));
            assertTrue(ex.getMessage().contains("brush locked"));
            assertEquals(beforeSize, service.read(DeformBrushKind.DEFORM).size());

            broker.awaitPendingDeliveries(Duration.ofSeconds(2));
            assertTrue(downstream.isEmpty(), "Vetoed write must emit no Before/On/After or semantic events");
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void hostWriteFailureEmitsAfterSucceededFalseWithoutOn() throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            final RuntimeEventBroker.Owner owner = broker.admit("dev.example.deformbrush.fail");
            owner.activate();

            final List<String> events = new CopyOnWriteArrayList<>();
            subscribeAll(broker, owner, events);

            final DeformBrushLifecycleEvents lifecycleEvents = new DeformBrushLifecycleEvents();
            lifecycleEvents.attachEventBroker(broker);

            RuntimeDeformBrushServiceTest.FakeAppSetting.INSTANCE = new RuntimeDeformBrushServiceTest.FakeAppSetting();
            final VerifiedMemberResolver resolver = TestVerifiedResolvers.create(
                    "5.3.05",
                    DeformBrushVerificationManifest.ADAPTER_SLICE_ID_V5_3_04,
                    DeformBrushVerificationManifest.CAPABILITY_IDS_V5_3_04,
                    RuntimeDeformBrushServiceTest.buildSelectors(true, true),
                    getClass().getClassLoader());
            final RuntimeDeformBrushService.EdtExecutor failingEdt = new RuntimeDeformBrushService.EdtExecutor() {
                @Override
                public <T> T run(final java.util.function.Supplier<T> action) {
                    throw new IllegalStateException("simulated host failure");
                }
            };
            final RuntimeDeformBrushService service =
                    new RuntimeDeformBrushService(resolver, lifecycleEvents, null, failingEdt);

            assertThrows(
                    IllegalStateException.class,
                    () -> service.setShape(DeformBrushKind.DEFORM, DeformBrushShape.SQUARE));
            broker.awaitPendingDeliveries(Duration.ofSeconds(2));
            assertEquals(
                    List.of(
                            "Domain:BeforeVeto:SET_SHAPE:DEFORM",
                            "Domain:Before:SET_SHAPE:DEFORM",
                            "Domain:After:SET_SHAPE:DEFORM:false"),
                    events);
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void observePermissionAllowsObservationPhasesAndBlocksBeforeVeto() {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            final RuntimeEventBroker.Owner observeOwner = broker.admit("dev.example.deformbrush.observe.perm");
            observeOwner.activate();
            final PluginEventBus observeBus = new PluginEventBus(broker, observeOwner.key(), (perm, op) -> {
                if (!Set.of(PermissionIds.TURBOISM_EVENT_SUBSCRIBE, PermissionIds.TURBOISM_CUBISM_MODEL_OBSERVE)
                        .contains(perm)) {
                    throw new CubismPermissionException("denied: " + perm);
                }
            });
            assertDoesNotThrow(() -> observeBus.subscribe(DeformBrushLifecycleEvent.Before.class, e -> {}));
            assertDoesNotThrow(() -> observeBus.subscribe(DeformBrushLifecycleEvent.On.class, e -> {}));
            assertDoesNotThrow(() -> observeBus.subscribe(DeformBrushLifecycleEvent.After.class, e -> {}));
            assertThrows(
                    CubismPermissionException.class,
                    () -> observeBus.subscribe(DeformBrushLifecycleEvent.BeforeVeto.class, e -> {}));

            final RuntimeEventBroker.Owner interceptOwner = broker.admit("dev.example.deformbrush.intercept.perm");
            interceptOwner.activate();
            final PluginEventBus interceptBus = new PluginEventBus(broker, interceptOwner.key(), (perm, op) -> {
                if (!Set.of(
                                PermissionIds.TURBOISM_EVENT_SUBSCRIBE,
                                PermissionIds.TURBOISM_CUBISM_DEFORM_BRUSH_INTERCEPT)
                        .contains(perm)) {
                    throw new CubismPermissionException("denied: " + perm);
                }
            });
            assertDoesNotThrow(() -> interceptBus.subscribe(DeformBrushLifecycleEvent.BeforeVeto.class, e -> {}));
        } finally {
            scheduler.shutdown();
        }
    }

    private static RuntimeDeformBrushService newV5305Service(final DeformBrushLifecycleEvents lifecycleEvents) {
        RuntimeDeformBrushServiceTest.FakeAppSetting.INSTANCE = new RuntimeDeformBrushServiceTest.FakeAppSetting();
        final VerifiedMemberResolver resolver = TestVerifiedResolvers.create(
                "5.3.05",
                DeformBrushVerificationManifest.ADAPTER_SLICE_ID_V5_3_04,
                DeformBrushVerificationManifest.CAPABILITY_IDS_V5_3_04,
                RuntimeDeformBrushServiceTest.buildSelectors(true, true),
                DeformBrushLifecycleEventsTest.class.getClassLoader());
        return new RuntimeDeformBrushService(resolver, lifecycleEvents, null, DIRECT_EDT);
    }

    private static void subscribeAll(
            final RuntimeEventBroker broker, final RuntimeEventBroker.Owner owner, final List<String> events) {
        broker.subscribe(
                owner.key(),
                DeformBrushLifecycleEvent.BeforeVeto.class,
                e -> events.add("Domain:BeforeVeto:" + e.operation() + ":" + e.kind()));
        broker.subscribe(
                owner.key(),
                DeformBrushLifecycleEvent.Before.class,
                e -> events.add("Domain:Before:" + e.operation() + ":" + e.kind()));
        broker.subscribe(
                owner.key(),
                DeformBrushLifecycleEvent.On.class,
                e -> events.add("Domain:On:" + e.operation() + ":" + e.kind()));
        broker.subscribe(
                owner.key(),
                DeformBrushLifecycleEvent.After.class,
                e -> events.add("Domain:After:" + e.operation() + ":" + e.kind() + ":" + e.succeeded()));
        broker.subscribe(
                owner.key(),
                CubismOperationLifecycleEvent.Before.class,
                e -> events.add("Semantic:Before:"
                        + e.operation().operation()
                        + ":"
                        + e.operation().origin()
                        + ":"
                        + e.operation().subjectId().orElse("")));
        broker.subscribe(
                owner.key(),
                CubismOperationLifecycleEvent.On.class,
                e -> events.add("Semantic:On:" + e.operation().operation()));
        broker.subscribe(
                owner.key(),
                CubismOperationLifecycleEvent.After.class,
                e -> events.add("Semantic:After:" + e.operation().operation() + ":" + e.confirmed()));
    }
}
