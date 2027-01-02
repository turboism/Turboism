package dev.turboism.adapter.host;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.editor.texture.lifecycle.ModelImageLifecycleEvents;
import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.runtime.RuntimeScheduler;
import dev.turboism.sdk.cubism.EditorLifecycleSnapshot;
import dev.turboism.sdk.cubism.deformbrush.DeformBrushKind;
import dev.turboism.sdk.cubism.event.AnimationParameterBookmarkLifecycleEvent;
import dev.turboism.sdk.cubism.event.AnimationParameterGroupLifecycleEvent;
import dev.turboism.sdk.cubism.event.AnimationResourceLifecycleEvent;
import dev.turboism.sdk.cubism.event.AuthoringTransactionLifecycleEvent;
import dev.turboism.sdk.cubism.event.EditSessionLifecycleEvent;
import dev.turboism.sdk.cubism.event.EditorStartupEvent;
import dev.turboism.sdk.cubism.event.MeshEditLifecycleEvent;
import dev.turboism.sdk.cubism.event.MirrorRelationLifecycleEvent;
import dev.turboism.sdk.cubism.event.ModelObjectLifecycleEvent;
import dev.turboism.sdk.cubism.event.ModelTemplateLifecycleEvent;
import dev.turboism.sdk.cubism.event.ParameterControllerLifecycleEvent;
import dev.turboism.sdk.cubism.event.ParameterStructureLifecycleEvent;
import dev.turboism.sdk.cubism.event.PhysicsBakeLifecycleEvent;
import dev.turboism.sdk.cubism.event.PhysicsSettingsLifecycleEvent;
import dev.turboism.sdk.cubism.event.PsdTextureReplaceLifecycleEvent;
import dev.turboism.sdk.cubism.event.ShapeCopyPasteLifecycleEvent;
import dev.turboism.sdk.cubism.guide.GuideId;
import dev.turboism.sdk.cubism.id.DocumentId;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.id.RawImageId;
import dev.turboism.sdk.cubism.model.ModelObjectKind;
import dev.turboism.sdk.cubism.modeling.ArtMeshMirrorLifecycleEvent;
import dev.turboism.sdk.cubism.modeling.DeformBrushLifecycleEvent;
import dev.turboism.sdk.cubism.modeling.ModelImageLifecycleEvent;
import dev.turboism.sdk.cubism.modeling.ModelingGuideLifecycleEvent;
import dev.turboism.sdk.cubism.modeling.ModelingSoloLifecycleEvent;
import dev.turboism.sdk.cubism.modeling.ModelingTempSnapshotLifecycleEvent;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionOutcome;
import dev.turboism.sdk.event.CancellableEvent;
import dev.turboism.sdk.event.TurboismEvent;
import dev.turboism.testkit.RuntimeTestKit;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;
import org.junit.jupiter.api.Test;

class HostSessionCoordinatorsLifecycleEventsTest {

