package dev.turboism.adapter.cubism.textureatlas;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.diagnostics.CubismFacadeAuditEvent;
import dev.turboism.permissions.CubismPermissionGate;
import dev.turboism.sdk.cubism.textureatlas.*;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasLayoutApplyStatus;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasLayoutConstraints;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasLayoutFailureCode;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasLayoutItem;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasLayoutPlan;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasLayoutSnapshot;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasPlacement;
import dev.turboism.sdk.permission.PluginPermission;
import dev.turboism.test.Stubs;
import dev.turboism.test.concurrent.Await;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

class RuntimeTextureAtlasLayoutServiceTest {

    private static final TextureAtlasLayoutConstraints CONSTRAINTS =
            new TextureAtlasLayoutConstraints(16, 8, 1, 1, 1, false, false);
    private static final List<TextureAtlasLayoutItem> ITEMS =
            List.of(new TextureAtlasLayoutItem("texture-a", 4, 3), new TextureAtlasLayoutItem("texture-b", 2, 2));
    private static final TextureAtlasLayoutPlan CURRENT = plan(1, 6);

    @Test
    void completePolygonPlansValidateRealContoursSpacingAndTargetFreshness() {
        var inputs = List.of(
                new TextureAtlasLayoutItem("a", 64, 64, TextureAtlasOutline.rect(10, 10)),
                new TextureAtlasLayoutItem("b", 64, 64, TextureAtlasOutline.rect(10, 10)));
        var current = new TextureAtlasAuthoringState(
                "doc",
                "model",
                "atlas",
                1,
                new TextureAtlasLayoutConstraints(64, 64, 2, 4, 2, false, false),
                inputs,
                new TextureAtlasLayoutPlan(64, 64, 1, List.of()));
        var provider = new RecordingProvider(current);
        var coordinator = new TextureAtlasLayoutCoordinator();
        coordinator.connect(provider);
        var service = service(coordinator, permissions(), new ArrayList<>());
        var snapshot = service.current().orElseThrow();
        var valid = polygonPlan(16, 0, 1);
        assertEquals(
                Optional.of(TextureAtlasLayoutApplyStatus.APPLIED),
                service.apply(snapshot.target(), valid).status());
        assertEquals(
                Optional.of(TextureAtlasLayoutFailureCode.PLAN_INVALID),
                service.apply(snapshot.target(), polygonPlan(12, 0, 1)).failureCode());
        assertEquals(
                Optional.of(TextureAtlasLayoutFailureCode.PLAN_INVALID),
                service.apply(snapshot.target(), polygonPlan(16, 90, 1)).failureCode());
        assertEquals(
                Optional.of(TextureAtlasLayoutFailureCode.PLAN_INVALID),
                service.apply(snapshot.target(), polygonPlan(16, 0, .5)).failureCode());
        provider.state = new TextureAtlasAuthoringState(
                "doc", "model", "atlas", 2, current.constraints(), inputs, current.currentPlan());
        assertEquals(
                Optional.of(TextureAtlasLayoutFailureCode.TARGET_STALE),
                service.apply(snapshot.target(), valid).failureCode());
        assertEquals(1, provider.applyCount.get());
    }

    @Test
    void completePolygonPlansHonorAllowRotationAndAllowScalingConstraints() {
        var inputs = List.of(
                new TextureAtlasLayoutItem("a", 64, 64, TextureAtlasOutline.rect(10, 10)),
                new TextureAtlasLayoutItem("b", 64, 64, TextureAtlasOutline.rect(10, 10)));

        // Both rotation and scaling allowed: arbitrary rotation and non-unit scale succeed.
        var bothAllowed = new TextureAtlasAuthoringState(
                "doc",
                "model",
                "atlas",
                1,
                new TextureAtlasLayoutConstraints(64, 64, 2, 4, 2, true, true),
                inputs,
                new TextureAtlasLayoutPlan(64, 64, 1, List.of()));
        var providerBoth = new RecordingProvider(bothAllowed);
        var coordBoth = new TextureAtlasLayoutCoordinator();
        coordBoth.connect(providerBoth);
        var svcBoth = service(coordBoth, permissions(), new ArrayList<>());
        var snapBoth = svcBoth.current().orElseThrow();
        assertEquals(
                Optional.of(TextureAtlasLayoutApplyStatus.APPLIED),
                svcBoth.apply(snapBoth.target(), polygonPlan(24, 45, 0.75)).status());

        // Rotation allowed, scaling disallowed: rotation succeeds, scaling fails.
        var rotationOnly = new TextureAtlasAuthoringState(
                "doc",
                "model",
                "atlas",
                1,
                new TextureAtlasLayoutConstraints(64, 64, 2, 4, 2, true, false),
                inputs,
                new TextureAtlasLayoutPlan(64, 64, 1, List.of()));
        var providerRot = new RecordingProvider(rotationOnly);
        var coordRot = new TextureAtlasLayoutCoordinator();
        coordRot.connect(providerRot);
        var svcRot = service(coordRot, permissions(), new ArrayList<>());
        var snapRot = svcRot.current().orElseThrow();
        assertEquals(
                Optional.of(TextureAtlasLayoutApplyStatus.APPLIED),
                svcRot.apply(snapRot.target(), polygonPlan(24, 45, 1.0)).status());
        assertEquals(
                Optional.of(TextureAtlasLayoutFailureCode.PLAN_INVALID),
                svcRot.apply(snapRot.target(), polygonPlan(24, 45, 0.75)).failureCode());

        // Scaling allowed, rotation disallowed: scaling succeeds, rotation fails.
        var scaleOnly = new TextureAtlasAuthoringState(
                "doc",
                "model",
                "atlas",
                1,
                new TextureAtlasLayoutConstraints(64, 64, 2, 4, 2, false, true),
                inputs,
                new TextureAtlasLayoutPlan(64, 64, 1, List.of()));
        var providerScale = new RecordingProvider(scaleOnly);
        var coordScale = new TextureAtlasLayoutCoordinator();
        coordScale.connect(providerScale);
        var svcScale = service(coordScale, permissions(), new ArrayList<>());
        var snapScale = svcScale.current().orElseThrow();
        assertEquals(
                Optional.of(TextureAtlasLayoutApplyStatus.APPLIED),
                svcScale.apply(snapScale.target(), polygonPlan(24, 0, 0.75)).status());
        assertEquals(
                Optional.of(TextureAtlasLayoutFailureCode.PLAN_INVALID),
                svcScale.apply(snapScale.target(), polygonPlan(24, 45, 0.75)).failureCode());
    }

