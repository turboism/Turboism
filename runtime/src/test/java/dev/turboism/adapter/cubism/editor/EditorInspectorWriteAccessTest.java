package dev.turboism.adapter.cubism.editor;

import static dev.turboism.adapter.cubism.editor.EditorTestFixtures.desc;
import static dev.turboism.adapter.cubism.editor.EditorTestFixtures.internal;
import static dev.turboism.adapter.cubism.editor.EditorTestFixtures.method;
import static dev.turboism.adapter.cubism.editor.EditorTestFixtures.type;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.editor.history.EditorHistorySnapshotProvider;
import dev.turboism.adapter.cubism.editor.object.CoordinatorAuthoringWriter;
import dev.turboism.adapter.cubism.editor.transaction.EditorAmbientTransactionRejection;
import dev.turboism.adapter.cubism.editor.transaction.RuntimeAuthoringTransactionProvider;
import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.contract.StaticSelector;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorDeformerInspectorSelectorContract;
import dev.turboism.mapping.verification.selector.EditorGlueInspectorSelectorContract;
import dev.turboism.mapping.verification.selector.EditorHistoryReadSelectorContract;
import dev.turboism.mapping.verification.selector.EditorObjectReadSelectorContract;
import dev.turboism.mapping.verification.selector.EditorPartInspectorIdWriteSelectorContract;
import dev.turboism.mapping.verification.selector.EditorPartInspectorSelectorContract;
import dev.turboism.mapping.verification.selector.EditorPartOpacitySelectorContract;
import dev.turboism.mapping.verification.selector.EditorPartTreeSelectorContract;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.model.AlphaComposition;
import dev.turboism.sdk.cubism.model.Color;
import dev.turboism.sdk.cubism.model.GlueId;
import dev.turboism.sdk.cubism.model.PartId;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionOptions;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionOutcome;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/**
 * Editor Inspector family writes (Deformer / Part / Glue) against a simulated
 * host, asserting the native Undo envelope (edit begin, undo admit, mutation,
 * model instance refresh, palette refresh, dirty, edit end) and the fail-closed
 * rules from the decompiled wrappers.
 */
class EditorInspectorWriteAccessTest {

    @Test
    void deformerNameWriteUsesNativeUndoEnvelopeAndBothPaletteRefreshes() {
        final Fixture fixture = new Fixture();
        Host.document = fixture.document;
        final var access = new EditorBackedCubismModelAccess(resolver(false), "session-a");

        final var deformer = access.active().deformers().find(new DeformerId("Warp1"));
        assertEquals("Warp1", deformer.name());
        deformer.setName("BodyWarp");

        assertEquals("BodyWarp", fixture.warp.source.localName);
        assertEquals(1, fixture.editMode.edits.size());
        assertTrue(fixture.document.dirty);
        assertEquals(1, fixture.source.updateCount);
        assertEquals(1, fixture.pack.partRefreshCount);
        assertEquals(1, fixture.pack.deformerRefreshCount);
        assertEquals(1, fixture.pack.repaintCount);
        assertFalse(fixture.editMode.aborted);
    }

    @Test
    void deformerIdWriteValidatesRulesAndVerifiesModel() {
        final Fixture fixture = new Fixture();
        Host.document = fixture.document;
        final var access = new EditorBackedCubismModelAccess(resolver(false), "session-a");
        final var deformer = access.active().deformers().find(new DeformerId("Warp1"));

        assertThrows(IllegalArgumentException.class, () -> deformer.setId(new DeformerId("")));
        assertThrows(IllegalArgumentException.class, () -> deformer.setId(new DeformerId("1leading-digit")));
        assertThrows(IllegalArgumentException.class, () -> deformer.setId(new DeformerId("has space")));
        assertThrows(IllegalArgumentException.class, () -> deformer.setId(new DeformerId("Warp2")));
        assertEquals(0, fixture.editMode.edits.size());
        assertEquals("Warp1", fixture.warp.source.id.value());

        deformer.setId(new DeformerId("WarpRenamed"));
        assertEquals("WarpRenamed", fixture.warp.source.id.value());
        assertEquals(1, fixture.verifyCount);
        assertEquals(1, fixture.source.updateCount);
        assertEquals(1, fixture.editMode.edits.size());
        assertTrue(fixture.document.dirty);
    }