    @Test
    void closeAllDetachesAllFourteenLifecyclePublishersAndAllowsReattachingNewAsyncBroker() throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try {
            final HostSessionCoordinators coordinators =
                    new HostSessionCoordinators(null, () -> Locale.ROOT, ignored -> {});
            final List<PublisherProbe> probes = probesFor(coordinators);
            assertEquals(25, probes.size(), "Expected all 25 lifecycle event publishers to be covered");

            final RuntimeEventBroker brokerA = new RuntimeEventBroker(scheduler, 128, ignored -> {}, ignored -> {});
            final RuntimeEventBroker brokerB = new RuntimeEventBroker(scheduler, 128, ignored -> {}, ignored -> {});
            final var ownerA = brokerA.admit("test.lifecycle.coordinators.a");
            ownerA.activate();
            final var ownerB = brokerB.admit("test.lifecycle.coordinators.b");
            ownerB.activate();

            final BrokerRecorder recorderA = BrokerRecorder.subscribeAll(brokerA, ownerA.key(), "brokerA", probes);
            final BrokerRecorder recorderB = BrokerRecorder.subscribeAll(brokerB, ownerB.key(), "brokerB", probes);

            // 1. Attach brokerA and verify all 14 publishers deliver BeforeVeto, Before, On, and After.
            coordinators.attachEventBroker(brokerA);
            for (final PublisherProbe probe : probes) {
                assertEquals(
                        Optional.of("brokerA:" + probe.name()),
                        probe.invokeVeto().get(),
                        "brokerA veto should be delivered for " + probe.name());
                probe.invokeBefore().run();
                probe.invokeOn().run();
                probe.invokeAfter().run();
            }
            recorderA.awaitAllAsync(probes.size() * 2);
            for (final PublisherProbe probe : probes) {
                assertEquals(1, recorderA.vetoCount(probe.name()), "brokerA BeforeVeto for " + probe.name());
                assertEquals(1, recorderA.beforeCount(probe.name()), "brokerA Before for " + probe.name());
                assertEquals(1, recorderA.onCount(probe.name()), "brokerA On for " + probe.name());
                assertEquals(1, recorderA.afterCount(probe.name()), "brokerA After for " + probe.name());
            }

            // 2. Close coordinators: all 14 publishers must detach from brokerA so late callbacks are no-ops.
            assertTrue(coordinators.closeAll(List.of()).succeeded());
            for (final PublisherProbe probe : probes) {
                assertEquals(
                        Optional.empty(),
                        probe.invokeVeto().get(),
                        "Detached publisher must not consult closed brokerA for " + probe.name());
                probe.invokeBefore().run();
                probe.invokeOn().run();
                probe.invokeAfter().run();
            }
            drainAsyncMailbox(brokerA, ownerA.key());
            for (final PublisherProbe probe : probes) {
                assertEquals(1, recorderA.vetoCount(probe.name()), "No late BeforeVeto on brokerA for " + probe.name());
                assertEquals(1, recorderA.beforeCount(probe.name()), "No late Before on brokerA for " + probe.name());
                assertEquals(1, recorderA.onCount(probe.name()), "No late On on brokerA for " + probe.name());
                assertEquals(1, recorderA.afterCount(probe.name()), "No late After on brokerA for " + probe.name());
            }

            // 3. Re-attach a new non-synchronous brokerB to all 14 detached publishers: must not throw
            // IllegalStateException.
            for (final PublisherProbe probe : probes) {
                assertDoesNotThrow(
                        () -> probe.attachBroker().accept(brokerB),
                        "Detached publisher must accept new non-synchronous brokerB for " + probe.name());
                assertEquals(
                        Optional.of("brokerB:" + probe.name()),
                        probe.invokeVeto().get(),
                        "brokerB veto should be delivered for " + probe.name());
                probe.invokeBefore().run();
                probe.invokeOn().run();
                probe.invokeAfter().run();
            }
            recorderB.awaitAllAsync(probes.size() * 2);
            drainAsyncMailbox(brokerA, ownerA.key());
            for (final PublisherProbe probe : probes) {
                assertEquals(1, recorderB.vetoCount(probe.name()), "brokerB BeforeVeto for " + probe.name());
                assertEquals(1, recorderB.beforeCount(probe.name()), "brokerB Before for " + probe.name());
                assertEquals(1, recorderB.onCount(probe.name()), "brokerB On for " + probe.name());
                assertEquals(1, recorderB.afterCount(probe.name()), "brokerB After for " + probe.name());
                assertEquals(1, recorderA.vetoCount(probe.name()), "brokerA still untouched for " + probe.name());
                assertEquals(1, recorderA.beforeCount(probe.name()), "brokerA still untouched for " + probe.name());
                assertEquals(1, recorderA.onCount(probe.name()), "brokerA still untouched for " + probe.name());
                assertEquals(1, recorderA.afterCount(probe.name()), "brokerA still untouched for " + probe.name());
            }
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void migratedPublishersRejectSecondNonSynchronousBrokerUntilDetached() {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeEventBroker brokerA = new RuntimeEventBroker(scheduler, 64, ignored -> {}, ignored -> {});
            final RuntimeEventBroker brokerB = new RuntimeEventBroker(scheduler, 64, ignored -> {}, ignored -> {});
            final HostSessionCoordinators coordinators =
                    new HostSessionCoordinators(null, () -> Locale.ROOT, ignored -> {});

            assertRejectsSecondBrokerUntilDetached(
                    brokerA,
                    brokerB,
                    "Edit-session lifecycle events already belong to another broker.",
                    coordinators.editSessionLifecycleEvents()::attachEventBroker,
                    coordinators.editSessionLifecycleEvents()::detachEventBroker);
            assertRejectsSecondBrokerUntilDetached(
                    brokerA,
                    brokerB,
                    "Model-object lifecycle events already belong to another broker.",
                    coordinators.modelObjectLifecycleEvents()::attachEventBroker,
                    coordinators.modelObjectLifecycleEvents()::detachEventBroker);
            assertRejectsSecondBrokerUntilDetached(
                    brokerA,
                    brokerB,
                    "Authoring-transaction lifecycle events already belong to another broker.",
                    coordinators.authoringTransactionLifecycleEvents()::attachEventBroker,
                    coordinators.authoringTransactionLifecycleEvents()::detachEventBroker);
            assertRejectsSecondBrokerUntilDetached(
                    brokerA,
                    brokerB,
                    "Physics-settings lifecycle events already belong to another broker.",
                    coordinators.physicsSettingsLifecycleEvents()::attachEventBroker,
                    coordinators.physicsSettingsLifecycleEvents()::detachEventBroker);
            assertRejectsSecondBrokerUntilDetached(
                    brokerA,
                    brokerB,
                    "Physics-bake lifecycle events already belong to another broker.",
                    coordinators.physicsBakeLifecycleEvents()::attachEventBroker,
                    coordinators.physicsBakeLifecycleEvents()::detachEventBroker);
            assertRejectsSecondBrokerUntilDetached(
                    brokerA,
                    brokerB,
                    "Model-template lifecycle events already belong to another broker.",
                    coordinators.modelTemplateLifecycleEvents()::attachEventBroker,
                    coordinators.modelTemplateLifecycleEvents()::detachEventBroker);
            assertRejectsSecondBrokerUntilDetached(
                    brokerA,
                    brokerB,
                    "Mesh-edit lifecycle events already belong to another broker.",
                    coordinators.meshEditLifecycleEvents()::attachEventBroker,
                    coordinators.meshEditLifecycleEvents()::detachEventBroker);
            assertRejectsSecondBrokerUntilDetached(
                    brokerA,
                    brokerB,
                    "PSD-replace lifecycle events already belong to another broker.",
                    coordinators.psdTextureReplaceLifecycleEvents()::attachEventBroker,
                    coordinators.psdTextureReplaceLifecycleEvents()::detachEventBroker);
            assertRejectsSecondBrokerUntilDetached(
                    brokerA,
                    brokerB,
                    "Model-image lifecycle events already belong to another broker.",
                    coordinators.modelImageLifecycleEvents()::attachEventBroker,
                    coordinators.modelImageLifecycleEvents()::detachEventBroker);
            assertRejectsSecondBrokerUntilDetached(
                    brokerA,
                    brokerB,
                    "Parameter-structure lifecycle events already belong to another broker.",
                    coordinators.parameterStructureLifecycleEvents()::attachEventBroker,
                    coordinators.parameterStructureLifecycleEvents()::detachEventBroker);
            assertRejectsSecondBrokerUntilDetached(
                    brokerA,
                    brokerB,
                    "Parameter-controller lifecycle events already belong to another broker.",
                    coordinators.parameterControllerLifecycleEvents()::attachEventBroker,
                    coordinators.parameterControllerLifecycleEvents()::detachEventBroker);
            assertRejectsSecondBrokerUntilDetached(
                    brokerA,
                    brokerB,
                    "Deform path lifecycle events already belong to another broker.",
                    coordinators.deformPathLifecycleEvents()::attachEventBroker,
                    coordinators.deformPathLifecycleEvents()::detachEventBroker);
            assertRejectsSecondBrokerUntilDetached(
                    brokerA,
                    brokerB,
                    "Model extension lifecycle events already belong to another broker.",
                    coordinators.modelExtensionLifecycleEvents()::attachEventBroker,
                    coordinators.modelExtensionLifecycleEvents()::detachEventBroker);
            assertRejectsSecondBrokerUntilDetached(
                    brokerA,
                    brokerB,
                    "BlendShape lifecycle events already belong to another broker.",
                    coordinators.blendShapeLifecycleEvents()::attachEventBroker,
                    coordinators.blendShapeLifecycleEvents()::detachEventBroker);
        } finally {
            scheduler.shutdown();
        }
    }

    private static void assertRejectsSecondBrokerUntilDetached(
            final RuntimeEventBroker brokerA,
            final RuntimeEventBroker brokerB,
            final String expectedMessage,
            final java.util.function.Consumer<RuntimeEventBroker> attach,
            final Runnable detach) {
        attach.accept(brokerA);
        final IllegalStateException conflict = assertThrows(IllegalStateException.class, () -> attach.accept(brokerB));
        assertEquals(expectedMessage, conflict.getMessage());
        detach.run();
        assertDoesNotThrow(() -> attach.accept(brokerB));
    }

    private static void drainAsyncMailbox(
            final RuntimeEventBroker broker, final dev.turboism.core.event.PluginEventOwnerKey owner)
            throws InterruptedException {
        final CountDownLatch drained = new CountDownLatch(1);
        final var registration =
                broker.subscribe(owner, EditorStartupEvent.After.class, ignored -> drained.countDown());
        try {
            broker.publishRuntime(new EditorStartupEvent.After(new EditorLifecycleSnapshot("5.3.02", Instant.EPOCH)));
            assertTrue(drained.await(5, TimeUnit.SECONDS), "Timed out draining async mailbox");
        } finally {
            registration.close();
        }
    }