    private static TextureAtlasLayoutPlan polygonPlan(double secondX, double angle, double scale) {
        var page = new TextureAtlasPolygonPlan(
                64,
                64,
                1D,
                List.of(
                        new TextureAtlasPolygonPlacement("a", 2, 2, 0, 1),
                        new TextureAtlasPolygonPlacement("b", secondX, 2, angle, scale)),
                List.of(),
                TextureAtlasLayoutBackend.AUTO,
                java.util.Map.of());
        return new TextureAtlasLayoutPlan(64, 64, 1, List.of("packed"), List.of(), 1D, List.of(), List.of(page));
    }

    @Test
    void completeAtlasAcceptsExplicitSizesAndChecksTheirOwnEdgeMargins() {
        final RecordingProvider provider = new RecordingProvider(state(7));
        final TextureAtlasLayoutCoordinator coordinator = new TextureAtlasLayoutCoordinator();
        coordinator.connect(provider);
        final var service = service(coordinator, permissions(), new ArrayList<>());
        final var snapshot = service.current().orElseThrow();
        final var placements = List.of(
                new TextureAtlasPlacement("texture-a", 0, 1, 1, 4, 3, false),
                new TextureAtlasPlacement("texture-b", 0, 6, 1, 2, 2, false));
        final var valid = new TextureAtlasLayoutPlan(
                32,
                16,
                1,
                List.of("folder"),
                placements,
                1D,
                List.of(new dev.turboism.sdk.cubism.textureatlas.TextureAtlasPageSize(32, 16)));
        assertEquals(
                Optional.of(TextureAtlasLayoutApplyStatus.APPLIED),
                service.apply(snapshot.target(), valid).status());
        final var invalid = new TextureAtlasLayoutPlan(
                32,
                16,
                1,
                List.of("folder"),
                placements,
                1D,
                List.of(new dev.turboism.sdk.cubism.textureatlas.TextureAtlasPageSize(8, 8)));
        assertEquals(
                Optional.of(TextureAtlasLayoutFailureCode.PLAN_INVALID),
                service.apply(snapshot.target(), invalid).failureCode());
        assertEquals(1, provider.applyCount.get());
    }

    @Test
    void providerConnectedBeforeTheSessionBrokerAcceptsTheLaterBroker() {
        final RecordingProvider provider = new RecordingProvider(state(7));
        final TextureAtlasLayoutCoordinator coordinator = new TextureAtlasLayoutCoordinator();

        coordinator.connect(provider);

        assertEquals(0, provider.brokerAttachments.get(), "host binding must not forward a null broker");

        coordinator.attachEventBroker(
                new dev.turboism.core.event.RuntimeEventBroker(dev.turboism.testkit.RuntimeTestKit.scheduler()));

        assertEquals(1, provider.brokerAttachments.get());
    }

    @Test
    void currentIssuesOwnerBoundTargetAndApplyChecksWritePermissionBeforeProviderMutation() {
        final RecordingProvider provider = new RecordingProvider(state(7));
        final TextureAtlasLayoutCoordinator coordinator = new TextureAtlasLayoutCoordinator();
        coordinator.connect(provider);
        final List<CubismFacadeAuditEvent> audit = new ArrayList<>();
        final RuntimeTextureAtlasLayoutService readOnly = service(coordinator, List.of(readPermission()), audit);

        final TextureAtlasLayoutSnapshot snapshot = readOnly.current().orElseThrow();
        final var denied = readOnly.apply(snapshot.target(), plan(1, 7));

        assertEquals(Optional.of(TextureAtlasLayoutFailureCode.PERMISSION_DENIED), denied.failureCode());
        assertEquals(0, provider.applyCount.get());
        assertEquals(1, audit.size());
        assertEquals("textureAtlasLayouts.apply", audit.get(0).operationId());
    }