    @Test
    void setIdOnDeformerPartAndGluePublishesSetIdLifecycleEventAndHonorsVeto() throws Exception {
        final Fixture fixture = new Fixture();
        Host.document = fixture.document;
        final dev.turboism.core.runtime.RuntimeScheduler scheduler = dev.turboism.testkit.RuntimeTestKit.scheduler();
        try {
            final dev.turboism.core.event.RuntimeEventBroker broker =
                    new dev.turboism.core.event.RuntimeEventBroker(scheduler);
            final dev.turboism.core.event.RuntimeEventBroker.Owner owner = broker.admit("test.set-id.e2e");
            owner.activate();
            final dev.turboism.core.event.PluginEventBus bus = new dev.turboism.core.event.PluginEventBus(
                    broker, owner.key(), dev.turboism.permissions.PermissionChecker.allowAll());

            final var shouldVeto = new java.util.concurrent.atomic.AtomicBoolean(true);
            final var recordedVetos = new java.util.concurrent.CopyOnWriteArrayList<
                    dev.turboism.sdk.cubism.event.ModelObjectLifecycleEvent.BeforeVeto>();
            final var afterLatch = new java.util.concurrent.CountDownLatch(3);

            bus.subscribe(dev.turboism.sdk.cubism.event.ModelObjectLifecycleEvent.BeforeVeto.class, e -> {
                recordedVetos.add(e);
                if (shouldVeto.get()) {
                    e.cancel("set-id-blocked");
                }
            });
            bus.subscribe(dev.turboism.sdk.cubism.event.ModelObjectLifecycleEvent.After.class, e -> {
                afterLatch.countDown();
            });

            final var modelEvents = new dev.turboism.adapter.cubism.model.ModelObjectLifecycleEvents();
            modelEvents.attachEventBroker(broker);

            final var access = new EditorBackedCubismModelAccess(resolver(false), "session-a");
            access.bindModelObjectLifecycleEvents(modelEvents);
            final var model = access.active();

            final var deformer = model.deformers().find(new DeformerId("Warp1"));
            final var part = model.parts().find(new PartId("PartClip"));
            final var glue = model.glues().find(new GlueId("Glue1"));

            // 1. Veto aborts SET_ID on Deformer, Part, and Glue with zero edits.
            assertThrows(
                    dev.turboism.sdk.cubism.model.ModelObjectOperationException.class,
                    () -> deformer.setId(new DeformerId("WarpRenamed")));
            assertThrows(
                    dev.turboism.sdk.cubism.model.ModelObjectOperationException.class,
                    () -> part.setId(new PartId("PartRenamed")));
            assertThrows(
                    dev.turboism.sdk.cubism.model.ModelObjectOperationException.class,
                    () -> glue.setId(new GlueId("GlueRenamed")));

            assertEquals("Warp1", fixture.warp.source.id.value());
            assertEquals("PartClip", fixture.partClip.source.id.value());
            assertEquals("Glue1", fixture.glue.source.id.value());
            assertEquals(0, fixture.editMode.edits.size());
            assertEquals(3, recordedVetos.size());
            assertTrue(recordedVetos.stream()
                    .allMatch(v ->
                            v.operation() == dev.turboism.sdk.cubism.event.ModelObjectLifecycleEvent.Operation.SET_ID));
            assertEquals(Optional.of("WarpRenamed"), recordedVetos.get(0).requestedName());
            assertEquals(Optional.of("PartRenamed"), recordedVetos.get(1).requestedName());
            assertEquals(Optional.of("GlueRenamed"), recordedVetos.get(2).requestedName());

            // 2. Allowed path executes SET_ID and publishes After for all three objects.
            shouldVeto.set(false);
            deformer.setId(new DeformerId("WarpRenamed"));
            part.setId(new PartId("PartRenamed"));
            glue.setId(new GlueId("GlueRenamed"));

            assertTrue(afterLatch.await(5, java.util.concurrent.TimeUnit.SECONDS));
            assertEquals("WarpRenamed", fixture.warp.source.id.value());
            assertEquals("PartRenamed", fixture.partClip.source.id.value());
            assertEquals("GlueRenamed", fixture.glue.source.id.value());
            assertEquals(3, fixture.editMode.edits.size());
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void deformerTargetWriteUsesHostChangeTargetDeformer() {
        final Fixture fixture = new Fixture();
        Host.document = fixture.document;
        final var access = new EditorBackedCubismModelAccess(resolver(false), "session-a");
        final var deformer = access.active().deformers().find(new DeformerId("Warp1"));

        assertThrows(
                IllegalArgumentException.class, () -> deformer.setTargetDeformer(Optional.of(new DeformerId("Warp1"))));
        assertThrows(
                IllegalArgumentException.class,
                () -> deformer.setTargetDeformer(Optional.of(new DeformerId("Rotation1"))));
        assertThrows(
                IllegalArgumentException.class,
                () -> deformer.setTargetDeformer(Optional.of(new DeformerId("Absent"))));
        assertEquals(0, fixture.editMode.edits.size());

        deformer.setTargetDeformer(Optional.of(new DeformerId("Warp2")));
        assertEquals(fixture.warp2.source.guid, fixture.warp.source.targetGuid);
        assertEquals(1, fixture.warp.source.handler.changeCount);
        assertEquals(1, fixture.editMode.edits.size());
        assertTrue(fixture.document.dirty);
        assertFalse(fixture.editMode.aborted);
    }

    @Test
    void deformerTargetDetachUsesRootGuid() {
        final Fixture fixture = new Fixture();
        Host.document = fixture.document;
        final var access = new EditorBackedCubismModelAccess(resolver(false), "session-a");
        final var deformer = access.active().deformers().find(new DeformerId("Warp1"));

        deformer.setTargetDeformer(Optional.empty());
        assertEquals(DeformerGuid.ROOT, fixture.warp.source.targetGuid);
        assertEquals(1, fixture.warp.source.handler.changeCount);
    }

    @Test
    void deformerColorWriteRejectsOldTargetVersionAndMutatesFormColor() {
        final Fixture fixture = new Fixture();
        Host.document = fixture.document;
        fixture.source.targetVersionNo = 4_000_000;
        final var access = new EditorBackedCubismModelAccess(resolver(false), "session-a");
        final var deformer = access.active().deformers().find(new DeformerId("Warp1"));

        assertThrows(IllegalStateException.class, () -> deformer.setMultiplyColor(new Color(0.5F, 0.5F, 0.5F, 1.0F)));
        assertThrows(IllegalArgumentException.class, () -> deformer.setScreenColor(new Color(1.5F, 0F, 0F, 1F)));
        assertEquals(0, fixture.editMode.edits.size());

        fixture.source.targetVersionNo = 4_020_000;
        deformer.setMultiplyColor(new Color(0.25F, 0.5F, 0.75F, 1.0F));
        assertEquals(0.25F, fixture.warp.form.multiply.r);
        assertEquals(0.5F, fixture.warp.form.multiply.g);
        assertEquals(0.75F, fixture.warp.form.multiply.b);
        assertEquals(1.0F, fixture.warp.form.multiply.a);
        assertEquals(1, fixture.editMode.edits.size());
        assertTrue(fixture.document.dirty);

        deformer.setScreenColor(new Color(1.0F, 0.0F, 0.0F, 1.0F));
        assertEquals(1.0F, fixture.warp.form.screen.r);
        assertEquals(0.0F, fixture.warp.form.screen.g);
    }

    @Test
    void partIdWriteWorksOnBothVersionsAnd52RejectsMaskAndAlpha() {
        final Fixture fixture = new Fixture();
        Host.document = fixture.document;
        final var access = new EditorBackedCubismModelAccess(resolver(false), "session-a");
        var part = access.active().parts().find(new PartId("PartClip"));

        part.setId(new PartId("PartRenamed"));
        assertEquals("PartRenamed", fixture.partClip.source.id.value());
        assertEquals(1, fixture.verifyCount);
        assertEquals(1, fixture.editMode.edits.size());
        assertTrue(fixture.document.dirty);

        part = access.active().parts().find(new PartId("PartRenamed"));
        part.setMaskIds(List.of(new ArtMeshId("ArtA"), new ArtMeshId("ArtB")));
        assertEquals(List.of(fixture.artA.guid, fixture.artB.guid), fixture.partClip.source.clipGuids);
        assertEquals(2, fixture.editMode.edits.size());

        part.setAlphaComposition(AlphaComposition.ATOP);
        assertEquals(AlphaMode.ATOP, fixture.partClip.source.alphaComposition);
        assertEquals(3, fixture.editMode.edits.size());
    }

    @Test
    void part52ResolverAllowsIdWriteButFailsClosedForMaskAndAlpha() {
        final Fixture fixture = new Fixture();
        Host.document = fixture.document;
        final var access = new EditorBackedCubismModelAccess(resolver(true), "session-a");
        var part = access.active().parts().find(new PartId("PartClip"));

        part.setId(new PartId("Part52Renamed"));
        assertEquals("Part52Renamed", fixture.partClip.source.id.value());
        assertEquals(1, fixture.editMode.edits.size());

        final var renamed = access.active().parts().find(new PartId("Part52Renamed"));
        // Reads and writes both fail closed on 5.2 with UnsupportedOperationException
        // (never VerifiedAccessException from a missing 5.3-only alias).
        assertThrows(UnsupportedOperationException.class, () -> renamed.maskIds());
        assertThrows(UnsupportedOperationException.class, () -> renamed.alphaComposition());
        assertThrows(UnsupportedOperationException.class, () -> renamed.setMaskIds(List.of(new ArtMeshId("ArtA"))));
        assertThrows(UnsupportedOperationException.class, () -> renamed.setAlphaComposition(AlphaComposition.OUT));
        assertEquals(1, fixture.editMode.edits.size());
        assertEquals(0, fixture.partClip.source.clipGuids.size());
    }

    @Test
    void partMaskWriteFailsClosedWhenArtMeshIsAbsent() {
        final Fixture fixture = new Fixture();
        Host.document = fixture.document;
        final var access = new EditorBackedCubismModelAccess(resolver(false), "session-a");
        final var part = access.active().parts().find(new PartId("PartClip"));

        assertThrows(IllegalArgumentException.class, () -> part.setMaskIds(List.of(new ArtMeshId("Absent"))));
        assertEquals(0, fixture.editMode.edits.size());
    }

    @Test
    void authoringTransactionGroupsGlueWritesIntoOneNativeEditAndHistoryEntry() {
        final Fixture fixture = new Fixture();
        Host.document = fixture.document;
        final var access = new EditorBackedCubismModelAccess(resolver(false), "session-a");
        final var service = ((RuntimeAuthoringTransactionProvider) access).authoringTransactions("plugin.test");

        final var result = service.execute(AuthoringTransactionOptions.of("Adjust eye glues"), () -> {
            final var glue = access.active().glues().find(new GlueId("Glue1"));
            glue.setName("MainGlue");
            glue.setIntensity(0.75F);
            glue.setDrawableA(new ArtMeshId("ArtB"));
            glue.setDrawableB(new ArtMeshId("ArtA"));
            glue.setId(new GlueId("GlueRenamed"));
            return "GlueRenamed";
        });

        assertEquals(AuthoringTransactionOutcome.COMMITTED, result.outcome());
        assertEquals(Optional.of("GlueRenamed"), result.value());
        assertTrue(result.receipt().orElseThrow().historyEntryId().isPresent());
        assertEquals("MainGlue", fixture.glue.source.localName);
        assertEquals(0.75F, fixture.glue.form.intensity);
        assertEquals(fixture.artB.guid, fixture.glue.source.targetAGuid);
        assertEquals(fixture.artA.guid, fixture.glue.source.targetBGuid);
        assertEquals("GlueRenamed", fixture.glue.source.id.value());
        assertEquals(1, fixture.editMode.edits.size());
        assertEquals(List.of("Adjust eye glues"), fixture.editMode.edits);
        assertEquals(5, fixture.editMode.groups.get(0).undoAddCount);
        assertEquals(1, fixture.document.undoManager.entries.size());
        assertEquals(
                "Adjust eye glues", fixture.document.undoManager.entries.get(0).presentationName());
        final var projectedHistory =
                new EditorHistorySnapshotProvider(() -> Optional.of(resolver(false)), () -> 1).snapshot();
        assertEquals(
                result.receipt().orElseThrow().historyEntryId().orElseThrow(),
                projectedHistory.entries().get(0).entryId().orElseThrow().value());
        assertEquals(
                result.receipt().orElseThrow().transactionId(),
                projectedHistory.entries().get(0).transactionId().orElseThrow());
        assertEquals(
                2,
                fixture.source.updateCount,
                "one ID-index refresh before child readback plus the coalesced root refresh");
        assertEquals(1, fixture.pack.partRefreshCount);
        assertEquals(1, fixture.pack.deformerRefreshCount);
        assertEquals(1, fixture.pack.repaintCount);
        assertTrue(fixture.document.dirty);
        assertFalse(fixture.editMode.aborted);
    }

    @Test
    void glueTransactionRoutesTheSameFiveWritesAcrossEveryReviewedEditorVersion() {
        for (String version : List.of("5.2.03", "5.3.02", "5.3.03")) {
            final Fixture fixture = new Fixture();
            Host.document = fixture.document;
            final var access = new EditorBackedCubismModelAccess(resolver(version), "session-" + version);
            final var service = ((RuntimeAuthoringTransactionProvider) access).authoringTransactions("plugin.test");

            assertEquals(Optional.of(version), access.active().glues().providerVersion());
            // Native Cubism indexes instances by the old ID until update-instances runs.
            fixture.source.model.freezeGlueIndex();
            final var result = service.execute(AuthoringTransactionOptions.of("Adjust Glue on " + version), () -> {
                final var glue = access.active().glues().find(new GlueId("Glue1"));
                glue.setName("MainGlue");
                glue.setIntensity(0.75F);
                glue.setDrawableA(new ArtMeshId("ArtB"));
                glue.setDrawableB(new ArtMeshId("ArtA"));
                glue.setId(new GlueId("GlueRenamed"));
                // The original wrapper is intentionally stale after an ID change; readback must
                // resolve the new identity rather than reusing that wrapper.
                final var readback = access.active().glues().find(new GlueId("GlueRenamed"));
                assertEquals(0.75F, readback.intensity(), "readback must work before root commit");
                return readback.id().value();
            });

            assertEquals(AuthoringTransactionOutcome.COMMITTED, result.outcome(), version);
            assertEquals(Optional.of("GlueRenamed"), result.value(), version);
            assertEquals(1, fixture.editMode.edits.size(), version);
            assertEquals(5, fixture.editMode.groups.get(0).undoAddCount, version);
            assertEquals(1, fixture.document.undoManager.entries.size(), version);
            assertEquals("GlueRenamed", fixture.glue.source.id.value(), version);
            assertEquals(0.75F, fixture.glue.form.intensity, version);
            assertFalse(fixture.editMode.aborted, version);
        }
    }

    @Test
    void glueIdRollbackRestoresNativeInstanceIndexAsWellAsSourceIdentity() {
        final Fixture fixture = new Fixture();
        Host.document = fixture.document;
        final var access = new EditorBackedCubismModelAccess(resolver(false), "session-a");
        fixture.source.model.freezeGlueIndex();
        final var service = ((RuntimeAuthoringTransactionProvider) access).authoringTransactions("plugin.test");
        final java.util.concurrent.atomic.AtomicBoolean readbackCompleted =
                new java.util.concurrent.atomic.AtomicBoolean();
        final var result = service.execute(AuthoringTransactionOptions.of("Rejected Glue ID edit"), () -> {
            access.active().glues().find(new GlueId("Glue1")).setId(new GlueId("TemporaryGlue"));
            assertEquals(
                    0.5F,
                    access.active().glues().find(new GlueId("TemporaryGlue")).intensity());
            readbackCompleted.set(true);
            throw new IllegalArgumentException("injected later step failure");
        });
        assertEquals(AuthoringTransactionOutcome.ROLLED_BACK, result.outcome());
        assertTrue(readbackCompleted.get(), "rollback must happen after successful renamed-ID readback");
        assertEquals("Glue1", fixture.glue.source.id.value());
        assertEquals(0.5F, access.active().glues().find(new GlueId("Glue1")).intensity());
        assertEquals(null, fixture.source.model.getObject(new Id("TemporaryGlue")));
        assertTrue(fixture.document.undoManager.entries.isEmpty());
    }

    @Test
    void failedGlueTransactionAbortsAndRestoresTheEarlierContribution() {
        final Fixture fixture = new Fixture();
        Host.document = fixture.document;
        final var access = new EditorBackedCubismModelAccess(resolver(false), "session-a");
        final var service = ((RuntimeAuthoringTransactionProvider) access).authoringTransactions("plugin.test");

        final var result = service.execute(AuthoringTransactionOptions.of("Invalid eye glue update"), () -> {
            final var glue = access.active().glues().find(new GlueId("Glue1"));
            glue.setName("TemporaryGlue");
            glue.setIntensity(2.0F);
            return null;
        });

        assertEquals(AuthoringTransactionOutcome.ROLLED_BACK, result.outcome());
        assertEquals(null, fixture.glue.source.localName);
        assertEquals(0.5F, fixture.glue.form.intensity);
        assertEquals(1, fixture.editMode.edits.size());
        assertEquals(1, fixture.editMode.groups.get(0).undoAddCount);
        assertTrue(fixture.editMode.aborted);
        assertEquals(0, fixture.document.undoManager.entries.size());
        assertEquals(0, fixture.source.updateCount);
        assertEquals(0, fixture.pack.partRefreshCount);
        assertEquals(0, fixture.pack.deformerRefreshCount);
        assertEquals(0, fixture.pack.repaintCount);
        assertFalse(fixture.document.dirty);
    }

    /**
     * Ambient envelope join: a migrated hand-written envelope inside an authoring transaction
     * admits its native Undo object into the root edit instead of opening a detached
     * {@code edit-mode} bracket. Commit produces exactly one native Undo group carrying the
     * transaction label, and refresh/dirty work is deferred to the coalesced root commit.
     */
    @Test
    void envelopeWritesInsideTransactionJoinTheAmbientRootAndCommitAsOneGroup() {
        final Fixture fixture = new Fixture();
        Host.document = fixture.document;
        final var access = new EditorBackedCubismModelAccess(resolver(false), "session-a");
        final var service = ((RuntimeAuthoringTransactionProvider) access).authoringTransactions("plugin.test");

        final var result = service.execute(AuthoringTransactionOptions.of("Restyle clip part"), () -> {
            final var part = access.active().parts().find(new PartId("PartClip"));
            part.setOpacity(0.5F);
            part.setId(new PartId("PartClipRenamed"));
            return null;
        });

        assertEquals(AuthoringTransactionOutcome.COMMITTED, result.outcome());
        assertEquals(1, fixture.editMode.edits.size(), "one root edit only");
        assertEquals(List.of("Restyle clip part"), fixture.editMode.edits);
        assertEquals(
                2,
                fixture.editMode.groups.get(0).undoAddCount,
                "both envelope writes admit into the single root group");
        assertEquals(0, fixture.editMode.groups.get(0).groupUndoCount);
        assertEquals(1, fixture.document.undoManager.entries.size());
        assertEquals(
                "Restyle clip part", fixture.document.undoManager.entries.get(0).presentationName());
        assertEquals(0.5F, fixture.partClip.form.opacity);
        assertEquals("PartClipRenamed", fixture.partClip.source.id.value());
        assertEquals(List.of("end:false"), fixture.editMode.order);
        assertTrue(fixture.source.updateCount >= 1, "coalesced update-instances at commit");
        assertEquals(1, fixture.pack.partRefreshCount);
        assertEquals(1, fixture.pack.deformerRefreshCount);
        assertEquals(1, fixture.pack.repaintCount);
        assertTrue(fixture.document.dirty);
    }

    /**
     * Rollback of a transaction containing joined envelope writes must rewind them through the
     * native {@code undo.group-undo} member while the root bracket is still open — aborting the
     * bracket alone discards the group without restoring model state.
     */
    @Test
    void envelopeWriteRollbackRunsGroupUndoBeforeAbortAndRestoresModelState() {
        final Fixture fixture = new Fixture();
        Host.document = fixture.document;
        final var access = new EditorBackedCubismModelAccess(resolver(false), "session-a");
        final var service = ((RuntimeAuthoringTransactionProvider) access).authoringTransactions("plugin.test");

        final var result = service.execute(AuthoringTransactionOptions.of("Restyle clip part"), () -> {
            final var part = access.active().parts().find(new PartId("PartClip"));
            part.setOpacity(0.5F);
            part.setId(new PartId("PartClipRenamed"));
            throw new IllegalStateException("later step failed");
        });

        assertEquals(AuthoringTransactionOutcome.ROLLED_BACK, result.outcome());
        assertEquals(
                1,
                fixture.editMode.groups.get(0).groupUndoCount,
                "native group undo must rewind the admitted envelope undos");
        assertEquals(
                List.of("group-undo", "end:true"),
                fixture.editMode.order,
                "group-undo must run before the aborting edit-mode.end");
        assertEquals(1.0F, fixture.partClip.form.opacity, "group undo restores the opacity snapshot");
        assertEquals("PartClip", fixture.partClip.source.id.value(), "group undo restores the part id snapshot");
        assertTrue(fixture.document.undoManager.entries.isEmpty());
        assertEquals(0, fixture.pack.partRefreshCount, "rollback must not refresh");
        assertEquals(0, fixture.pack.repaintCount);
        assertFalse(fixture.document.dirty);
    }

    /**
     * Mixed transaction: a coordinator-native contribution (glue write) and a migrated
     * hand-written envelope (part write) share the same root Undo group, and one group-undo
     * rewinds both on rollback.
     */
    @Test
    void mixedCoordinatorAndEnvelopeWritesShareOneRootGroupAndRollBackTogether() {
        final Fixture fixture = new Fixture();
        Host.document = fixture.document;
        final var access = new EditorBackedCubismModelAccess(resolver(false), "session-a");
        final var service = ((RuntimeAuthoringTransactionProvider) access).authoringTransactions("plugin.test");

        final var committed = service.execute(AuthoringTransactionOptions.of("Mixed write"), () -> {
            access.active().glues().find(new GlueId("Glue1")).setName("MainGlue");
            access.active().parts().find(new PartId("PartClip")).setOpacity(0.25F);
            return null;
        });
        assertEquals(AuthoringTransactionOutcome.COMMITTED, committed.outcome());
        assertEquals(1, fixture.editMode.edits.size());
        assertEquals(
                2,
                fixture.editMode.groups.get(0).undoAddCount,
                "glue contribution and part envelope admit into the same root group");

        final Fixture rollbackFixture = new Fixture();
        Host.document = rollbackFixture.document;
        final var rollbackAccess = new EditorBackedCubismModelAccess(resolver(false), "session-b");
        final var rollbackService =
                ((RuntimeAuthoringTransactionProvider) rollbackAccess).authoringTransactions("plugin.test");
        final var rolledBack = rollbackService.execute(AuthoringTransactionOptions.of("Mixed write"), () -> {
            rollbackAccess.active().glues().find(new GlueId("Glue1")).setName("MainGlue");
            rollbackAccess.active().parts().find(new PartId("PartClip")).setOpacity(0.25F);
            throw new IllegalStateException("later step failed");
        });
        assertEquals(AuthoringTransactionOutcome.ROLLED_BACK, rolledBack.outcome());
        assertEquals(1, rollbackFixture.editMode.groups.get(0).groupUndoCount);
        assertEquals(List.of("group-undo", "end:true"), rollbackFixture.editMode.order);
        assertEquals(1.0F, rollbackFixture.partClip.form.opacity);
        assertEquals(
                "Glue1",
                rollbackAccess.active().glues().find(new GlueId("Glue1")).name(),
                "group undo restores the glue name snapshot (raw localName is null again)");
        assertTrue(rollbackFixture.document.undoManager.entries.isEmpty());
    }

    /**
     * Kill switch: {@code turboism.editorAmbientEnvelopeJoin=false} restores the batch-056
     * wave-1 fail-closed behaviour — a hand-written envelope inside an ambient transaction
     * rejects with the typed ambient rejection and leaves no Undo entry behind.
     */
    @Test
    void envelopeJoinKillSwitchRestoresFailClosedRejection() {
        final Fixture fixture = new Fixture();
        Host.document = fixture.document;
        System.setProperty(CoordinatorAuthoringWriter.ENABLED_PROPERTY, "false");
        try {
            final var access = new EditorBackedCubismModelAccess(resolver(false), "session-a");
            final var service = ((RuntimeAuthoringTransactionProvider) access).authoringTransactions("plugin.test");

            final var result = service.execute(AuthoringTransactionOptions.of("Rejected envelope write"), () -> {
                final var part = access.active().parts().find(new PartId("PartClip"));
                final EditorAmbientTransactionRejection rejection = assertThrows(
                        EditorAmbientTransactionRejection.class,
                        () -> part.setId(new PartId("Detached")),
                        "kill switch must restore fail-closed envelope rejection");
                assertTrue(rejection.getMessage().contains("detached Undo group"));
                return null;
            });

            assertEquals(AuthoringTransactionOutcome.NO_CHANGE, result.outcome());
            assertEquals("PartClip", fixture.partClip.source.id.value());
            assertEquals(0, fixture.editMode.edits.size(), "no native edit may begin");
            assertTrue(fixture.document.undoManager.entries.isEmpty());
            assertEquals(0, fixture.pack.partRefreshCount);
            assertFalse(fixture.document.dirty);
        } finally {
            System.clearProperty(CoordinatorAuthoringWriter.ENABLED_PROPERTY);
        }
    }

    /**
     * Kill switch, propagation variant: with admission disabled an envelope rejection that
     * escapes the callback rolls the root transaction back exactly as in wave 1.
     */
    @Test
    void envelopeJoinKillSwitchPropagatingRejectionRollsBackTheRootTransaction() {
        final Fixture fixture = new Fixture();
        Host.document = fixture.document;
        System.setProperty(CoordinatorAuthoringWriter.ENABLED_PROPERTY, "false");
        try {
            final var access = new EditorBackedCubismModelAccess(resolver(false), "session-a");
            final var service = ((RuntimeAuthoringTransactionProvider) access).authoringTransactions("plugin.test");

            final var result = service.execute(AuthoringTransactionOptions.of("Envelope write escapes"), () -> {
                access.active().parts().find(new PartId("PartClip")).setId(new PartId("Detached"));
                return null;
            });

            assertEquals(AuthoringTransactionOutcome.ROLLED_BACK, result.outcome());
            assertEquals("PartClip", fixture.partClip.source.id.value());
            assertEquals(0, fixture.editMode.edits.size());
            assertTrue(fixture.document.undoManager.entries.isEmpty());
            assertFalse(fixture.document.dirty);
        } finally {
            System.clearProperty(CoordinatorAuthoringWriter.ENABLED_PROPERTY);
        }
    }

    @Test
    void glueNameIdIntensityAndDrawableWritesUseNativeUndoEnvelope() {
        final Fixture fixture = new Fixture();
        Host.document = fixture.document;
        final var access = new EditorBackedCubismModelAccess(resolver(false), "session-a");
        var glue = access.active().glues().find(new GlueId("Glue1"));

        assertEquals("Glue1", glue.name());
        assertEquals(0.5F, glue.intensity());

        glue.setName("MainGlue");
        assertEquals("MainGlue", fixture.glue.source.localName);
        assertEquals(1, fixture.verifyCount);

        glue.setId(new GlueId("GlueRenamed"));
        assertEquals("GlueRenamed", fixture.glue.source.id.value());
        assertEquals(2, fixture.verifyCount);

        glue = access.active().glues().find(new GlueId("GlueRenamed"));
        glue.setIntensity(0.75F);
        assertEquals(0.75F, fixture.glue.form.intensity);

        glue.setDrawableA(new ArtMeshId("ArtB"));
        assertEquals(fixture.artB.guid, fixture.glue.source.targetAGuid);
        glue.setDrawableB(new ArtMeshId("ArtA"));
        assertEquals(fixture.artA.guid, fixture.glue.source.targetBGuid);

        assertEquals(5, fixture.editMode.edits.size());
        assertTrue(fixture.document.dirty);
        assertFalse(fixture.editMode.aborted);
    }

    @Test
    void glueIntensityValidatesModelSpaceRange() {
        final Fixture fixture = new Fixture();
        Host.document = fixture.document;
        final var access = new EditorBackedCubismModelAccess(resolver(false), "session-a");
        final var glue = access.active().glues().find(new GlueId("Glue1"));

        assertThrows(IllegalArgumentException.class, () -> glue.setIntensity(-0.1F));
        assertThrows(IllegalArgumentException.class, () -> glue.setIntensity(1.1F));
        glue.setIntensity(0.5F); // unchanged value skips the envelope
        assertEquals(0, fixture.editMode.edits.size());
    }

    @Test
    void noOpWritesSkipTheUndoEnvelope() {
        final Fixture fixture = new Fixture();
        Host.document = fixture.document;
        final var access = new EditorBackedCubismModelAccess(resolver(false), "session-a");
        access.active().deformers().find(new DeformerId("Warp1")).setName("Warp1");
        access.active().deformers().find(new DeformerId("Warp1")).setId(new DeformerId("Warp1"));
        access.active().parts().find(new PartId("PartClip")).setId(new PartId("PartClip"));
        access.active().glues().find(new GlueId("Glue1")).setDrawableA(new ArtMeshId("ArtA"));

        assertEquals(0, fixture.editMode.edits.size());
        assertFalse(fixture.document.dirty);
    }

    // ------------------------------------------------------------------
    // Fixture
    // ------------------------------------------------------------------

    private static VerifiedMemberResolver resolver(final boolean cubism52) {
        return resolver(cubism52 ? "5.2.03" : "5.3.02");
    }

    private static VerifiedMemberResolver resolver(final String version) {
        if (!List.of("5.2.03", "5.3.02", "5.3.03").contains(version)) {
            throw new IllegalArgumentException("unsupported fixture version: " + version);
        }
        final boolean cubism52 = "5.2.03".equals(version);
        final List<StaticSelector> selectors = new ArrayList<>();
        selectors.add(StaticSelector.classSelector("cubism.editor-model.app-controller.class", internal(Host.class)));
        selectors.add(StaticSelector.staticMethod(
                "cubism.editor-model.app-controller.instance",
                internal(Host.class),
                "instance",
                desc(Host.class),
                StaticSelector.ACCESS_PUBLIC | StaticSelector.ACCESS_STATIC));
        selectors.add(method(
                "cubism.editor-model.app-controller.current-document",
                Host.class,
                "currentDocument",
                desc(Document.class)));
        selectors.add(method(
                "cubism.editor-model.app-controller.complete-pack",
                Host.class,
                "completePack",
                desc(CompletePack.class)));
        selectors.add(
                StaticSelector.classSelector("cubism.editor-model.modeling-document.class", internal(Document.class)));
        selectors.add(method(
                "cubism.editor-model.modeling-document.model-source",
                Document.class,
                "modelSource",
                desc(ModelSource.class)));
        selectors.add(method(
                "cubism.editor-model.modeling-document.edit-mode", Document.class, "editMode", desc(EditMode.class)));
        selectors.add(method("cubism.editor-model.modeling-document.mark-dirty", Document.class, "markDirty", "()V"));
        selectors.add(method(
                "cubism.editor-history.document.undo-manager", Document.class, "undoManager", desc(UndoManager.class)));
        selectors.add(StaticSelector.classSelector("cubism.editor-history.manager.class", internal(UndoManager.class)));
        selectors.add(
                method("cubism.editor-history.manager.entries", UndoManager.class, "entries", "()Ljava/util/List;"));
        selectors.add(method("cubism.editor-history.manager.position", UndoManager.class, "position", "()I"));
        selectors.add(method("cubism.editor-history.manager.can-undo", UndoManager.class, "canUndo", "()Z"));
        selectors.add(method("cubism.editor-history.manager.can-redo", UndoManager.class, "canRedo", "()Z"));
        selectors.addAll(EditorSelectorCatalog.historyEntrySelectors(UndoEntry.class));
        selectors.add(method(
                "cubism.editor-model.edit-mode.begin",
                EditMode.class,
                "begin",
                "(Ljava/lang/String;)" + type(GroupUndo.class)));
        selectors.add(method("cubism.editor-model.edit-mode.end", EditMode.class, "end", "(ZLjava/lang/Object;)V"));
        selectors.add(method("cubism.editor-model.undo.add", GroupUndo.class, "add", "(" + type(Undo.class) + "Z)Z"));
        selectors.add(method(
                "cubism.editor-model.undo.add-listener", Undo.class, "addListener", "(" + type(Listener.class) + ")Z"));
        selectors.add(method("cubism.editor-model.undo.group-undo", GroupUndo.class, "groupUndo", "()V"));
        selectors.add(StaticSelector.classSelector("cubism.editor-model.part-form.class", internal(PartForm.class)));
        selectors.add(method("cubism.editor-model.part-form.opacity", PartForm.class, "opacity", "()F"));
        selectors.add(method("cubism.editor-model.part-form.set-opacity", PartForm.class, "setOpacity", "(F)V"));
        selectors.add(
                StaticSelector.classSelector("cubism.editor-model.undo-listener.class", internal(Listener.class)));
        selectors.add(method("cubism.editor-model.model-source.guid", ModelSource.class, "guid", desc(Id.class)));
        selectors.add(method(
                "cubism.editor-model.model-source.current-instance",
                ModelSource.class,
                "currentInstance",
                desc(Model.class)));
        selectors.add(StaticSelector.classSelector("cubism.editor-model.model.class", internal(Model.class)));
        selectors.add(StaticSelector.classSelector("cubism.editor-model.guid.class", internal(Id.class)));
        selectors.add(method("cubism.editor-model.guid.value", Id.class, "value", "()Ljava/lang/String;"));
        selectors.add(method("cubism.editor-model.id.value", Id.class, "value", "()Ljava/lang/String;"));
        selectors.add(
                method("cubism.editor-model.model-source.parts", ModelSource.class, "parts", "()Ljava/util/List;"));
        selectors.add(method(
                "cubism.editor-model.model-source.update-instances", ModelSource.class, "updateInstances", "()V"));
        selectors.add(StaticSelector.staticMethod(
                "cubism.editor-model.model-source.verify",
                internal(ModelSource.class),
                "verify$default",
                "(L" + internal(ModelSource.class) + ";ZLjava/lang/Object;ILjava/lang/Object;)V",
                StaticSelector.ACCESS_PUBLIC | StaticSelector.ACCESS_STATIC));
        selectors.add(method(
                "cubism.editor-model.model-source.target-version",
                ModelSource.class,
                "getTargetVersion",
                desc(TargetVersion.class)));
        selectors.add(method("cubism.editor-model.target-version.number", TargetVersion.class, "a", "()I"));
        selectors.add(method("cubism.editor-model.model.parts", Model.class, "parts", "()Ljava/util/List;"));
        selectors.add(
                method("cubism.editor-model.model.all-art-meshes", Model.class, "allArtMeshes", "()Ljava/util/List;"));
        selectors.add(
                method("cubism.editor-model.model.all-deformers", Model.class, "allDeformers", "()Ljava/util/List;"));
        selectors.add(method(
                "cubism.editor-model.model.get-object",
                Model.class,
                "getObject",
                "(" + type(Id.class) + ")" + type(Object.class)));
        selectors.add(StaticSelector.classSelector("cubism.editor-model.part.class", internal(HostPart.class)));
        selectors.add(method("cubism.editor-model.part.source", HostPart.class, "source", desc(PartSource.class)));
        selectors.add(
                method("cubism.editor-model.art-mesh.source", HostArtMesh.class, "source", desc(ArtMeshSource.class)));
        selectors.add(method(
                "cubism.editor-model.part.current-keyform", HostPart.class, "currentForm", desc(PartForm.class)));
        selectors.add(
                StaticSelector.classSelector("cubism.editor-model.part-source.class", internal(PartSource.class)));
        selectors.add(method("cubism.editor-model.part-source.id", ParamSource.class, "id", desc(Id.class)));
        selectors.add(
                method("cubism.editor-model.part-source.parent", PartSource.class, "parent", desc(PartSource.class)));
        selectors.add(method(
                "cubism.editor-model.part-source.handler", ParamSource.class, "handler", desc(ParamHandler.class)));
        selectors.add(
                StaticSelector.classSelector("cubism.editor-model.part-handler.class", internal(ParamHandler.class)));
        selectors.add(method(
                "cubism.editor-model.part-handler.create-undo-for-all-edit",
                ParamHandler.class,
                "undo",
                "(Ljava/lang/String;)" + type(Undo.class)));
        selectors.add(StaticSelector.classSelector("cubism.editor-model.part-id.class", internal(Id.class)));
        selectors.add(method(
                "cubism.editor-model.part-source.set-id", PartSource.class, "setId", "(" + type(Id.class) + ")V"));
        selectors.add(method(
                "cubism.editor-model.part-source.clip-guid-list",
                PartSource.class,
                "getClipGuidList",
                "()Ljava/util/List;"));
        selectors.add(method(
                "cubism.editor-model.part-source.alpha-composition",
                PartSource.class,
                "getAlphaComposition",
                desc(AlphaMode.class)));
        selectors.add(method(
                "cubism.editor-model.part-source.set-alpha-composition",
                PartSource.class,
                "setAlphaComposition",
                "(" + type(AlphaMode.class) + ")V"));
        selectors.add(StaticSelector.constructor(
                "cubism.editor-model.part-id.create",
                internal(Id.class),
                "(Ljava/lang/String;)V",
                StaticSelector.ACCESS_PUBLIC));
        selectors.add(method("cubism.editor-model.part-id.value", Id.class, "value", "()Ljava/lang/String;"));
        selectors.add(
                StaticSelector.classSelector("cubism.editor-model.alpha-composition.class", internal(AlphaMode.class)));
        selectors.add(field("cubism.editor-model.alpha-composition.over", AlphaMode.class, "OVER"));
        selectors.add(field("cubism.editor-model.alpha-composition.atop", AlphaMode.class, "ATOP"));
        selectors.add(field("cubism.editor-model.alpha-composition.out", AlphaMode.class, "OUT"));
        selectors.add(field("cubism.editor-model.alpha-composition.conjoint", AlphaMode.class, "CONJOINT"));
        selectors.add(field("cubism.editor-model.alpha-composition.disjoint", AlphaMode.class, "DISJOINT"));
        selectors.add(StaticSelector.classSelector(
                "cubism.editor-model.art-mesh-source.class", internal(ArtMeshSource.class)));
        selectors.add(method(
                "cubism.editor-model.art-mesh-source.guid", ArtMeshSource.class, "guid", "()Ljava/lang/Object;"));
        selectors.add(StaticSelector.classSelector("cubism.editor-model.art-mesh.class", internal(HostArtMesh.class)));
        selectors.add(StaticSelector.classSelector(
                "cubism.editor-model.deformer-source.class", internal(DeformerSource.class)));
        selectors.add(StaticSelector.classSelector("cubism.editor-model.warp.class", internal(HostDeformer.class)));
        selectors.add(
                StaticSelector.classSelector("cubism.editor-model.warp-source.class", internal(DeformerSource.class)));
        selectors.add(StaticSelector.classSelector("cubism.editor-model.rotation.class", internal(HostDeformer.class)));
        selectors.add(StaticSelector.classSelector(
                "cubism.editor-model.rotation-source.class", internal(DeformerSource.class)));
        selectors.add(method(
                "cubism.editor-model.deformer-source.set-local-name",
                ParamSource.class,
                "setLocalName",
                "(Ljava/lang/String;)V"));
        selectors.add(method(
                "cubism.editor-model.deformer-source.set-id",
                DeformerSource.class,
                "setId",
                "(" + type(Id.class) + ")V"));
        selectors.add(method(
                "cubism.editor-model.deformer-source.guid", DeformerSource.class, "getGuid", desc(DeformerGuid.class)));
        selectors.add(StaticSelector.constructor(
                "cubism.editor-model.deformer-id.create",
                internal(Id.class),
                "(Ljava/lang/String;)V",
                StaticSelector.ACCESS_PUBLIC));
        selectors.add(method(
                "cubism.editor-model.deformer.source", HostDeformer.class, "source", desc(DeformerSource.class)));
        selectors.add(method(
                "cubism.editor-model.deformer.current-keyform",
                HostDeformer.class,
                "currentForm",
                desc(DeformerForm.class)));
        selectors.add(method(
                "cubism.editor-model.deformer-form.multiply-color",
                DeformerForm.class,
                "getMultiplyColor",
                desc(FloatColor.class)));
        selectors.add(method(
                "cubism.editor-model.deformer-form.screen-color",
                DeformerForm.class,
                "getScreenColor",
                desc(FloatColor.class)));
        selectors.addAll(EditorSelectorCatalog.floatColorSelectors(FloatColor.class));
        selectors.add(method(
                "cubism.editor-model.parameter-controllable-source.id", ParamSource.class, "id", desc(Id.class)));
        selectors.add(method(
                "cubism.editor-model.parameter-controllable-source.local-name",
                ParamSource.class,
                "getLocalName",
                "()Ljava/lang/String;"));
        selectors.add(method(
                "cubism.editor-model.parameter-controllable-source.handler",
                ParamSource.class,
                "handler",
                desc(ParamHandler.class)));
        selectors.add(method(
                "cubism.editor-model.parameter-controllable-source.target-deformer-source",
                DeformerSource.class,
                "getTargetDeformerSource",
                desc(DeformerSource.class)));
        selectors.add(StaticSelector.classSelector(
                "cubism.editor-model.parameter-controllable-handler.class", internal(ParamHandler.class)));
        selectors.add(method(
                "cubism.editor-model.parameter-controllable-handler.create-undo-for-all-edit",
                ParamHandler.class,
                "undo",
                "(Ljava/lang/String;)" + type(Undo.class)));
        selectors.add(method(
                "cubism.editor-model.parameter-controllable-handler.change-target-deformer",
                ParamHandler.class,
                "changeTargetDeformer",
                "(" + type(Model.class) + type(Id.class) + ")" + type(Undo.class)));
        // Match the reviewed native overload: GUID + boolean belongs to the GUID alias.
        selectors.add(method(
                "cubism.editor-model.parameter-controllable-handler.change-target-deformer-guid",
                ParamHandler.class,
                "changeTargetDeformer",
                "(" + type(Model.class) + type(DeformerGuid.class) + "Z)" + type(Undo.class)));
        selectors.add(StaticSelector.field(
                "cubism.editor-model.deformer-guid.companion",
                internal(DeformerGuid.class),
                "Companion",
                "L" + internal(DeformerGuidCompanion.class) + ";",
                StaticSelector.ACCESS_PUBLIC | StaticSelector.ACCESS_STATIC));
        selectors.add(method(
                "cubism.editor-model.deformer-guid.root", DeformerGuidCompanion.class, "a", desc(DeformerGuid.class)));
        selectors.add(
                StaticSelector.classSelector("cubism.editor-model.glue-source.class", internal(GlueSource.class)));
        selectors.add(method(
                "cubism.editor-model.glue-source.set-local-name",
                ParamSource.class,
                "setLocalName",
                "(Ljava/lang/String;)V"));
        selectors.add(method(
                "cubism.editor-model.glue-source.local-name",
                ParamSource.class,
                "getLocalName",
                "()Ljava/lang/String;"));
        selectors.add(method(
                "cubism.editor-model.glue-source.set-id", GlueSource.class, "setId", "(" + type(Id.class) + ")V"));
        selectors.add(method(
                "cubism.editor-model.glue-source.target-art-mesh-a",
                GlueSource.class,
                "targetArtMeshA",
                desc(ArtMeshSource.class)));
        selectors.add(method(
                "cubism.editor-model.glue-source.target-art-mesh-b",
                GlueSource.class,
                "targetArtMeshB",
                desc(ArtMeshSource.class)));
        selectors.add(method(
                "cubism.editor-model.glue-source.set-target-art-mesh-a",
                GlueSource.class,
                "setTargetArtMeshA_guid",
                "(Ljava/lang/Object;)V"));
        selectors.add(method(
                "cubism.editor-model.glue-source.set-target-art-mesh-b",
                GlueSource.class,
                "setTargetArtMeshB_guid",
                "(Ljava/lang/Object;)V"));
        selectors.add(StaticSelector.constructor(
                "cubism.editor-model.glue-id.create",
                internal(Id.class),
                "(Ljava/lang/String;)V",
                StaticSelector.ACCESS_PUBLIC));
        selectors.add(method(
                "cubism.editor-model.glue.current-keyform", HostGlue.class, "getCurrentKeyform", desc(GlueForm.class)));
        selectors.add(StaticSelector.classSelector("cubism.editor-model.glue-form.class", internal(GlueForm.class)));
        selectors.add(method("cubism.editor-model.glue-form.intensity", GlueForm.class, "intensity", "()F"));
        selectors.add(method("cubism.editor-model.glue-form.set-intensity", GlueForm.class, "setIntensity", "(F)V"));
        selectors.add(method(
                "cubism.editor-model.complete-pack.update-part-palette", CompletePack.class, "updateParts", "(Z)V"));
        selectors.add(method(
                "cubism.editor-model.complete-pack.update-deformer-palette",
                CompletePack.class,
                "updateDeformers",
                "(Z)V"));
        selectors.add(
                method("cubism.editor-model.complete-pack.repaint-canvas", CompletePack.class, "repaint", "(Z)V"));
        selectors.add(method(
                "cubism.editor-model.model-source.all-art-meshes",
                ModelSource.class,
                "allArtMeshes",
                "()Ljava/util/List;"));
        selectors.add(method(
                "cubism.editor-model.model-source.all-deformers",
                ModelSource.class,
                "allDeformers",
                "()Ljava/util/List;"));
        selectors.add(method(
                "cubism.editor-model.model-source.all-glues", ModelSource.class, "allGlues", "()Ljava/util/List;"));

        for (String readAlias : new String[] {
            "cubism.editor-model.model.parameter-set",
            "cubism.editor-model.parameter-set.parameters",
            "cubism.editor-model.parameter.class",
            "cubism.editor-model.parameter.id",
            "cubism.editor-model.parameter-controllable-source.visible",
            "cubism.editor-model.parameter-controllable-source.locked",
            "cubism.editor-model.parameter-controllable-source.visible-in-hierarchy",
            "cubism.editor-model.parameter-controllable-source.locked-in-hierarchy",
            "cubism.editor-model.art-mesh.current-keyform",
            "cubism.editor-model.drawable-form.opacity",
            "cubism.editor-model.drawable-form.draw-order",
            "cubism.editor-model.art-mesh-source.clip-guid-list",
            "cubism.editor-model.art-mesh-form.positions",
            "cubism.editor-model.art-mesh-source.positions",
            "cubism.editor-model.art-mesh-source.uvs",
            "cubism.editor-model.art-mesh-source.indices",
            "cubism.editor-model.art-mesh-source.culling",
            "cubism.editor-model.art-mesh-source.user-data",
            "cubism.editor-model.art-mesh-source.inverted-mask",
            "cubism.editor-model.deformer-form.opacity",
            "cubism.editor-model.warp-source.row",
            "cubism.editor-model.warp-source.col",
            "cubism.editor-model.warp-source.quad-transform",
            "cubism.editor-model.warp-form.positions",
            "cubism.editor-model.rotation-source.base-angle",
            "cubism.editor-model.rotation-form.angle",
            "cubism.editor-model.rotation-form.origin-x",
            "cubism.editor-model.rotation-form.origin-y",
            "cubism.editor-model.rotation-form.scale",
            "cubism.editor-model.rotation-form.reflect-x",
            "cubism.editor-model.rotation-form.reflect-y"
        }) {
            selectors.add(StaticSelector.method(
                    readAlias, internal(ParamSource.class), "unusedReadAlias", "()V", StaticSelector.ACCESS_PUBLIC));
        }

        final java.util.Set<String> capabilities = new java.util.HashSet<>(java.util.Set.of(
                "cubism.editor-model.read",
                EditorPartOpacitySelectorContract.CAPABILITY_ID,
                EditorPartTreeSelectorContract.CAPABILITY_ID,
                EditorObjectReadSelectorContract.CAPABILITY_ID,
                EditorPartInspectorSelectorContract.CAPABILITY_ID,
                EditorDeformerInspectorSelectorContract.CAPABILITY_ID,
                EditorGlueInspectorSelectorContract.CAPABILITY_ID,
                EditorHistoryReadSelectorContract.CAPABILITY_ID,
                // Ambient envelope admission is gated on the verified group-undo row of the
                // edit-session begin capability (CoordinatorAuthoringWriter).
                dev.turboism.mapping.verification.selector.EditorEditSessionSelectorContract.EDIT_BEGIN_CAPABILITY_ID));
        if (cubism52) {
            capabilities.remove(EditorPartInspectorSelectorContract.CAPABILITY_ID);
            capabilities.add(EditorPartInspectorIdWriteSelectorContract.CAPABILITY_ID);
            // The 5.2 host record has no Part mask/alpha evidence; drop those
            // aliases so the fixture record mirrors the reviewed 5.2 record.
            final java.util.Set<String> excluded = java.util.Set.of(
                    "cubism.editor-model.part.current-keyform",
                    "cubism.editor-model.part-source.clip-guid-list",
                    "cubism.editor-model.part-source.alpha-composition",
                    "cubism.editor-model.part-source.set-alpha-composition",
                    "cubism.editor-model.alpha-composition.class",
                    "cubism.editor-model.alpha-composition.over",
                    "cubism.editor-model.alpha-composition.atop",
                    "cubism.editor-model.alpha-composition.out",
                    "cubism.editor-model.alpha-composition.conjoint",
                    "cubism.editor-model.alpha-composition.disjoint");
            selectors.removeIf(selector -> excluded.contains(selector.alias()));
        }
        return TestVerifiedResolvers.create(
                version, "adapter.editor-model.readwrite", capabilities, selectors, Fixture.class.getClassLoader());
    }

    private static StaticSelector field(final String alias, final Class<?> owner, final String name) {
        return StaticSelector.field(
                alias,
                internal(owner),
                name,
                "L" + internal(owner) + ";",
                StaticSelector.ACCESS_PUBLIC | StaticSelector.ACCESS_STATIC);
    }

    public static final class Host {
        private static final Host INSTANCE = new Host();
        static Document document;

        public static Host instance() {
            return INSTANCE;
        }

        public Document currentDocument() {
            return document;
        }

        public CompletePack completePack() {
            return document.pack;
        }
    }

    public static final class Document {
        final ModelSource source;
        final UndoManager undoManager = new UndoManager();
        final EditMode editMode = new EditMode(undoManager);
        final CompletePack pack = new CompletePack();
        boolean dirty;

        Document(final ModelSource source) {
            this.source = source;
        }

        public ModelSource modelSource() {
            return source;
        }

        public EditMode editMode() {
            return editMode;
        }

        public UndoManager undoManager() {
            return undoManager;
        }

        public void markDirty() {
            dirty = true;
        }
    }

    public static final class ModelSource {
        final Id guid = new Id("model-a");
        final List<ParamSource> all = new ArrayList<>();
        Model model;
        int updateCount;
        int targetVersionNo = 5_030_000;

        public Id guid() {
            return guid;
        }

        public Model currentInstance() {
            return model;
        }

        public List<PartSource> parts() {
            return all.stream()
                    .filter(s -> s instanceof PartSource)
                    .map(s -> (PartSource) s)
                    .toList();
        }

        public List<ArtMeshSource> allArtMeshes() {
            return all.stream()
                    .filter(s -> s instanceof ArtMeshSource)
                    .map(s -> (ArtMeshSource) s)
                    .toList();
        }

        public List<DeformerSource> allDeformers() {
            return all.stream()
                    .filter(s -> s instanceof DeformerSource)
                    .map(s -> (DeformerSource) s)
                    .toList();
        }

        public List<GlueSource> allGlues() {
            return all.stream()
                    .filter(s -> s instanceof GlueSource)
                    .map(s -> (GlueSource) s)
                    .toList();
        }

        public void updateInstances() {
            updateCount++;
            if (model.indexedGlues != null) model.freezeGlueIndex();
        }

        public static void verify$default(
                final ModelSource source,
                final boolean fix,
                final Object unused,
                final int mask,
                final Object unused2) {
            Fixture.current.verifyCount++;
        }

        public TargetVersion getTargetVersion() {
            return new TargetVersion(targetVersionNo);
        }
    }

    public static final class TargetVersion {
        final int number;

        TargetVersion(final int number) {
            this.number = number;
        }

        public int a() {
            return number;
        }
    }

    public static final class Model {
        final List<HostPart> parts = new ArrayList<>();
        final List<HostArtMesh> artMeshes = new ArrayList<>();
        final List<HostDeformer> deformers = new ArrayList<>();
        final List<HostGlue> glues = new ArrayList<>();
        java.util.Map<String, HostGlue> indexedGlues;

        void freezeGlueIndex() {
            indexedGlues = new java.util.LinkedHashMap<>();
            for (HostGlue glue : glues) indexedGlues.put(glue.source().id().value(), glue);
        }

        public List<HostPart> parts() {
            return parts;
        }

        public List<HostArtMesh> allArtMeshes() {
            return artMeshes;
        }

        public List<HostDeformer> allDeformers() {
            return deformers;
        }

        public Object getObject(final Id id) {
            if (indexedGlues != null) return indexedGlues.get(id.value());
            return glues.stream()
                    .filter(g -> g.source().id().value().equals(id.value()))
                    .findFirst()
                    .orElse(null);
        }
    }

    public static class ParamSource {
        final Id id;
        final ParamHandler handler = new ParamHandler();
        String localName;

        ParamSource(final String id) {
            this.id = new Id(id);
            handler.owner = this;
        }

        public Id id() {
            return id;
        }

        public ParamHandler handler() {
            return handler;
        }

        public void setLocalName(final String name) {
            localName = name;
        }

        public String getLocalName() {
            return localName;
        }
    }

    public static final class PartSource extends ParamSource {
        final List<Object> clipGuids = new ArrayList<>();
        AlphaMode alphaComposition = AlphaMode.OVER;
        HostPart part;

        PartSource(final String id) {
            super(id);
        }

        public void setId(final Id newId) {
            id.value = newId.value;
        }

        public PartSource parent() {
            return null;
        }

        public List<Object> getClipGuidList() {
            return clipGuids;
        }

        public AlphaMode getAlphaComposition() {
            return alphaComposition;
        }

        public void setAlphaComposition(final AlphaMode mode) {
            alphaComposition = mode;
        }
    }

    public static final class DeformerSource extends ParamSource {
        final DeformerGuid guid = new DeformerGuid();
        DeformerSource targetDeformer;
        Object targetGuid;

        DeformerSource(final String id) {
            super(id);
        }

        public void setId(final Id newId) {
            id.value = newId.value;
        }

        public DeformerGuid getGuid() {
            return guid;
        }

        public DeformerSource getTargetDeformerSource() {
            return targetDeformer;
        }
    }

    public static final class ArtMeshSource extends ParamSource {
        final Object guid = new Object();

        ArtMeshSource(final String id) {
            super(id);
        }

        public Object guid() {
            return guid;
        }
    }

    public static final class GlueSource extends ParamSource {
        Object targetAGuid;
        Object targetBGuid;
        ArtMeshSource targetA;
        ArtMeshSource targetB;

        GlueSource(final String id, final ArtMeshSource targetA, final ArtMeshSource targetB) {
            super(id);
            this.targetA = targetA;
            this.targetB = targetB;
            targetAGuid = targetA.guid;
            targetBGuid = targetB.guid;
        }

        public void setId(final Id newId) {
            id.value = newId.value;
        }

        public ArtMeshSource targetArtMeshA() {
            return targetA;
        }

        public ArtMeshSource targetArtMeshB() {
            return targetB;
        }

        public void setTargetArtMeshA_guid(final Object guid) {
            targetAGuid = guid;
            targetA = Fixture.current.artMeshSource(guid);
        }

        public void setTargetArtMeshB_guid(final Object guid) {
            targetBGuid = guid;
            targetB = Fixture.current.artMeshSource(guid);
        }
    }

    public static final class ParamHandler {
        int changeCount;
        ParamSource owner;

        public Undo undo(final String name) {
            final Undo undo = new Undo();
            final ParamSource source = owner;
            if (source != null) {
                final String idValue = source.id.value();
                final String nameSnapshot = source.localName;
                if (source instanceof PartSource partSource) {
                    final AlphaMode alpha = partSource.alphaComposition;
                    final List<Object> clips = List.copyOf(partSource.clipGuids);
                    final PartForm form = partSource.part != null ? partSource.part.form : null;
                    final float opacity = form != null ? form.opacity : 0.0F;
                    undo.undoAction = () -> {
                        source.id.value = idValue;
                        source.localName = nameSnapshot;
                        partSource.alphaComposition = alpha;
                        partSource.clipGuids.clear();
                        partSource.clipGuids.addAll(clips);
                        if (form != null) form.opacity = opacity;
                    };
                } else {
                    undo.undoAction = () -> {
                        source.id.value = idValue;
                        source.localName = nameSnapshot;
                    };
                }
            }
            return undo;
        }

        public Undo changeTargetDeformer(final Model model, final Id id) {
            throw new AssertionError("GUID target writes must not use the ID overload");
        }

        public Undo changeTargetDeformer(final Model model, final DeformerGuid guid, final boolean withUndo) {
            changeCount++;
            final DeformerSource source = Fixture.current.warp.source;
            final Object before = source.targetGuid;
            final DeformerSource beforeTarget = source.targetDeformer;
            final Undo undo = new Undo();
            undo.undoAction = () -> {
                source.targetGuid = before;
                source.targetDeformer = beforeTarget;
            };
            source.targetGuid = guid;
            source.targetDeformer = guid == DeformerGuid.ROOT
                    ? null
                    : (guid == Fixture.current.warp2.source.guid ? Fixture.current.warp2.source : null);
            return undo;
        }
    }

    public static final class HostPart {
        final Id id;
        final PartSource source;
        final PartForm form = new PartForm();

        HostPart(final String id, final PartSource source) {
            this.id = new Id(id);
            this.source = source;
            source.part = this;
        }

        public Id id() {
            return id;
        }

        public PartSource source() {
            return source;
        }

        public PartForm currentForm() {
            return form;
        }
    }

    public static final class PartForm {
        float opacity = 1.0F;

        public float opacity() {
            return opacity;
        }

        public void setOpacity(final float value) {
            opacity = value;
        }
    }

    public static final class HostDeformer {
        final Id id;
        final DeformerSource source;
        final DeformerForm form = new DeformerForm();

        HostDeformer(final String id, final DeformerSource source) {
            this.id = new Id(id);
            this.source = source;
        }

        public Id id() {
            return id;
        }

        public DeformerSource source() {
            return source;
        }

        public DeformerForm currentForm() {
            return form;
        }
    }

    public static final class DeformerForm {
        final FloatColor multiply = new FloatColor();
        final FloatColor screen = new FloatColor();
        float opacity = 1.0F;

        public FloatColor getMultiplyColor() {
            return multiply;
        }

        public FloatColor getScreenColor() {
            return screen;
        }

        public float opacity() {
            return opacity;
        }

        public void setOpacity(final float value) {
            opacity = value;
        }
    }

    public static final class FloatColor {
        float r;
        float g;
        float b;
        float a = 1.0F;

        public float getR() {
            return r;
        }

        public float getG() {
            return g;
        }

        public float getB() {
            return b;
        }

        public float getA() {
            return a;
        }

        public void setR(final float v) {
            r = v;
        }

        public void setG(final float v) {
            g = v;
        }

        public void setB(final float v) {
            b = v;
        }

        public void setA(final float v) {
            a = v;
        }
    }

    public static final class DeformerGuid {
        public static final DeformerGuid ROOT = new DeformerGuid();
        public static final DeformerGuidCompanion Companion = new DeformerGuidCompanion();
    }

    public static final class DeformerGuidCompanion {
        public DeformerGuid a() {
            return DeformerGuid.ROOT;
        }
    }

    public static final class HostGlue {
        final Id id;
        final GlueSource source;
        final GlueForm form = new GlueForm();

        HostGlue(final String id, final GlueSource source) {
            this.id = new Id(id);
            this.source = source;
        }

        public Id id() {
            return id;
        }

        public GlueSource source() {
            return source;
        }

        public GlueForm getCurrentKeyform() {
            return form;
        }
    }

    public static final class GlueForm {
        float intensity = 0.5F;

        public float intensity() {
            return intensity;
        }

        public void setIntensity(final float value) {
            intensity = value;
        }
    }

    public static final class HostArtMesh {
        final Id id;
        final ArtMeshSource source;

        HostArtMesh(final String id, final ArtMeshSource source) {
            this.id = new Id(id);
            this.source = source;
        }

        public Id id() {
            return id;
        }

        public ArtMeshSource source() {
            return source;
        }
    }

    public static final class AlphaMode {
        public static final AlphaMode OVER = new AlphaMode();
        public static final AlphaMode ATOP = new AlphaMode();
        public static final AlphaMode OUT = new AlphaMode();
        public static final AlphaMode CONJOINT = new AlphaMode();
        public static final AlphaMode DISJOINT = new AlphaMode();
    }

    public static final class Id {
        String value;

        public Id(final String value) {
            this.value = value;
        }

        public String value() {
            return value;
        }
    }

    public static class Undo extends UndoEntry {
        // Emulates create-undo-for-all-edit: the undo factory snapshots owner state and
        // groupUndo replays it. Sites whose fake undo cannot restore leave this no-op.
        Runnable undoAction = () -> {};

        Undo() {
            super("");
        }

        Undo(final String name) {
            super(name);
        }

        public boolean addListener(final Listener listener) {
            return true;
        }

        void undo() {
            undoAction.run();
        }
    }

    public static final class GroupUndo extends Undo {
        final EditMode mode;
        final List<Undo> admitted = new ArrayList<>();
        int undoAddCount;
        int groupUndoCount;

        GroupUndo(final EditMode mode, final String label) {
            super(label);
            this.mode = mode;
        }

        public boolean add(final Undo undo, final boolean redoable) {
            undoAddCount++;
            admitted.add(undo);
            return true;
        }
        // cubism.editor-model.undo.group-undo: rewinds every admitted undo in place while the
        // edit bracket stays open, exactly like the verified session recovery path.
        public void groupUndo() {
            groupUndoCount++;
            mode.order.add("group-undo");
            for (int index = admitted.size() - 1; index >= 0; index--) {
                admitted.get(index).undo();
            }
        }
    }

    public interface Listener {
        void onUndoRedo();
    }

    public static final class EditMode {
        final UndoManager manager;
        final List<String> edits = new ArrayList<>();
        final List<GroupUndo> groups = new ArrayList<>();
        final List<String> order = new ArrayList<>();
        GroupUndo current;
        boolean aborted;

        EditMode(final UndoManager manager) {
            this.manager = manager;
        }

        public GroupUndo begin(final String action) {
            edits.add(action);
            final GroupUndo group = new GroupUndo(this, action);
            groups.add(group);
            current = group;
            return group;
        }

        public void end(final boolean aborted, final Object unused) {
            this.aborted = aborted;
            order.add("end:" + aborted);
            if (!aborted && current != null) manager.commit(current);
            current = null;
        }
    }

    public static final class UndoManager {
        final List<UndoEntry> entries = new ArrayList<>();
        int position;

        public List<UndoEntry> entries() {
            return entries;
        }

        public int position() {
            return position;
        }

        public boolean canUndo() {
            return position > 0;
        }

        public boolean canRedo() {
            return position < entries.size();
        }

        void commit(final UndoEntry entry) {
            while (entries.size() > position) entries.remove(entries.size() - 1);
            entries.add(entry);
            position = entries.size();
        }
    }

    public static class UndoEntry {
        private final String presentationName;

        UndoEntry(final String presentationName) {
            this.presentationName = presentationName;
        }

        public String presentationName() {
            return presentationName;
        }

        public boolean significant() {
            return true;
        }
    }

    public static final class CompletePack {
        int partRefreshCount;
        int deformerRefreshCount;
        int repaintCount;

        public void updateParts(final boolean value) {
            partRefreshCount++;
        }

        public void updateDeformers(final boolean value) {
            deformerRefreshCount++;
        }

        public void repaint(final boolean value) {
            repaintCount++;
        }
    }

    static final class Fixture {
        static Fixture current;
        final ModelSource source = new ModelSource();
        final Model model = new Model();
        final Document document = new Document(source);
        final EditMode editMode = document.editMode;
        final CompletePack pack = document.pack;
        int verifyCount;

        final ArtMeshSource artA = new ArtMeshSource("ArtA");
        final ArtMeshSource artB = new ArtMeshSource("ArtB");
        final PartSource partClipSource = new PartSource("PartClip");
        final HostPart partClip = new HostPart("PartClip", partClipSource);
        final DeformerSource warpSource = new DeformerSource("Warp1");
        final DeformerSource warp2Source = new DeformerSource("Warp2");
        final DeformerSource rotationSource = new DeformerSource("Rotation1");
        final HostDeformer warp = new HostDeformer("Warp1", warpSource);
        final HostDeformer warp2 = new HostDeformer("Warp2", warp2Source);
        final HostDeformer rotation = new HostDeformer("Rotation1", rotationSource);
        final GlueSource glueSource = new GlueSource("Glue1", artA, artB);
        final HostGlue glue = new HostGlue("Glue1", glueSource);

        Fixture() {
            current = this;
            source.model = model;
            source.all.add(partClipSource);
            source.all.add(artA);
            source.all.add(artB);
            source.all.add(warpSource);
            source.all.add(warp2Source);
            source.all.add(rotationSource);
            source.all.add(glueSource);
            model.parts.add(partClip);
            model.artMeshes.add(new HostArtMesh("ArtA", artA));
            model.artMeshes.add(new HostArtMesh("ArtB", artB));
            model.deformers.add(warp);
            model.deformers.add(warp2);
            model.deformers.add(rotation);
            model.glues.add(glue);
            // hierarchy: Warp1 -> Warp2 (parent); Rotation1 is Warp1's ancestor target
            warpSource.targetDeformer = warp2Source;
            rotationSource.targetDeformer = warpSource;
        }

        ArtMeshSource artMeshSource(final Object guid) {
            if (artA.guid == guid) return artA;
            if (artB.guid == guid) return artB;
            throw new IllegalArgumentException("Unknown ArtMesh guid");
        }
    }
}