    private static List<PublisherProbe> probesFor(final HostSessionCoordinators coordinators) {
        final DocumentId documentId = new DocumentId("doc-1");
        final RawImageId rawImageId = new RawImageId("raw-1");
        final List<ParameterId> parameterIds = List.of(new ParameterId("ParamAngleX"));

        return List.of(
                new PublisherProbe(
                        "editSession",
                        coordinators.editSessionLifecycleEvents()::attachEventBroker,
                        EditSessionLifecycleEvent.BeforeVeto.class,
                        EditSessionLifecycleEvent.Before.class,
                        EditSessionLifecycleEvent.On.class,
                        EditSessionLifecycleEvent.After.class,
                        () -> coordinators
                                .editSessionLifecycleEvents()
                                .veto(EditSessionLifecycleEvent.Kind.OPEN, documentId, "plugin-a", Optional.empty()),
                        () -> coordinators
                                .editSessionLifecycleEvents()
                                .before(EditSessionLifecycleEvent.Kind.OPEN, documentId, "plugin-a", Optional.empty()),
                        () -> coordinators
                                .editSessionLifecycleEvents()
                                .on(EditSessionLifecycleEvent.Kind.OPEN, documentId, "plugin-a", Optional.empty()),
                        () -> coordinators
                                .editSessionLifecycleEvents()
                                .after(
                                        EditSessionLifecycleEvent.Kind.OPEN,
                                        documentId,
                                        "plugin-a",
                                        true,
                                        Optional.empty())),
                new PublisherProbe(
                        "modelObject",
                        coordinators.modelObjectLifecycleEvents()::attachEventBroker,
                        ModelObjectLifecycleEvent.BeforeVeto.class,
                        ModelObjectLifecycleEvent.Before.class,
                        ModelObjectLifecycleEvent.On.class,
                        ModelObjectLifecycleEvent.After.class,
                        () -> coordinators
                                .modelObjectLifecycleEvents()
                                .veto(
                                        ModelObjectLifecycleEvent.Operation.CREATE,
                                        ModelObjectKind.PART,
                                        Optional.empty(),
                                        Optional.empty(),
                                        Optional.empty(),
                                        Optional.of("PartA")),
                        () -> coordinators
                                .modelObjectLifecycleEvents()
                                .before(
                                        ModelObjectLifecycleEvent.Operation.CREATE,
                                        ModelObjectKind.PART,
                                        Optional.empty(),
                                        Optional.empty(),
                                        Optional.empty(),
                                        Optional.of("PartA")),
                        () -> coordinators
                                .modelObjectLifecycleEvents()
                                .on(
                                        ModelObjectLifecycleEvent.Operation.CREATE,
                                        ModelObjectKind.PART,
                                        Optional.empty(),
                                        Optional.empty(),
                                        Optional.empty(),
                                        Optional.of("created")),
                        () -> coordinators
                                .modelObjectLifecycleEvents()
                                .after(
                                        ModelObjectLifecycleEvent.Operation.CREATE,
                                        ModelObjectKind.PART,
                                        Optional.empty(),
                                        Optional.empty(),
                                        Optional.empty(),
                                        true,
                                        Optional.of("created"))),
                new PublisherProbe(
                        "authoringTransaction",
                        coordinators.authoringTransactionLifecycleEvents()::attachEventBroker,
                        AuthoringTransactionLifecycleEvent.BeforeVeto.class,
                        AuthoringTransactionLifecycleEvent.Before.class,
                        AuthoringTransactionLifecycleEvent.On.class,
                        AuthoringTransactionLifecycleEvent.After.class,
                        () -> coordinators
                                .authoringTransactionLifecycleEvents()
                                .veto(AuthoringTransactionLifecycleEvent.Kind.EXECUTE, "plugin-a", "tx"),
                        () -> coordinators
                                .authoringTransactionLifecycleEvents()
                                .before(AuthoringTransactionLifecycleEvent.Kind.EXECUTE, "plugin-a", "tx", "tx-1"),
                        () -> coordinators
                                .authoringTransactionLifecycleEvents()
                                .on(
                                        AuthoringTransactionLifecycleEvent.Kind.EXECUTE,
                                        "plugin-a",
                                        "tx",
                                        "tx-1",
                                        AuthoringTransactionOutcome.COMMITTED),
                        () -> coordinators
                                .authoringTransactionLifecycleEvents()
                                .after(
                                        AuthoringTransactionLifecycleEvent.Kind.EXECUTE,
                                        "plugin-a",
                                        "tx",
                                        "tx-1",
                                        AuthoringTransactionOutcome.COMMITTED,
                                        true)),
                new PublisherProbe(
                        "physicsSettings",
                        coordinators.physicsSettingsLifecycleEvents()::attachEventBroker,
                        PhysicsSettingsLifecycleEvent.BeforeVeto.class,
                        PhysicsSettingsLifecycleEvent.Before.class,
                        PhysicsSettingsLifecycleEvent.On.class,
                        PhysicsSettingsLifecycleEvent.After.class,
                        () -> coordinators
                                .physicsSettingsLifecycleEvents()
                                .veto(PhysicsSettingsLifecycleEvent.Operation.REPLACE, "model-1", 1, 60),
                        () -> coordinators
                                .physicsSettingsLifecycleEvents()
                                .before(PhysicsSettingsLifecycleEvent.Operation.REPLACE, "model-1", 1, 60),
                        () -> coordinators
                                .physicsSettingsLifecycleEvents()
                                .on(PhysicsSettingsLifecycleEvent.Operation.REPLACE, "model-1", 1, 60),
                        () -> coordinators
                                .physicsSettingsLifecycleEvents()
                                .after(PhysicsSettingsLifecycleEvent.Operation.REPLACE, "model-1", 1, 60, true)),
                new PublisherProbe(
                        "physicsBake",
                        coordinators.physicsBakeLifecycleEvents()::attachEventBroker,
                        PhysicsBakeLifecycleEvent.BeforeVeto.class,
                        PhysicsBakeLifecycleEvent.Before.class,
                        PhysicsBakeLifecycleEvent.On.class,
                        PhysicsBakeLifecycleEvent.After.class,
                        () -> coordinators
                                .physicsBakeLifecycleEvents()
                                .veto(PhysicsBakeLifecycleEvent.Mode.SYNC, "model-1", Optional.of("scene-1")),
                        () -> coordinators
                                .physicsBakeLifecycleEvents()
                                .before(PhysicsBakeLifecycleEvent.Mode.SYNC, "model-1", Optional.of("scene-1")),
                        () -> coordinators
                                .physicsBakeLifecycleEvents()
                                .on(PhysicsBakeLifecycleEvent.Mode.SYNC, "model-1", Optional.of("scene-1"), 2, 10),
                        () -> coordinators
                                .physicsBakeLifecycleEvents()
                                .after(
                                        PhysicsBakeLifecycleEvent.Mode.SYNC,
                                        "model-1",
                                        Optional.of("scene-1"),
                                        true,
                                        2,
                                        10)),
                new PublisherProbe(
                        "modelTemplate",
                        coordinators.modelTemplateLifecycleEvents()::attachEventBroker,
                        ModelTemplateLifecycleEvent.BeforeVeto.class,
                        ModelTemplateLifecycleEvent.Before.class,
                        ModelTemplateLifecycleEvent.On.class,
                        ModelTemplateLifecycleEvent.After.class,
                        () -> coordinators
                                .modelTemplateLifecycleEvents()
                                .veto(ModelTemplateLifecycleEvent.Operation.CREATE, "tpl-1"),
                        () -> coordinators
                                .modelTemplateLifecycleEvents()
                                .before(ModelTemplateLifecycleEvent.Operation.CREATE, "tpl-1"),
                        () -> coordinators
                                .modelTemplateLifecycleEvents()
                                .on(ModelTemplateLifecycleEvent.Operation.CREATE, "tpl-1"),
                        () -> coordinators
                                .modelTemplateLifecycleEvents()
                                .after(ModelTemplateLifecycleEvent.Operation.CREATE, "tpl-1", true)),
                new PublisherProbe(
                        "meshEdit",
                        coordinators.meshEditLifecycleEvents()::attachEventBroker,
                        MeshEditLifecycleEvent.BeforeVeto.class,
                        MeshEditLifecycleEvent.Before.class,
                        MeshEditLifecycleEvent.On.class,
                        MeshEditLifecycleEvent.After.class,
                        () -> coordinators
                                .meshEditLifecycleEvents()
                                .veto(MeshEditLifecycleEvent.Operation.ADD_POINTS, 3),
                        () -> coordinators
                                .meshEditLifecycleEvents()
                                .before(MeshEditLifecycleEvent.Operation.ADD_POINTS, 3),
                        () -> coordinators
                                .meshEditLifecycleEvents()
                                .on(MeshEditLifecycleEvent.Operation.ADD_POINTS, 3, false),
                        () -> coordinators
                                .meshEditLifecycleEvents()
                                .after(MeshEditLifecycleEvent.Operation.ADD_POINTS, 3, true, false)),
                new PublisherProbe(
                        "mirrorRelation",
                        coordinators.mirrorRelationLifecycleEvents()::attachEventBroker,
                        MirrorRelationLifecycleEvent.BeforeVeto.class,
                        MirrorRelationLifecycleEvent.Before.class,
                        MirrorRelationLifecycleEvent.On.class,
                        MirrorRelationLifecycleEvent.After.class,
                        () -> coordinators
                                .mirrorRelationLifecycleEvents()
                                .veto(
                                        MirrorRelationLifecycleEvent.Operation.DUPLICATE_MIRRORED,
                                        "model-guid",
                                        Optional.of("rel-1"),
                                        Optional.empty()),
                        () -> coordinators
                                .mirrorRelationLifecycleEvents()
                                .before(
                                        MirrorRelationLifecycleEvent.Operation.DUPLICATE_MIRRORED,
                                        "model-guid",
                                        Optional.of("rel-1"),
                                        Optional.empty()),
                        () -> coordinators
                                .mirrorRelationLifecycleEvents()
                                .on(
                                        MirrorRelationLifecycleEvent.Operation.DUPLICATE_MIRRORED,
                                        "model-guid",
                                        Optional.of("rel-1"),
                                        Optional.empty()),
                        () -> coordinators
                                .mirrorRelationLifecycleEvents()
                                .after(
                                        MirrorRelationLifecycleEvent.Operation.DUPLICATE_MIRRORED,
                                        "model-guid",
                                        Optional.of("rel-1"),
                                        Optional.empty(),
                                        true)),
                new PublisherProbe(
                        "deformBrush",
                        coordinators.deformBrushLifecycleEvents()::attachEventBroker,
                        DeformBrushLifecycleEvent.BeforeVeto.class,
                        DeformBrushLifecycleEvent.Before.class,
                        DeformBrushLifecycleEvent.On.class,
                        DeformBrushLifecycleEvent.After.class,
                        () -> coordinators
                                .deformBrushLifecycleEvents()
                                .veto(
                                        DeformBrushLifecycleEvent.Operation.UPDATE_SETTINGS,
                                        DeformBrushKind.DEFORM,
                                        Optional.empty()),
                        () -> coordinators
                                .deformBrushLifecycleEvents()
                                .before(
                                        DeformBrushLifecycleEvent.Operation.UPDATE_SETTINGS,
                                        DeformBrushKind.DEFORM,
                                        Optional.empty()),
                        () -> coordinators
                                .deformBrushLifecycleEvents()
                                .on(
                                        DeformBrushLifecycleEvent.Operation.UPDATE_SETTINGS,
                                        DeformBrushKind.DEFORM,
                                        Optional.empty()),
                        () -> coordinators
                                .deformBrushLifecycleEvents()
                                .after(
                                        DeformBrushLifecycleEvent.Operation.UPDATE_SETTINGS,
                                        DeformBrushKind.DEFORM,
                                        Optional.empty(),
                                        true)),
                new PublisherProbe(
                        "modelingGuide",
                        coordinators.modelingGuideLifecycleEvents()::attachEventBroker,
                        ModelingGuideLifecycleEvent.BeforeVeto.class,
                        ModelingGuideLifecycleEvent.Before.class,
                        ModelingGuideLifecycleEvent.On.class,
                        ModelingGuideLifecycleEvent.After.class,
                        () -> coordinators
                                .modelingGuideLifecycleEvents()
                                .veto(
                                        ModelingGuideLifecycleEvent.Operation.SET_ANGLE,
                                        Optional.of(GuideId.of("guide-1")),
                                        Optional.of(15.0f),
                                        Optional.empty(),
                                        Optional.empty()),
                        () -> coordinators
                                .modelingGuideLifecycleEvents()
                                .before(
                                        ModelingGuideLifecycleEvent.Operation.SET_ANGLE,
                                        Optional.of(GuideId.of("guide-1")),
                                        Optional.of(15.0f),
                                        Optional.empty(),
                                        Optional.empty()),
                        () -> coordinators
                                .modelingGuideLifecycleEvents()
                                .on(
                                        ModelingGuideLifecycleEvent.Operation.SET_ANGLE,
                                        Optional.of(GuideId.of("guide-1")),
                                        Optional.of(15.0f),
                                        Optional.empty(),
                                        Optional.empty()),
                        () -> coordinators
                                .modelingGuideLifecycleEvents()
                                .after(
                                        ModelingGuideLifecycleEvent.Operation.SET_ANGLE,
                                        Optional.of(GuideId.of("guide-1")),
                                        Optional.of(15.0f),
                                        Optional.empty(),
                                        Optional.empty(),
                                        true)),
                new PublisherProbe(
                        "artMeshMirror",
                        coordinators.artMeshMirrorLifecycleEvents()::attachEventBroker,
                        ArtMeshMirrorLifecycleEvent.BeforeVeto.class,
                        ArtMeshMirrorLifecycleEvent.Before.class,
                        ArtMeshMirrorLifecycleEvent.On.class,
                        ArtMeshMirrorLifecycleEvent.After.class,
                        () -> coordinators
                                .artMeshMirrorLifecycleEvents()
                                .veto(
                                        ArtMeshMirrorLifecycleEvent.Operation.SET_ENABLED,
                                        Optional.of(true),
                                        Optional.empty()),
                        () -> coordinators
                                .artMeshMirrorLifecycleEvents()
                                .before(
                                        ArtMeshMirrorLifecycleEvent.Operation.SET_ENABLED,
                                        Optional.of(true),
                                        Optional.empty()),
                        () -> coordinators
                                .artMeshMirrorLifecycleEvents()
                                .on(
                                        ArtMeshMirrorLifecycleEvent.Operation.SET_ENABLED,
                                        Optional.of(true),
                                        Optional.empty()),
                        () -> coordinators
                                .artMeshMirrorLifecycleEvents()
                                .after(
                                        ArtMeshMirrorLifecycleEvent.Operation.SET_ENABLED,
                                        Optional.of(true),
                                        Optional.empty(),
                                        true)),
                new PublisherProbe(
                        "psdTextureReplace",
                        coordinators.psdTextureReplaceLifecycleEvents()::attachEventBroker,
                        PsdTextureReplaceLifecycleEvent.BeforeVeto.class,
                        PsdTextureReplaceLifecycleEvent.Before.class,
                        PsdTextureReplaceLifecycleEvent.On.class,
                        PsdTextureReplaceLifecycleEvent.After.class,
                        () -> coordinators
                                .psdTextureReplaceLifecycleEvents()
                                .veto(
                                        PsdTextureReplaceLifecycleEvent.Operation.REPLACE_WITH_STAGED_PSD,
                                        "model-1",
                                        rawImageId,
                                        "tex.psd"),
                        () -> coordinators
                                .psdTextureReplaceLifecycleEvents()
                                .before(
                                        PsdTextureReplaceLifecycleEvent.Operation.REPLACE_WITH_STAGED_PSD,
                                        "model-1",
                                        rawImageId,
                                        "tex.psd"),
                        () -> coordinators
                                .psdTextureReplaceLifecycleEvents()
                                .on(
                                        PsdTextureReplaceLifecycleEvent.Operation.REPLACE_WITH_STAGED_PSD,
                                        "model-1",
                                        rawImageId,
                                        "tex.psd",
                                        Optional.of(rawImageId)),
                        () -> coordinators
                                .psdTextureReplaceLifecycleEvents()
                                .after(
                                        PsdTextureReplaceLifecycleEvent.Operation.REPLACE_WITH_STAGED_PSD,
                                        "model-1",
                                        rawImageId,
                                        "tex.psd",
                                        true,
                                        "OK")),
                new PublisherProbe(
                        "modelImage",
                        coordinators.modelImageLifecycleEvents()::attachEventBroker,
                        ModelImageLifecycleEvent.BeforeVeto.class,
                        ModelImageLifecycleEvent.Before.class,
                        ModelImageLifecycleEvent.On.class,
                        ModelImageLifecycleEvent.After.class,
                        () -> coordinators
                                .modelImageLifecycleEvents()
                                .veto(ModelImageLifecycleEvents.Context.of(
                                                ModelImageLifecycleEvent.Operation.ADD_MODEL_IMAGE_GROUP, "model-1")
                                        .withGroupName("Head")),
                        () -> coordinators
                                .modelImageLifecycleEvents()
                                .before(ModelImageLifecycleEvents.Context.of(
                                                ModelImageLifecycleEvent.Operation.ADD_MODEL_IMAGE_GROUP, "model-1")
                                        .withGroupName("Head")),
                        () -> coordinators
                                .modelImageLifecycleEvents()
                                .on(ModelImageLifecycleEvents.Context.of(
                                                ModelImageLifecycleEvent.Operation.ADD_MODEL_IMAGE_GROUP, "model-1")
                                        .withGroupName("Head")),
                        () -> coordinators
                                .modelImageLifecycleEvents()
                                .after(
                                        ModelImageLifecycleEvents.Context.of(
                                                        ModelImageLifecycleEvent.Operation.ADD_MODEL_IMAGE_GROUP,
                                                        "model-1")
                                                .withGroupName("Head"),
                                        true)),
                new PublisherProbe(
                        "animationResource",
                        coordinators.animationResourceLifecycleEvents()::attachEventBroker,
                        AnimationResourceLifecycleEvent.BeforeVeto.class,
                        AnimationResourceLifecycleEvent.Before.class,
                        AnimationResourceLifecycleEvent.On.class,
                        AnimationResourceLifecycleEvent.After.class,
                        () -> coordinators
                                .animationResourceLifecycleEvents()
                                .veto(
                                        AnimationResourceLifecycleEvent.Operation.REPLACE_MODEL,
                                        Optional.of("entry-1"),
                                        Optional.empty(),
                                        Optional.of("model.cmo3")),
                        () -> coordinators
                                .animationResourceLifecycleEvents()
                                .before(
                                        AnimationResourceLifecycleEvent.Operation.REPLACE_MODEL,
                                        Optional.of("entry-1"),
                                        Optional.empty(),
                                        Optional.of("model.cmo3")),
                        () -> coordinators
                                .animationResourceLifecycleEvents()
                                .on(
                                        AnimationResourceLifecycleEvent.Operation.REPLACE_MODEL,
                                        Optional.of("entry-1"),
                                        Optional.empty(),
                                        Optional.of("model.cmo3")),
                        () -> coordinators
                                .animationResourceLifecycleEvents()
                                .after(
                                        AnimationResourceLifecycleEvent.Operation.REPLACE_MODEL,
                                        Optional.of("entry-1"),
                                        Optional.empty(),
                                        Optional.of("model.cmo3"),
                                        true)),
                new PublisherProbe(
                        "animationParameterBookmark",
                        coordinators.animationParameterBookmarkLifecycleEvents()::attachEventBroker,
                        AnimationParameterBookmarkLifecycleEvent.BeforeVeto.class,
                        AnimationParameterBookmarkLifecycleEvent.Before.class,
                        AnimationParameterBookmarkLifecycleEvent.On.class,
                        AnimationParameterBookmarkLifecycleEvent.After.class,
                        () -> coordinators
                                .animationParameterBookmarkLifecycleEvents()
                                .veto(
                                        AnimationParameterBookmarkLifecycleEvent.Operation.CREATE_LABEL,
                                        Optional.of("L1")),
                        () -> coordinators
                                .animationParameterBookmarkLifecycleEvents()
                                .before(
                                        AnimationParameterBookmarkLifecycleEvent.Operation.CREATE_LABEL,
                                        Optional.of("L1")),
                        () -> coordinators
                                .animationParameterBookmarkLifecycleEvents()
                                .on(AnimationParameterBookmarkLifecycleEvent.Operation.CREATE_LABEL, Optional.of("L1")),
                        () -> coordinators
                                .animationParameterBookmarkLifecycleEvents()
                                .after(
                                        AnimationParameterBookmarkLifecycleEvent.Operation.CREATE_LABEL,
                                        Optional.of("L1"),
                                        true)),
                new PublisherProbe(
                        "animationParameterGroup",
                        coordinators.animationParameterGroupLifecycleEvents()::attachEventBroker,
                        AnimationParameterGroupLifecycleEvent.BeforeVeto.class,
                        AnimationParameterGroupLifecycleEvent.Before.class,
                        AnimationParameterGroupLifecycleEvent.On.class,
                        AnimationParameterGroupLifecycleEvent.After.class,
                        () -> coordinators
                                .animationParameterGroupLifecycleEvents()
                                .veto(
                                        AnimationParameterGroupLifecycleEvent.Operation.SET_SHY_MODE,
                                        Optional.of("track-1"),
                                        Optional.of("group-1")),
                        () -> coordinators
                                .animationParameterGroupLifecycleEvents()
                                .before(
                                        AnimationParameterGroupLifecycleEvent.Operation.SET_SHY_MODE,
                                        Optional.of("track-1"),
                                        Optional.of("group-1")),
                        () -> coordinators
                                .animationParameterGroupLifecycleEvents()
                                .on(
                                        AnimationParameterGroupLifecycleEvent.Operation.SET_SHY_MODE,
                                        Optional.of("track-1"),
                                        Optional.of("group-1")),
                        () -> coordinators
                                .animationParameterGroupLifecycleEvents()
                                .after(
                                        AnimationParameterGroupLifecycleEvent.Operation.SET_SHY_MODE,
                                        Optional.of("track-1"),
                                        Optional.of("group-1"),
                                        true)),
                new PublisherProbe(
                        "shapeCopyPaste",
                        coordinators.shapeCopyPasteLifecycleEvents()::attachEventBroker,
                        ShapeCopyPasteLifecycleEvent.BeforeVeto.class,
                        ShapeCopyPasteLifecycleEvent.Before.class,
                        ShapeCopyPasteLifecycleEvent.On.class,
                        ShapeCopyPasteLifecycleEvent.After.class,
                        () -> coordinators
                                .shapeCopyPasteLifecycleEvents()
                                .veto(ShapeCopyPasteLifecycleEvent.Operation.BLEND_PASTE, Optional.of("detail")),
                        () -> coordinators
                                .shapeCopyPasteLifecycleEvents()
                                .before(ShapeCopyPasteLifecycleEvent.Operation.BLEND_PASTE, Optional.of("detail")),
                        () -> coordinators
                                .shapeCopyPasteLifecycleEvents()
                                .on(ShapeCopyPasteLifecycleEvent.Operation.BLEND_PASTE, Optional.of("detail")),
                        () -> coordinators
                                .shapeCopyPasteLifecycleEvents()
                                .after(
                                        ShapeCopyPasteLifecycleEvent.Operation.BLEND_PASTE,
                                        Optional.of("detail"),
                                        true)),
                new PublisherProbe(
                        "parameterController",
                        coordinators.parameterControllerLifecycleEvents()::attachEventBroker,
                        ParameterControllerLifecycleEvent.BeforeVeto.class,
                        ParameterControllerLifecycleEvent.Before.class,
                        ParameterControllerLifecycleEvent.On.class,
                        ParameterControllerLifecycleEvent.After.class,
                        () -> coordinators
                                .parameterControllerLifecycleEvents()
                                .veto(
                                        ParameterControllerLifecycleEvent.Operation.UPSERT_CONTROLLER,
                                        "model-1",
                                        ParameterControllerLifecycleEvent.ScopeKind.MODEL,
                                        "model-1",
                                        List.of("ctrl-1"),
                                        Optional.empty(),
                                        Optional.empty()),
                        () -> coordinators
                                .parameterControllerLifecycleEvents()
                                .before(
                                        ParameterControllerLifecycleEvent.Operation.UPSERT_CONTROLLER,
                                        "model-1",
                                        ParameterControllerLifecycleEvent.ScopeKind.MODEL,
                                        "model-1",
                                        List.of("ctrl-1"),
                                        Optional.empty(),
                                        Optional.empty()),
                        () -> coordinators
                                .parameterControllerLifecycleEvents()
                                .on(
                                        ParameterControllerLifecycleEvent.Operation.UPSERT_CONTROLLER,
                                        "model-1",
                                        ParameterControllerLifecycleEvent.ScopeKind.MODEL,
                                        "model-1",
                                        List.of("ctrl-1"),
                                        Optional.empty(),
                                        Optional.empty()),
                        () -> coordinators
                                .parameterControllerLifecycleEvents()
                                .after(
                                        ParameterControllerLifecycleEvent.Operation.UPSERT_CONTROLLER,
                                        "model-1",
                                        ParameterControllerLifecycleEvent.ScopeKind.MODEL,
                                        "model-1",
                                        List.of("ctrl-1"),
                                        Optional.empty(),
                                        Optional.empty(),
                                        true)),
                new PublisherProbe(
                        "parameterStructure",
                        coordinators.parameterStructureLifecycleEvents()::attachEventBroker,
                        ParameterStructureLifecycleEvent.BeforeVeto.class,
                        ParameterStructureLifecycleEvent.Before.class,
                        ParameterStructureLifecycleEvent.On.class,
                        ParameterStructureLifecycleEvent.After.class,
                        () -> coordinators
                                .parameterStructureLifecycleEvents()
                                .veto(
                                        ParameterStructureLifecycleEvent.Operation.CREATE_PARAMETER,
                                        "model-1",
                                        parameterIds,
                                        Optional.empty(),
                                        Optional.empty()),
                        () -> coordinators
                                .parameterStructureLifecycleEvents()
                                .before(
                                        ParameterStructureLifecycleEvent.Operation.CREATE_PARAMETER,
                                        "model-1",
                                        parameterIds,
                                        Optional.empty(),
                                        Optional.empty()),
                        () -> coordinators
                                .parameterStructureLifecycleEvents()
                                .on(
                                        ParameterStructureLifecycleEvent.Operation.CREATE_PARAMETER,
                                        "model-1",
                                        parameterIds,
                                        Optional.empty(),
                                        Optional.empty()),
                        () -> coordinators
                                .parameterStructureLifecycleEvents()
                                .after(
                                        ParameterStructureLifecycleEvent.Operation.CREATE_PARAMETER,
                                        "model-1",
                                        parameterIds,
                                        Optional.empty(),
                                        Optional.empty(),
                                        true)),
                new PublisherProbe(
                        "modelingTempSnapshot",
                        coordinators.modelingTempSnapshotLifecycleEvents()::attachEventBroker,
                        ModelingTempSnapshotLifecycleEvent.BeforeVeto.class,
                        ModelingTempSnapshotLifecycleEvent.Before.class,
                        ModelingTempSnapshotLifecycleEvent.On.class,
                        ModelingTempSnapshotLifecycleEvent.After.class,
                        () -> coordinators
                                .modelingTempSnapshotLifecycleEvents()
                                .veto(ModelingTempSnapshotLifecycleEvent.Operation.SAVE, 0, Optional.of("slot-0")),
                        () -> coordinators
                                .modelingTempSnapshotLifecycleEvents()
                                .before(ModelingTempSnapshotLifecycleEvent.Operation.SAVE, 0, Optional.of("slot-0")),
                        () -> coordinators
                                .modelingTempSnapshotLifecycleEvents()
                                .on(ModelingTempSnapshotLifecycleEvent.Operation.SAVE, 0, Optional.of("slot-0")),
                        () -> coordinators
                                .modelingTempSnapshotLifecycleEvents()
                                .after(
                                        ModelingTempSnapshotLifecycleEvent.Operation.SAVE,
                                        0,
                                        Optional.of("slot-0"),
                                        true)),
                new PublisherProbe(
                        "modelingSolo",
                        coordinators.modelingSoloLifecycleEvents()::attachEventBroker,
                        ModelingSoloLifecycleEvent.BeforeVeto.class,
                        ModelingSoloLifecycleEvent.Before.class,
                        ModelingSoloLifecycleEvent.On.class,
                        ModelingSoloLifecycleEvent.After.class,
                        () -> coordinators
                                .modelingSoloLifecycleEvents()
                                .veto(ModelingSoloLifecycleEvent.Operation.SET_ACTIVE, Optional.of("active=true")),
                        () -> coordinators
                                .modelingSoloLifecycleEvents()
                                .before(ModelingSoloLifecycleEvent.Operation.SET_ACTIVE, Optional.of("active=true")),
                        () -> coordinators
                                .modelingSoloLifecycleEvents()
                                .on(ModelingSoloLifecycleEvent.Operation.SET_ACTIVE, Optional.of("active=true")),
                        () -> coordinators
                                .modelingSoloLifecycleEvents()
                                .after(
                                        ModelingSoloLifecycleEvent.Operation.SET_ACTIVE,
                                        Optional.of("active=true"),
                                        true)),
                new PublisherProbe(
                        "deformPath",
                        coordinators.deformPathLifecycleEvents()::attachEventBroker,
                        dev.turboism.sdk.cubism.deformpath.DeformPathLifecycleEvent.BeforeVeto.class,
                        dev.turboism.sdk.cubism.deformpath.DeformPathLifecycleEvent.Before.class,
                        dev.turboism.sdk.cubism.deformpath.DeformPathLifecycleEvent.On.class,
                        dev.turboism.sdk.cubism.deformpath.DeformPathLifecycleEvent.After.class,
                        () -> coordinators
                                .deformPathLifecycleEvents()
                                .veto(
                                        dev.turboism.sdk.cubism.deformpath.DeformPathLifecycleEvent.Operation
                                                .UPDATE_POINTS,
                                        dev.turboism.sdk.cubism.deformpath.DeformPathService.TargetType.ART_MESH,
                                        "ArtMeshHair",
                                        Optional.of("curve-1"),
                                        4,
                                        true,
                                        Optional.of("points")),
                        () -> coordinators
                                .deformPathLifecycleEvents()
                                .before(
                                        dev.turboism.sdk.cubism.deformpath.DeformPathLifecycleEvent.Operation
                                                .UPDATE_POINTS,
                                        dev.turboism.sdk.cubism.deformpath.DeformPathService.TargetType.ART_MESH,
                                        "ArtMeshHair",
                                        Optional.of("curve-1"),
                                        4,
                                        true,
                                        Optional.of("points")),
                        () -> coordinators
                                .deformPathLifecycleEvents()
                                .on(
                                        dev.turboism.sdk.cubism.deformpath.DeformPathLifecycleEvent.Operation
                                                .UPDATE_POINTS,
                                        dev.turboism.sdk.cubism.deformpath.DeformPathService.TargetType.ART_MESH,
                                        "ArtMeshHair",
                                        Optional.of("curve-1"),
                                        4,
                                        true,
                                        Optional.of("points")),
                        () -> coordinators
                                .deformPathLifecycleEvents()
                                .after(
                                        dev.turboism.sdk.cubism.deformpath.DeformPathLifecycleEvent.Operation
                                                .UPDATE_POINTS,
                                        dev.turboism.sdk.cubism.deformpath.DeformPathService.TargetType.ART_MESH,
                                        "ArtMeshHair",
                                        Optional.of("curve-1"),
                                        4,
                                        true,
                                        Optional.of("points"),
                                        true)),
                new PublisherProbe(
                        "modelExtension",
                        coordinators.modelExtensionLifecycleEvents()::attachEventBroker,
                        dev.turboism.sdk.cubism.modeling.ModelExtensionLifecycleEvent.BeforeVeto.class,
                        dev.turboism.sdk.cubism.modeling.ModelExtensionLifecycleEvent.Before.class,
                        dev.turboism.sdk.cubism.modeling.ModelExtensionLifecycleEvent.On.class,
                        dev.turboism.sdk.cubism.modeling.ModelExtensionLifecycleEvent.After.class,
                        () -> coordinators
                                .modelExtensionLifecycleEvents()
                                .veto(
                                        dev.turboism.sdk.cubism.modeling.ModelExtensionLifecycleEvent.Operation
                                                .APPLY_AUTO_YURE_BINDING,
                                        "model-1",
                                        dev.turboism.sdk.cubism.modeling.ModelExtensionLifecycleEvent.ExtensionKind
                                                .AUTO_YURE,
                                        Optional.of("D_HAIR:ParamHair"),
                                        Optional.of("apply")),
                        () -> coordinators
                                .modelExtensionLifecycleEvents()
                                .before(
                                        dev.turboism.sdk.cubism.modeling.ModelExtensionLifecycleEvent.Operation
                                                .APPLY_AUTO_YURE_BINDING,
                                        "model-1",
                                        dev.turboism.sdk.cubism.modeling.ModelExtensionLifecycleEvent.ExtensionKind
                                                .AUTO_YURE,
                                        Optional.of("D_HAIR:ParamHair"),
                                        Optional.of("apply")),
                        () -> coordinators
                                .modelExtensionLifecycleEvents()
                                .on(
                                        dev.turboism.sdk.cubism.modeling.ModelExtensionLifecycleEvent.Operation
                                                .APPLY_AUTO_YURE_BINDING,
                                        "model-1",
                                        dev.turboism.sdk.cubism.modeling.ModelExtensionLifecycleEvent.ExtensionKind
                                                .AUTO_YURE,
                                        Optional.of("D_HAIR:ParamHair"),
                                        Optional.of("apply")),
                        () -> coordinators
                                .modelExtensionLifecycleEvents()
                                .after(
                                        dev.turboism.sdk.cubism.modeling.ModelExtensionLifecycleEvent.Operation
                                                .APPLY_AUTO_YURE_BINDING,
                                        "model-1",
                                        dev.turboism.sdk.cubism.modeling.ModelExtensionLifecycleEvent.ExtensionKind
                                                .AUTO_YURE,
                                        Optional.of("D_HAIR:ParamHair"),
                                        Optional.of("apply"),
                                        true)),
                new PublisherProbe(
                        "blendShape",
                        coordinators.blendShapeLifecycleEvents()::attachEventBroker,
                        dev.turboism.sdk.cubism.modeling.BlendShapeLifecycleEvent.BeforeVeto.class,
                        dev.turboism.sdk.cubism.modeling.BlendShapeLifecycleEvent.Before.class,
                        dev.turboism.sdk.cubism.modeling.BlendShapeLifecycleEvent.On.class,
                        dev.turboism.sdk.cubism.modeling.BlendShapeLifecycleEvent.After.class,
                        () -> coordinators
                                .blendShapeLifecycleEvents()
                                .veto(
                                        dev.turboism.sdk.cubism.modeling.BlendShapeLifecycleEvent.Operation
                                                .WRITE_GEOMETRY,
                                        "model-1",
                                        dev.turboism.sdk.cubism.model.ParameterBindingTarget.artMesh(
                                                new dev.turboism.sdk.cubism.id.ArtMeshId("ArtMeshFace")),
                                        new ParameterId("ParamSmile"),
                                        Optional.of(1.0F)),
                        () -> coordinators
                                .blendShapeLifecycleEvents()
                                .before(
                                        dev.turboism.sdk.cubism.modeling.BlendShapeLifecycleEvent.Operation
                                                .WRITE_GEOMETRY,
                                        "model-1",
                                        dev.turboism.sdk.cubism.model.ParameterBindingTarget.artMesh(
                                                new dev.turboism.sdk.cubism.id.ArtMeshId("ArtMeshFace")),
                                        new ParameterId("ParamSmile"),
                                        Optional.of(1.0F)),
                        () -> coordinators
                                .blendShapeLifecycleEvents()
                                .on(
                                        dev.turboism.sdk.cubism.modeling.BlendShapeLifecycleEvent.Operation
                                                .WRITE_GEOMETRY,
                                        "model-1",
                                        dev.turboism.sdk.cubism.model.ParameterBindingTarget.artMesh(
                                                new dev.turboism.sdk.cubism.id.ArtMeshId("ArtMeshFace")),
                                        new ParameterId("ParamSmile"),
                                        Optional.of(1.0F)),
                        () -> coordinators
                                .blendShapeLifecycleEvents()
                                .after(
                                        dev.turboism.sdk.cubism.modeling.BlendShapeLifecycleEvent.Operation
                                                .WRITE_GEOMETRY,
                                        "model-1",
                                        dev.turboism.sdk.cubism.model.ParameterBindingTarget.artMesh(
                                                new dev.turboism.sdk.cubism.id.ArtMeshId("ArtMeshFace")),
                                        new ParameterId("ParamSmile"),
                                        Optional.of(1.0F),
                                        true)),
                new PublisherProbe(
                        "modelingCommand",
                        coordinators.modelingCommandLifecycleEvents()::attachEventBroker,
                        dev.turboism.sdk.cubism.modeling.ModelingCommandLifecycleEvent.BeforeVeto.class,
                        dev.turboism.sdk.cubism.modeling.ModelingCommandLifecycleEvent.Before.class,
                        dev.turboism.sdk.cubism.modeling.ModelingCommandLifecycleEvent.On.class,
                        dev.turboism.sdk.cubism.modeling.ModelingCommandLifecycleEvent.After.class,
                        () -> coordinators
                                .modelingCommandLifecycleEvents()
                                .veto(
                                        dev.turboism.sdk.cubism.modeling.ModelingCommandLifecycleEvent.Operation
                                                .MODEL_SETTING,
                                        Optional.of("1024x1024")),
                        () -> coordinators
                                .modelingCommandLifecycleEvents()
                                .before(
                                        dev.turboism.sdk.cubism.modeling.ModelingCommandLifecycleEvent.Operation
                                                .MODEL_SETTING,
                                        Optional.of("1024x1024")),
                        () -> coordinators
                                .modelingCommandLifecycleEvents()
                                .on(
                                        dev.turboism.sdk.cubism.modeling.ModelingCommandLifecycleEvent.Operation
                                                .MODEL_SETTING,
                                        Optional.of("1024x1024")),
                        () -> coordinators
                                .modelingCommandLifecycleEvents()
                                .after(
                                        dev.turboism.sdk.cubism.modeling.ModelingCommandLifecycleEvent.Operation
                                                .MODEL_SETTING,
                                        Optional.of("1024x1024"),
                                        true)));
    }