    @Test
    void completeValidPlanAppliesOnceAndNoChangeIsStructured() {
        final RecordingProvider provider = new RecordingProvider(state(7));
        final TextureAtlasLayoutCoordinator coordinator = new TextureAtlasLayoutCoordinator();
        coordinator.connect(provider);
        final RuntimeTextureAtlasLayoutService service = service(coordinator, permissions(), new ArrayList<>());
        final TextureAtlasLayoutSnapshot snapshot = service.current().orElseThrow();

        final var changed = service.apply(snapshot.target(), plan(1, 7));
        provider.state = state(8, plan(1, 7));
        final TextureAtlasLayoutSnapshot refreshed = service.current().orElseThrow();
        final var unchanged = service.apply(refreshed.target(), plan(1, 7));

        assertEquals(Optional.of(TextureAtlasLayoutApplyStatus.APPLIED), changed.status());
        assertEquals(Optional.of(TextureAtlasLayoutApplyStatus.NO_CHANGE), unchanged.status());
        assertEquals(2, provider.applyCount.get());
    }

    @Test
    void aLifecycleVetoLeavesTheAtlasUnchangedAndReportsVetoed() {
        final RecordingProvider provider = new RecordingProvider(state(7));
        final TextureAtlasLayoutCoordinator coordinator = new TextureAtlasLayoutCoordinator();
        coordinator.connect(provider);
        final RuntimeTextureAtlasLayoutService service = service(coordinator, permissions(), new ArrayList<>());
        final dev.turboism.core.runtime.RuntimeScheduler scheduler = dev.turboism.testkit.RuntimeTestKit.scheduler();
        try {
            final dev.turboism.core.event.RuntimeEventBroker broker =
                    new dev.turboism.core.event.RuntimeEventBroker(scheduler);
            final var owner = broker.admit("dev.test.texture-atlas.apply.veto");
            broker.subscribe(
                    owner.key(),
                    dev.turboism.sdk.cubism.event.TextureAtlasLifecycleEvent.BeforeVeto.class,
                    event -> event.cancel("manual UV layout locked"));
            owner.activate();
            // The service publishes its own lifecycle states and the coordinator owns the apply
            // serialization, so both publishers receive the session broker.
            service.attachEventBroker(broker);
            coordinator.attachEventBroker(broker);
            final TextureAtlasLayoutSnapshot snapshot = service.current().orElseThrow();

            final var vetoed = service.apply(snapshot.target(), plan(1, 7));

            assertEquals(Optional.of(TextureAtlasLayoutFailureCode.VETOED), vetoed.failureCode());
            assertEquals(0, provider.applyCount.get(), "a vetoed apply never reaches the provider");
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void rejectsIncompleteScaledMarginAndPaddingViolationsBeforeProviderMutation() {
        final RecordingProvider provider = new RecordingProvider(state(7));
        final TextureAtlasLayoutCoordinator coordinator = new TextureAtlasLayoutCoordinator();
        coordinator.connect(provider);
        final RuntimeTextureAtlasLayoutService service = service(coordinator, permissions(), new ArrayList<>());
        final TextureAtlasLayoutSnapshot snapshot = service.current().orElseThrow();

        final List<TextureAtlasLayoutPlan> invalid = List.of(
                new TextureAtlasLayoutPlan(
                        16, 8, 1, List.of(new TextureAtlasPlacement("texture-a", 0, 1, 1, 4, 3, false))),
                new TextureAtlasLayoutPlan(
                        16,
                        8,
                        1,
                        List.of(
                                new TextureAtlasPlacement("texture-a", 0, 1, 1, 3, 3, false),
                                new TextureAtlasPlacement("texture-b", 0, 6, 1, 2, 2, false))),
                new TextureAtlasLayoutPlan(
                        16,
                        8,
                        1,
                        List.of(
                                new TextureAtlasPlacement("texture-a", 0, 0, 1, 4, 3, false),
                                new TextureAtlasPlacement("texture-b", 0, 6, 1, 2, 2, false))),
                new TextureAtlasLayoutPlan(
                        16,
                        8,
                        1,
                        List.of(
                                new TextureAtlasPlacement("texture-a", 0, 1, 1, 4, 3, false),
                                new TextureAtlasPlacement("texture-b", 0, 5, 1, 2, 2, false))));

        for (TextureAtlasLayoutPlan plan : invalid) {
            assertEquals(
                    Optional.of(TextureAtlasLayoutFailureCode.PLAN_INVALID),
                    service.apply(snapshot.target(), plan).failureCode());
        }
        assertEquals(0, provider.applyCount.get());
    }

    @Test
    void completeAtlasValidationHonorsAllowRotationAndAllowScalingConstraints() {
        final TextureAtlasLayoutConstraints rotateOnly = new TextureAtlasLayoutConstraints(16, 8, 1, 1, 1, true, false);
        final RecordingProvider rotateProvider = new RecordingProvider(
                new TextureAtlasAuthoringState("document-a", "model-a", "atlas-a", 7, rotateOnly, ITEMS, CURRENT));
        final TextureAtlasLayoutCoordinator rotateCoordinator = new TextureAtlasLayoutCoordinator();
        rotateCoordinator.connect(rotateProvider);
        final RuntimeTextureAtlasLayoutService rotateService =
                service(rotateCoordinator, permissions(), new ArrayList<>());
        final TextureAtlasLayoutSnapshot rotateSnapshot =
                rotateService.current().orElseThrow();

        final TextureAtlasLayoutPlan rotatedUnscaled = new TextureAtlasLayoutPlan(
                16,
                8,
                1,
                List.of(
                        new TextureAtlasPlacement("texture-a", 0, 1, 1, 3, 4, true),
                        new TextureAtlasPlacement("texture-b", 0, 6, 1, 2, 2, false)));
        final TextureAtlasLayoutPlan scaled = new TextureAtlasLayoutPlan(
                16,
                8,
                1,
                List.of("Turboism Atlas 1"),
                List.of(
                        new TextureAtlasPlacement("texture-a", 0, 1, 1, 2, 2, false),
                        new TextureAtlasPlacement("texture-b", 0, 5, 1, 1, 1, false)),
                0.5);
        assertEquals(
                Optional.of(TextureAtlasLayoutApplyStatus.APPLIED),
                rotateService.apply(rotateSnapshot.target(), rotatedUnscaled).status());
        assertEquals(
                Optional.of(TextureAtlasLayoutFailureCode.PLAN_INVALID),
                rotateService.apply(rotateSnapshot.target(), scaled).failureCode());

        final TextureAtlasLayoutConstraints scaleAndRotate =
                new TextureAtlasLayoutConstraints(16, 8, 1, 1, 1, true, true);
        final RecordingProvider fullProvider = new RecordingProvider(
                new TextureAtlasAuthoringState("document-a", "model-a", "atlas-a", 7, scaleAndRotate, ITEMS, CURRENT));
        final TextureAtlasLayoutCoordinator fullCoordinator = new TextureAtlasLayoutCoordinator();
        fullCoordinator.connect(fullProvider);
        final RuntimeTextureAtlasLayoutService fullService = service(fullCoordinator, permissions(), new ArrayList<>());
        final TextureAtlasLayoutSnapshot fullSnapshot = fullService.current().orElseThrow();

        final TextureAtlasLayoutPlan rotatedAndPerPlacementScaled = new TextureAtlasLayoutPlan(
                16,
                8,
                1,
                List.of(
                        new TextureAtlasPlacement("texture-a", 0, 1, 1, 2, 2, true),
                        new TextureAtlasPlacement("texture-b", 0, 5, 1, 1, 1, false)));
        assertEquals(
                Optional.of(TextureAtlasLayoutApplyStatus.APPLIED),
                fullService.apply(fullSnapshot.target(), scaled).status());
        assertEquals(
                Optional.of(TextureAtlasLayoutApplyStatus.APPLIED),
                fullService
                        .apply(fullSnapshot.target(), rotatedAndPerPlacementScaled)
                        .status());
    }

    @Test
    void rejectsTrailingSparsePagesAndAcceptsEveryRepresentedDeclaredPage() {
        final TextureAtlasLayoutConstraints twoPages = new TextureAtlasLayoutConstraints(8, 8, 0, 0, 3, false, false);
        final List<TextureAtlasLayoutItem> items = List.of(
                new TextureAtlasLayoutItem("texture-a", 4, 3),
                new TextureAtlasLayoutItem("texture-b", 2, 2),
                new TextureAtlasLayoutItem("texture-c", 1, 1));
        final RecordingProvider provider = new RecordingProvider(new TextureAtlasAuthoringState(
                "document-a",
                "model-a",
                "atlas-a",
                7,
                twoPages,
                items,
                new TextureAtlasLayoutPlan(
                        8,
                        8,
                        1,
                        List.of(
                                new TextureAtlasPlacement("texture-a", 0, 0, 0, 4, 3, false),
                                new TextureAtlasPlacement("texture-b", 0, 4, 0, 2, 2, false),
                                new TextureAtlasPlacement("texture-c", 0, 6, 0, 1, 1, false)))));
        final TextureAtlasLayoutCoordinator coordinator = new TextureAtlasLayoutCoordinator();
        coordinator.connect(provider);
        final RuntimeTextureAtlasLayoutService service = service(coordinator, permissions(), new ArrayList<>());
        final TextureAtlasLayoutSnapshot snapshot = service.current().orElseThrow();

        final TextureAtlasLayoutPlan trailing = new TextureAtlasLayoutPlan(
                8,
                8,
                3,
                List.of(
                        new TextureAtlasPlacement("texture-a", 0, 0, 0, 4, 3, false),
                        new TextureAtlasPlacement("texture-b", 0, 4, 0, 2, 2, false),
                        new TextureAtlasPlacement("texture-c", 0, 6, 0, 1, 1, false)));
        final TextureAtlasLayoutPlan sparse = new TextureAtlasLayoutPlan(
                8,
                8,
                3,
                List.of(
                        new TextureAtlasPlacement("texture-a", 0, 0, 0, 4, 3, false),
                        new TextureAtlasPlacement("texture-b", 2, 0, 0, 2, 2, false),
                        new TextureAtlasPlacement("texture-c", 2, 2, 0, 1, 1, false)));
        final TextureAtlasLayoutPlan complete = new TextureAtlasLayoutPlan(
                8,
                8,
                3,
                List.of(
                        new TextureAtlasPlacement("texture-a", 0, 0, 0, 4, 3, false),
                        new TextureAtlasPlacement("texture-b", 1, 0, 0, 2, 2, false),
                        new TextureAtlasPlacement("texture-c", 2, 0, 0, 1, 1, false)));

        assertEquals(
                Optional.of(TextureAtlasLayoutFailureCode.PLAN_INVALID),
                service.apply(snapshot.target(), trailing).failureCode());
        assertEquals(
                Optional.of(TextureAtlasLayoutFailureCode.PLAN_INVALID),
                service.apply(snapshot.target(), sparse).failureCode());
        assertEquals(
                Optional.of(TextureAtlasLayoutApplyStatus.APPLIED),
                service.apply(snapshot.target(), complete).status());
        assertEquals(1, provider.applyCount.get());
    }

    @Test
    void replacementAndCrossServiceTargetsFailClosedAsStale() {
        final RecordingProvider first = new RecordingProvider(state(7));
        final RecordingProvider second = new RecordingProvider(state(8));
        final TextureAtlasLayoutCoordinator coordinator = new TextureAtlasLayoutCoordinator();
        coordinator.connect(first);
        final RuntimeTextureAtlasLayoutService owner = service(coordinator, permissions(), new ArrayList<>());
        final RuntimeTextureAtlasLayoutService other = service(coordinator, permissions(), new ArrayList<>());
        final TextureAtlasLayoutSnapshot old = owner.current().orElseThrow();

        assertEquals(
                Optional.of(TextureAtlasLayoutFailureCode.TARGET_STALE),
                other.apply(old.target(), plan(1, 7)).failureCode());
        coordinator.connect(second);
        assertEquals(
                Optional.of(TextureAtlasLayoutFailureCode.TARGET_STALE),
                owner.apply(old.target(), plan(1, 7)).failureCode());
        assertEquals(0, first.applyCount.get());
        assertEquals(0, second.applyCount.get());
        assertNotEquals(old.target(), owner.current().orElseThrow().target());
    }

    @Test
    void planningStateChangeWithUnchangedRevisionFailsClosed() {
        final RecordingProvider provider = new RecordingProvider(state(7));
        final TextureAtlasLayoutCoordinator coordinator = new TextureAtlasLayoutCoordinator();
        coordinator.connect(provider);
        final RuntimeTextureAtlasLayoutService service = service(coordinator, permissions(), new ArrayList<>());
        final TextureAtlasLayoutSnapshot snapshot = service.current().orElseThrow();
        provider.state = new TextureAtlasAuthoringState(
                "document-a",
                "model-a",
                "atlas-a",
                7,
                new TextureAtlasLayoutConstraints(16, 8, 2, 1, 1, false, false),
                ITEMS,
                CURRENT);

        assertEquals(
                Optional.of(TextureAtlasLayoutFailureCode.TARGET_STALE),
                service.apply(snapshot.target(), plan(1, 7)).failureCode());
        assertEquals(0, provider.applyCount.get());
    }

    @Test
    void providerFailuresAreSanitizedAndErrorsDeactivateBeforeRethrow() {
        final ThrowingProvider runtimeFailure = new ThrowingProvider(new IllegalStateException("host-secret"));
        final TextureAtlasLayoutCoordinator first = new TextureAtlasLayoutCoordinator();
        first.connect(runtimeFailure);
        final RuntimeTextureAtlasLayoutService readService = service(first, permissions(), new ArrayList<>());
        assertTrue(readService.current().isEmpty());

        final ThrowingProvider errorProvider = new ThrowingProvider(new AssertionError("host-error"));
        final TextureAtlasLayoutCoordinator second = new TextureAtlasLayoutCoordinator();
        second.connect(errorProvider);
        final RuntimeTextureAtlasLayoutService errorService = service(second, permissions(), new ArrayList<>());
        org.junit.jupiter.api.Assertions.assertThrows(AssertionError.class, errorService::current);
        assertTrue(errorService.current().isEmpty());

        final ApplyThrowingProvider applyRuntime =
                new ApplyThrowingProvider(state(7), new IllegalStateException("apply-secret"));
        final TextureAtlasLayoutCoordinator third = new TextureAtlasLayoutCoordinator();
        third.connect(applyRuntime);
        final RuntimeTextureAtlasLayoutService applyService = service(third, permissions(), new ArrayList<>());
        final TextureAtlasLayoutSnapshot target = applyService.current().orElseThrow();
        assertEquals(
                Optional.of(TextureAtlasLayoutFailureCode.PROVIDER_FAILED),
                applyService.apply(target.target(), plan(1, 7)).failureCode());

        final ApplyThrowingProvider applyError = new ApplyThrowingProvider(state(7), new AssertionError("apply-error"));
        final TextureAtlasLayoutCoordinator fourth = new TextureAtlasLayoutCoordinator();
        fourth.connect(applyError);
        final RuntimeTextureAtlasLayoutService applyErrorService = service(fourth, permissions(), new ArrayList<>());
        final TextureAtlasLayoutSnapshot errorTarget =
                applyErrorService.current().orElseThrow();
        org.junit.jupiter.api.Assertions.assertThrows(
                AssertionError.class, () -> applyErrorService.apply(errorTarget.target(), plan(1, 7)));
        assertTrue(applyErrorService.current().isEmpty());
    }

    @Test
    void coordinatorSerializesProviderMutationAndFailsClosedAfterDeactivateOrClose() throws Exception {
        final BlockingProvider provider = new BlockingProvider(state(7));
        final TextureAtlasLayoutCoordinator coordinator = new TextureAtlasLayoutCoordinator();
        coordinator.connect(provider);
        final RuntimeTextureAtlasLayoutService service = service(coordinator, permissions(), new ArrayList<>());
        final TextureAtlasLayoutSnapshot first = service.current().orElseThrow();
        final TextureAtlasLayoutSnapshot second = service.current().orElseThrow();

        final Thread one = new Thread(() -> service.apply(first.target(), plan(1, 7)));
        final Thread two = new Thread(() -> service.apply(second.target(), plan(1, 7)));
        one.start();
        assertTrue(provider.entered.await(5, TimeUnit.SECONDS));
        two.start();
        Await.condition(
                "thread two blocked waiting for coordinator lock",
                () -> two.getState() == Thread.State.BLOCKED,
                Duration.ofSeconds(5));
        assertEquals(1, provider.active.get());
        assertEquals(1, provider.maxActive.get());
        provider.release.countDown();
        one.join(5000);
        two.join(5000);
        assertEquals(1, provider.maxActive.get());

        final TextureAtlasLayoutSnapshot stale = service.current().orElseThrow();
        coordinator.deactivate();
        assertFalse(service.current().isPresent());
        assertEquals(
                Optional.of(TextureAtlasLayoutFailureCode.CAPABILITY_UNAVAILABLE),
                service.apply(stale.target(), plan(1, 7)).failureCode());
        coordinator.close();
        assertEquals(
                Optional.of(TextureAtlasLayoutFailureCode.RUNTIME_CLOSED),
                service.apply(stale.target(), plan(1, 7)).failureCode());
    }

    @Test
    void isAvailableReflectsTheBackendState() {
        final TextureAtlasLayoutCoordinator coordinator = new TextureAtlasLayoutCoordinator();
        final RuntimeTextureAtlasLayoutService service = service(coordinator, permissions(), new ArrayList<>());

        assertFalse(service.isAvailable(), "no provider and no native invocation means unavailable");

        coordinator.connect(new RecordingProvider(state(7)));
        assertTrue(service.isAvailable(), "a connected provider makes the service available");

        coordinator.deactivate();
        assertFalse(service.isAvailable(), "a detached provider reports unavailable again");
    }

    @Test
    void coordinatorOnlyBrokerAttachmentPublishesLifecycleForAllNativeOutcomesAndDerivedViews() {
        final TextureAtlasLayoutCoordinator coordinator = new TextureAtlasLayoutCoordinator();
        final RuntimeTextureAtlasLayoutService rootService = service(coordinator, permissions(), new ArrayList<>());
        final RuntimeTextureAtlasLayoutService derivedService = rootService.withPermissionGate(
                new CubismPermissionGate("plugin.derived", permissions(), ignored -> {}, Clock.systemUTC()));
        final dev.turboism.core.runtime.RuntimeScheduler scheduler = dev.turboism.testkit.RuntimeTestKit.scheduler();
        try {
            final dev.turboism.core.event.RuntimeEventBroker broker =
                    new dev.turboism.core.event.RuntimeEventBroker(scheduler);
            final var owner = broker.admit("dev.test.texture-atlas.native-apply.outcomes");
            final List<String> phases = new java.util.concurrent.CopyOnWriteArrayList<>();
            final java.util.concurrent.atomic.AtomicBoolean shouldVeto =
                    new java.util.concurrent.atomic.AtomicBoolean(false);
            broker.subscribe(
                    owner.key(), dev.turboism.sdk.cubism.event.TextureAtlasLifecycleEvent.BeforeVeto.class, event -> {
                        phases.add("veto:" + event.operation());
                        if (shouldVeto.get()) {
                            event.cancel("locked");
                        }
                    });
            broker.subscribe(
                    owner.key(),
                    dev.turboism.sdk.cubism.event.TextureAtlasLifecycleEvent.Before.class,
                    event -> phases.add("before:" + event.operation()));
            broker.subscribe(
                    owner.key(),
                    dev.turboism.sdk.cubism.event.TextureAtlasLifecycleEvent.On.class,
                    event -> phases.add("on:" + event.operation()));
            broker.subscribe(
                    owner.key(),
                    dev.turboism.sdk.cubism.event.TextureAtlasLifecycleEvent.After.class,
                    event -> phases.add("after:" + event.operation() + ":" + event.succeeded()));
            owner.activate();

            // Production wiring: attach broker ONLY on the coordinator, never on the service.
            coordinator.attachEventBroker(broker);

            // 1. Vetoed via root service.
            shouldVeto.set(true);
            final AtomicInteger actionCalls = new AtomicInteger();
            final var vetoedInvocation = new TextureAtlasNativeInvocationCoordinator.Invocation(
                    new Object(), 1L, new Object(), Thread.currentThread(), null);
            final var vetoed = rootService.applyNative(
                    vetoedInvocation,
                    () -> {
                        actionCalls.incrementAndGet();
                        return TextureAtlasLayoutProvider.ApplyOutcome.APPLIED;
                    },
                    "rejected");
            broker.awaitPendingDeliveries(Duration.ofSeconds(2));
            assertEquals(Optional.of(TextureAtlasLayoutFailureCode.VETOED), vetoed.failureCode());
            assertEquals(0, actionCalls.get());
            assertFalse(vetoedInvocation.handled());
            assertEquals(List.of("veto:APPLY_LAYOUT"), List.copyOf(phases));

            // 2. APPLIED via withPermissionGate-derived view.
            phases.clear();
            shouldVeto.set(false);
            final var appliedInvocation = new TextureAtlasNativeInvocationCoordinator.Invocation(
                    new Object(), 1L, new Object(), Thread.currentThread(), null);
            final var applied = derivedService.applyNative(
                    appliedInvocation, () -> TextureAtlasLayoutProvider.ApplyOutcome.APPLIED, "rejected");
            broker.awaitPendingDeliveries(Duration.ofSeconds(2));
            assertEquals(Optional.of(TextureAtlasLayoutApplyStatus.APPLIED), applied.status());
            assertTrue(appliedInvocation.handled());
            assertEquals(
                    List.of("veto:APPLY_LAYOUT", "before:APPLY_LAYOUT", "on:APPLY_LAYOUT", "after:APPLY_LAYOUT:true"),
                    List.copyOf(phases));

            // 3. NO_CHANGE publishes On and After(true) and marks handled.
            phases.clear();
            final var noChangeInvocation = new TextureAtlasNativeInvocationCoordinator.Invocation(
                    new Object(), 1L, new Object(), Thread.currentThread(), null);
            final var noChange = rootService.applyNative(
                    noChangeInvocation, () -> TextureAtlasLayoutProvider.ApplyOutcome.NO_CHANGE, "rejected");
            broker.awaitPendingDeliveries(Duration.ofSeconds(2));
            assertEquals(Optional.of(TextureAtlasLayoutApplyStatus.NO_CHANGE), noChange.status());
            assertTrue(noChangeInvocation.handled());
            assertEquals(
                    List.of("veto:APPLY_LAYOUT", "before:APPLY_LAYOUT", "on:APPLY_LAYOUT", "after:APPLY_LAYOUT:true"),
                    List.copyOf(phases));

            // 4. REJECTED skips On, publishes After(false), leaves handled false.
            phases.clear();
            final var rejectedInvocation = new TextureAtlasNativeInvocationCoordinator.Invocation(
                    new Object(), 1L, new Object(), Thread.currentThread(), null);
            final var rejected = derivedService.applyNative(
                    rejectedInvocation, () -> TextureAtlasLayoutProvider.ApplyOutcome.REJECTED, "rejected-msg");
            broker.awaitPendingDeliveries(Duration.ofSeconds(2));
            assertEquals(Optional.of(TextureAtlasLayoutFailureCode.PROVIDER_REJECTED), rejected.failureCode());
            assertEquals(Optional.of("rejected-msg"), rejected.message());
            assertFalse(rejectedInvocation.handled());
            assertEquals(
                    List.of("veto:APPLY_LAYOUT", "before:APPLY_LAYOUT", "after:APPLY_LAYOUT:false"),
                    List.copyOf(phases));

            // 5. RuntimeException publishes paired After(false), returns PROVIDER_FAILED, leaves handled false.
            phases.clear();
            final var runtimeFailInvocation = new TextureAtlasNativeInvocationCoordinator.Invocation(
                    new Object(), 1L, new Object(), Thread.currentThread(), null);
            final var runtimeFailed = rootService.applyNative(
                    runtimeFailInvocation,
                    () -> {
                        throw new IllegalStateException("native write boom");
                    },
                    "rejected");
            broker.awaitPendingDeliveries(Duration.ofSeconds(2));
            assertEquals(Optional.of(TextureAtlasLayoutFailureCode.PROVIDER_FAILED), runtimeFailed.failureCode());
            assertFalse(runtimeFailInvocation.handled());
            assertEquals(
                    List.of("veto:APPLY_LAYOUT", "before:APPLY_LAYOUT", "after:APPLY_LAYOUT:false"),
                    List.copyOf(phases));

            // 6. Error publishes paired After(false), leaves handled false, and propagates the Error.
            phases.clear();
            final var errorInvocation = new TextureAtlasNativeInvocationCoordinator.Invocation(
                    new Object(), 1L, new Object(), Thread.currentThread(), null);
            org.junit.jupiter.api.Assertions.assertThrows(
                    AssertionError.class,
                    () -> rootService.applyNative(
                            errorInvocation,
                            () -> {
                                throw new AssertionError("native error");
                            },
                            "rejected"));
            broker.awaitPendingDeliveries(Duration.ofSeconds(2));
            assertFalse(errorInvocation.handled());
            assertEquals(
                    List.of("veto:APPLY_LAYOUT", "before:APPLY_LAYOUT", "after:APPLY_LAYOUT:false"),
                    List.copyOf(phases));
        } finally {
            scheduler.shutdown();
        }
    }

    private static RuntimeTextureAtlasLayoutService service(
            final TextureAtlasLayoutCoordinator coordinator,
            final List<PluginPermission> permissions,
            final List<CubismFacadeAuditEvent> audit) {
        return new RuntimeTextureAtlasLayoutService(
                coordinator,
                new CubismPermissionGate("plugin.texture-atlas", permissions, audit::add, Clock.systemUTC()));
    }

    private static List<PluginPermission> permissions() {
        return List.of(readPermission(), permission(RuntimeTextureAtlasLayoutService.WRITE_PERMISSION));
    }

    private static PluginPermission readPermission() {
        return permission(RuntimeTextureAtlasLayoutService.READ_PERMISSION);
    }

    private static PluginPermission permission(final String id) {
        return Stubs.permission(id, "test", "test");
    }

    private static TextureAtlasAuthoringState state(final long revision) {
        return state(revision, CURRENT);
    }

    private static TextureAtlasAuthoringState state(final long revision, final TextureAtlasLayoutPlan current) {
        return new TextureAtlasAuthoringState(
                "document-a", "model-a", "atlas-a", revision, CONSTRAINTS, ITEMS, current);
    }

    private static TextureAtlasLayoutPlan plan(final int firstX, final int secondX) {
        return new TextureAtlasLayoutPlan(
                16,
                8,
                1,
                List.of(
                        new TextureAtlasPlacement("texture-a", 0, firstX, 1, 4, 3, false),
                        new TextureAtlasPlacement("texture-b", 0, secondX, 1, 2, 2, false)));
    }

    private static class RecordingProvider implements TextureAtlasLayoutProvider {
        volatile TextureAtlasAuthoringState state;
        final AtomicInteger applyCount = new AtomicInteger();
        final AtomicInteger brokerAttachments = new AtomicInteger();

        RecordingProvider(final TextureAtlasAuthoringState state) {
            this.state = state;
        }

        @Override
        public void attachEventBroker(final dev.turboism.core.event.RuntimeEventBroker broker) {
            // The production capture rejects a null broker, so this fake must reject it too.
            java.util.Objects.requireNonNull(broker, "broker");
            brokerAttachments.incrementAndGet();
        }

        @Override
        public Optional<TextureAtlasAuthoringState> current() {
            return Optional.ofNullable(state);
        }

        @Override
        public ApplyOutcome apply(final TextureAtlasAuthoringState expected, final TextureAtlasLayoutPlan plan) {
            applyCount.incrementAndGet();
            return plan.equals(state.currentPlan()) ? ApplyOutcome.NO_CHANGE : ApplyOutcome.APPLIED;
        }
    }

    private static final class ThrowingProvider implements TextureAtlasLayoutProvider {
        private final Throwable failure;

        ThrowingProvider(final Throwable failure) {
            this.failure = failure;
        }

        @Override
        public Optional<TextureAtlasAuthoringState> current() {
            if (failure instanceof Error error) throw error;
            throw (RuntimeException) failure;
        }

        @Override
        public ApplyOutcome apply(final TextureAtlasAuthoringState expected, final TextureAtlasLayoutPlan plan) {
            return ApplyOutcome.REJECTED;
        }
    }

    private static final class ApplyThrowingProvider extends RecordingProvider {
        private final Throwable failure;

        ApplyThrowingProvider(final TextureAtlasAuthoringState state, final Throwable failure) {
            super(state);
            this.failure = failure;
        }

        @Override
        public ApplyOutcome apply(final TextureAtlasAuthoringState expected, final TextureAtlasLayoutPlan plan) {
            if (failure instanceof Error error) throw error;
            throw (RuntimeException) failure;
        }
    }

    private static final class BlockingProvider extends RecordingProvider {
        final CountDownLatch entered = new CountDownLatch(1);
        final CountDownLatch release = new CountDownLatch(1);
        final AtomicInteger active = new AtomicInteger();
        final AtomicInteger maxActive = new AtomicInteger();

        BlockingProvider(final TextureAtlasAuthoringState state) {
            super(state);
        }

        @Override
        public ApplyOutcome apply(final TextureAtlasAuthoringState expected, final TextureAtlasLayoutPlan plan) {
            final int count = active.incrementAndGet();
            maxActive.accumulateAndGet(count, Math::max);
            entered.countDown();
            try {
                release.await(5, TimeUnit.SECONDS);
                return ApplyOutcome.APPLIED;
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
                return ApplyOutcome.REJECTED;
            } finally {
                active.decrementAndGet();
            }
        }
    }
}