    private record PublisherProbe(
            String name,
            java.util.function.Consumer<RuntimeEventBroker> attachBroker,
            Class<? extends CancellableEvent> vetoType,
            Class<? extends TurboismEvent> beforeType,
            Class<? extends TurboismEvent> onType,
            Class<? extends TurboismEvent> afterType,
            Supplier<Optional<String>> invokeVeto,
            Runnable invokeBefore,
            Runnable invokeOn,
            Runnable invokeAfter) {}

    private static final class BrokerRecorder {
        private final Map<String, AtomicInteger> vetoCounts = new ConcurrentHashMap<>();
        private final Map<String, AtomicInteger> beforeCounts = new ConcurrentHashMap<>();
        private final Map<String, AtomicInteger> onCounts = new ConcurrentHashMap<>();
        private final Map<String, AtomicInteger> afterCounts = new ConcurrentHashMap<>();
        private final CountDownLatch asyncLatch;

        private BrokerRecorder(final int expectedAsyncDeliveries) {
            this.asyncLatch = new CountDownLatch(expectedAsyncDeliveries);
        }

        static BrokerRecorder subscribeAll(
                final RuntimeEventBroker broker,
                final dev.turboism.core.event.PluginEventOwnerKey owner,
                final String label,
                final List<PublisherProbe> probes) {
            final BrokerRecorder recorder = new BrokerRecorder(probes.size() * 2);
            for (final PublisherProbe probe : probes) {
                final AtomicInteger vetoCounter =
                        recorder.vetoCounts.computeIfAbsent(probe.name(), ignored -> new AtomicInteger());
                final AtomicInteger beforeCounter =
                        recorder.beforeCounts.computeIfAbsent(probe.name(), ignored -> new AtomicInteger());
                final AtomicInteger onCounter =
                        recorder.onCounts.computeIfAbsent(probe.name(), ignored -> new AtomicInteger());
                final AtomicInteger afterCounter =
                        recorder.afterCounts.computeIfAbsent(probe.name(), ignored -> new AtomicInteger());

                broker.subscribe(owner, probe.vetoType(), event -> {
                    vetoCounter.incrementAndGet();
                    event.cancel(label + ":" + probe.name());
                });
                broker.subscribe(owner, probe.beforeType(), ignored -> beforeCounter.incrementAndGet());
                broker.subscribe(owner, probe.onType(), ignored -> {
                    onCounter.incrementAndGet();
                    recorder.asyncLatch.countDown();
                });
                broker.subscribe(owner, probe.afterType(), ignored -> {
                    afterCounter.incrementAndGet();
                    recorder.asyncLatch.countDown();
                });
            }
            return recorder;
        }

        void awaitAllAsync(final int expectedCount) throws InterruptedException {
            assertTrue(
                    asyncLatch.await(5, TimeUnit.SECONDS),
                    "Timed out waiting for " + expectedCount + " async lifecycle deliveries");
        }

        int vetoCount(final String name) {
            return vetoCounts.get(name).get();
        }

        int beforeCount(final String name) {
            return beforeCounts.get(name).get();
        }

        int onCount(final String name) {
            return onCounts.get(name).get();
        }

        int afterCount(final String name) {
            return afterCounts.get(name).get();
        }
    }
}
