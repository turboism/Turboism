package dev.turboism.adapter.cubism.shapecopypaste;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.mapping.verification.ShapeCopyPasteVerificationManifest;
import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.contract.StaticSelector;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.shapecopypaste.ShapeCopyPasteService.MirrorAxis;
import dev.turboism.sdk.cubism.shapecopypaste.ShapeCopyPasteService.PasteBlendSettingsSnapshot;
import dev.turboism.sdk.cubism.shapecopypaste.ShapeCopyPasteService.ShapeBlendPasteRequest;
import dev.turboism.sdk.cubism.shapecopypaste.ShapeCopyPasteService.ShapeConstraintPasteRequest;
import dev.turboism.sdk.cubism.shapecopypaste.ShapeCopyPasteService.ShapeCopyPasteResult;
import dev.turboism.sdk.cubism.shapecopypaste.ShapeCopyPasteService.ShapeCopySnapshot;
import dev.turboism.sdk.cubism.shapecopypaste.ShapeCopyPasteService.ShapeMappedPastePair;
import dev.turboism.sdk.cubism.shapecopypaste.ShapeCopyPasteService.ShapeMappedPasteRequest;
import dev.turboism.sdk.cubism.shapecopypaste.ShapeCopyPasteService.ShapeMirrorPasteConfig;
import dev.turboism.sdk.cubism.shapecopypaste.ShapeCopyPasteService.ShapePasteAttributeFilter;
import dev.turboism.sdk.cubism.shapecopypaste.ShapeCopyPasteService.Status;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;

final class VerifiedShapeCopyPasteHostBridgeTest {

    private static final int PUBLIC = Modifier.PUBLIC;
    private static final int PUBLIC_STATIC = Modifier.PUBLIC | Modifier.STATIC;

    private static final VerifiedShapeCopyPasteService.UiRunner DIRECT_RUNNER =
            new VerifiedShapeCopyPasteService.UiRunner() {
                @Override
                public <T> T run(final String label, final java.util.function.Supplier<T> work) {
                    return work.get();
                }
            };

    @Test
    void copyShapesExtractsRealVertexAndPointWeightCountsAndEnforcesTopologyMismatch() {
        final FakeHost host = new FakeHost();
        host.objects.put(
                "meshA", new FakeArtMesh("guid-A", List.of("v1", "v2", "v3", "v4"), new float[] {1f, 0.5f, 0.25f}));
        host.objects.put("meshB", new FakeArtMesh("guid-B", List.of("v1", "v2"), new float[] {1f}));
        final VerifiedShapeCopyPasteService service = host.service("5.3.05");

        final ShapeCopySnapshot snapshot = service.copyShapes(List.of("meshA"));

        assertEquals(1, snapshot.entries().size());
        assertEquals(4, snapshot.entries().get(0).vertexCount());
        assertEquals(3, snapshot.entries().get(0).pointWeightCount());

        final ShapeCopyPasteResult mismatched =
                service.blendPaste(new ShapeBlendPasteRequest(snapshot.sessionId(), List.of("meshB"), 0.5f, false));
        assertEquals(Status.TYPE_MISMATCH, mismatched.status());
        assertEquals(0, host.undoGroupCount);
    }

    @Test
    void v50BlendPastePassesClonedBaseFormsMatchingTargetCountAndRegistersKeyformUndo() {
        final FakeHost host = new FakeHost();
        final FakeArtMesh src = new FakeArtMesh("guid-src", List.of("s1", "s2"), new float[] {1f, 0.5f});
        final FakeArtMesh dst1 = new FakeArtMesh("guid-dst1", List.of("d1a", "d1b"), new float[] {0.2f, 0.3f});
        final FakeArtMesh dst2 = new FakeArtMesh("guid-dst2", List.of("d2a", "d2b"), new float[] {0.4f, 0.6f});
        host.objects.put("src", src);
        host.objects.put("dst1", dst1);
        host.objects.put("dst2", dst2);
        final VerifiedShapeCopyPasteService service = host.serviceV50("5.1.03");

        final ShapeCopySnapshot snapshot = service.copyShapes(List.of("src"));
        final ShapeCopyPasteResult result = service.blendPaste(
                new ShapeBlendPasteRequest(snapshot.sessionId(), List.of("dst1", "dst2"), 0.75f, false));

        assertEquals(Status.EXECUTED, result.status());
        assertEquals(1, host.undoGroupCount);
        assertFalse(host.rolledBack);
        assertEquals(1, FakeCopyUtil.instance.v50Calls);
        assertEquals(2, FakeCopyUtil.instance.lastV50BaseForms.size());
        assertNotNull(FakeCopyUtil.instance.lastV50BaseForms.get(0));
        assertNotNull(FakeCopyUtil.instance.lastV50BaseForms.get(1));
        assertNotSame(dst1.interpolatedForm, FakeCopyUtil.instance.lastV50BaseForms.get(0));
        assertNotSame(dst2.interpolatedForm, FakeCopyUtil.instance.lastV50BaseForms.get(1));
        assertEquals(dst1.interpolatedForm.points, FakeCopyUtil.instance.lastV50BaseForms.get(0).points);
        assertEquals(dst2.interpolatedForm.points, FakeCopyUtil.instance.lastV50BaseForms.get(1).points);
        assertEquals(2, host.lastCommittedUndoGroup.undoables.size());
        assertTrue(dst1.mutated);
        assertTrue(dst2.mutated);

        // Undo must restore both mutated targets.
        host.lastCommittedUndoGroup.undoAll();
        assertFalse(dst1.mutated);
        assertFalse(dst2.mutated);
    }

    @Test
    void v52AndV53BlendPasteBuildsCacheEntriesWithOverwriteSemanticsAndRegistersKeyformUndo() {
        for (final boolean overwrite : new boolean[] {true, false}) {
            final FakeHost host = new FakeHost();
            final FakeArtMesh src = new FakeArtMesh("guid-src", List.of("s1", "s2"), new float[] {1f, 0.5f});
            final FakeArtMesh dstWithKeyform = new FakeArtMesh("guid-dst1", List.of("d1a", "d1b"), new float[] {0.2f});
            final FakeArtMesh dstWithoutKeyform =
                    new FakeArtMesh("guid-dst2", List.of("d2a", "d2b"), new float[] {0.3f});
            dstWithoutKeyform.currentKeyform = null;
            host.objects.put("src", src);
            host.objects.put("dst1", dstWithKeyform);
            host.objects.put("dst2", dstWithoutKeyform);
            final VerifiedShapeCopyPasteService service = host.service("5.3.05");

            final ShapeCopySnapshot snapshot = service.copyShapes(List.of("src"));
            final ShapeCopyPasteResult result = service.blendPaste(
                    new ShapeBlendPasteRequest(snapshot.sessionId(), List.of("dst1", "dst2"), 0.5f, overwrite));

            assertEquals(Status.EXECUTED, result.status());
            assertEquals(1, FakeCopyUtil.instance.v52Calls);
            assertEquals(overwrite, FakeCopyUtil.instance.lastV52Overwrite);
            assertEquals(0.5f, FakeCopyUtil.instance.lastV52Weight);
            assertEquals(2, FakeCopyUtil.instance.lastV52CacheEntries.size());

            final FakeCacheEntry entry1 = FakeCopyUtil.instance.lastV52CacheEntries.get(0);
            assertEquals("guid-dst1", entry1.guid);
            assertSame(dstWithKeyform.currentKeyform, entry1.currentKeyform);
            assertNotNull(entry1.currentKeyformClone);
            assertNotSame(dstWithKeyform.currentKeyform, entry1.currentKeyformClone);
            assertNotNull(entry1.interpolatedFormClone);
            assertNotSame(dstWithKeyform.interpolatedForm, entry1.interpolatedFormClone);

            final FakeCacheEntry entry2 = FakeCopyUtil.instance.lastV52CacheEntries.get(1);
            assertEquals("guid-dst2", entry2.guid);
            assertNull(entry2.currentKeyform);
            assertNull(entry2.currentKeyformClone);
            assertNotNull(entry2.interpolatedFormClone);
            assertNotSame(dstWithoutKeyform.interpolatedForm, entry2.interpolatedFormClone);

            assertEquals(2, host.lastCommittedUndoGroup.undoables.size());
            assertEquals(overwrite, dstWithKeyform.keyformOverwritten);
        }
    }

    @Test
    void v52MappedPasteBuildsCacheEntriesAndRegistersKeyformUndo() {
        final FakeHost host = new FakeHost();
        final FakeArtMesh srcA = new FakeArtMesh("guid-srcA", List.of("a1", "a2"), new float[] {1f});
        final FakeArtMesh srcB = new FakeArtMesh("guid-srcB", List.of("b1", "b2"), new float[] {0.5f});
        final FakeArtMesh dstA = new FakeArtMesh("guid-dstA", List.of("da1", "da2"), new float[] {0.1f});
        final FakeArtMesh dstB = new FakeArtMesh("guid-dstB", List.of("db1", "db2"), new float[] {0.2f});
        host.objects.put("srcA", srcA);
        host.objects.put("srcB", srcB);
        host.objects.put("dstA", dstA);
        host.objects.put("dstB", dstB);
        final VerifiedShapeCopyPasteService service = host.serviceV52("5.2.03");

        final ShapeCopySnapshot snapshot = service.copyShapes(List.of("srcA", "srcB"));
        final ShapeCopyPasteResult result = service.mappedPaste(new ShapeMappedPasteRequest(
                snapshot.sessionId(),
                List.of(new ShapeMappedPastePair("srcA", "dstA"), new ShapeMappedPastePair("srcB", "dstB")),
                0.8f,
                true));

        assertEquals(Status.EXECUTED, result.status());
        assertEquals(1, FakeCopyUtil.instance.v52Calls);
        assertEquals(2, FakeCopyUtil.instance.lastV52CacheEntries.size());
        assertEquals(2, host.lastCommittedUndoGroup.undoables.size());
        assertTrue(dstA.keyformOverwritten);
        assertTrue(dstB.keyformOverwritten);
    }

    @Test
    void v50SelectiveAndMirroredPasteFailsClosedWithUnsupportedVersionAndZeroUndo() {
        final FakeHost host = new FakeHost();
        host.objects.put("src", new FakeArtMesh("guid-src", List.of("v1", "v2"), new float[] {1f}));
        host.objects.put("dst", new FakeArtMesh("guid-dst", List.of("v1", "v2"), new float[] {1f}));
        final VerifiedShapeCopyPasteService service = host.serviceV50("5.1.03");
        final ShapeCopySnapshot snapshot = service.copyShapes(List.of("src"));

        final ShapePasteAttributeFilter positionsOnly = new ShapePasteAttributeFilter(
                true, false, false, false, false, false, false, false, false, false, false);
        final ShapeCopyPasteResult filtered = service.blendPaste(new ShapeBlendPasteRequest(
                snapshot.sessionId(), List.of("dst"), 0.5f, false, positionsOnly, ShapeMirrorPasteConfig.disabled()));
        assertEquals(Status.UNSUPPORTED_VERSION, filtered.status());
        assertEquals(0, host.undoGroupCount);
        assertEquals(0, FakeCopyUtil.instance.v50Calls);

        final ShapeMirrorPasteConfig mirrorH =
                new ShapeMirrorPasteConfig(true, MirrorAxis.HORIZONTAL, 0.0f, false, false);
        final ShapeCopyPasteResult mirrored = service.blendPaste(new ShapeBlendPasteRequest(
                snapshot.sessionId(), List.of("dst"), 0.5f, false, ShapePasteAttributeFilter.all(), mirrorH));
        assertEquals(Status.UNSUPPORTED_VERSION, mirrored.status());
        assertEquals(0, host.undoGroupCount);
        assertEquals(0, FakeCopyUtil.instance.v50Calls);
    }

    @Test
    void v52SelectiveFilterConstructsTwoArgItemsWithoutMirrorAndSupportsOverwriteAndUndo() {
        final FakeHost host = new FakeHost();
        final FakeArtMesh src = new FakeArtMesh("guid-src", List.of("v1", "v2"), new float[] {1f, 0.5f});
        final FakeArtMesh dst = new FakeArtMesh("guid-dst", List.of("d1", "d2"), new float[] {0.2f});
        host.objects.put("src", src);
        host.objects.put("dst", dst);
        final VerifiedShapeCopyPasteService service = host.serviceV52("5.2.03");
        final ShapeCopySnapshot snapshot = service.copyShapes(List.of("src"));

        final ShapePasteAttributeFilter filter =
                new ShapePasteAttributeFilter(true, false, true, false, false, true, true, true, true, true, true);
        final ShapeCopyPasteResult result = service.blendPaste(new ShapeBlendPasteRequest(
                snapshot.sessionId(), List.of("dst"), 0.6f, true, filter, ShapeMirrorPasteConfig.disabled()));

        assertEquals(Status.EXECUTED, result.status());
        assertEquals(1, host.undoGroupCount);
        assertEquals(0, FakeCopyUtil.instance.v52Calls, "selective paste bypasses applyMap default path");
        assertEquals(1, dst.currentKeyform.interpolateCalls);
        assertEquals(1, dst.currentKeyform.applyBlendingCalls);
        assertEquals(0.6f, dst.currentKeyform.lastBlendWeight, 1e-5f);
        assertEquals(1, FakeCopyData.lastCreated.getFormCalls);
        assertEquals(0, FakeCopyData.lastCreated.getMirroredFormCalls);
        assertEquals(1, FakeCopyData.lastCreated.getWeightsForOptionCalls);
        assertNotNull(dst.currentKeyform.lastOption);
        assertEquals(5, dst.currentKeyform.lastOption.items.size());
        assertFalse(dst.currentKeyform.lastOption.hasMirror());
        assertFalse(dst.currentKeyform.lastOption.item("OPACITY").enabled);
        assertTrue(dst.currentKeyform.lastOption.item("DRAW_ORDER").enabled);
        assertTrue(dst.currentKeyform.lastOption.item("POSITIONS").enabled);
        assertFalse(dst.currentKeyform.lastOption.item("POSITIONS").hasPointPropertyFlag);
        assertEquals(FakeMirrorAxis.NONE, dst.currentKeyform.lastOption.item("POSITIONS").axis);
    }

    @Test
    void v53MirroredPasteConstructsThreeArgItemsCallsMirroredFormAndUpdatesDeformerInstances() {
        final FakeHost host = new FakeHost();
        final FakeWarpDeformer srcWarp = new FakeWarpDeformer("guid-sw", List.of("w1", "w2"), new float[] {1f});
        final FakeWarpDeformer dstWarp = new FakeWarpDeformer("guid-dw", List.of("w1", "w2"), new float[] {1f});
        final FakeRotationDeformer srcRot = new FakeRotationDeformer("guid-sr", List.of(), new float[] {1f});
        final FakeRotationDeformer dstRot = new FakeRotationDeformer("guid-dr", List.of(), new float[] {1f});
        final FakeArtPath srcPath = new FakeArtPath("guid-sp", List.of("p1", "p2"), new float[] {1f});
        final FakeArtPath dstPath = new FakeArtPath("guid-dp", List.of("p1", "p2"), new float[] {1f});
        host.objects.put("srcWarp", srcWarp);
        host.objects.put("dstWarp", dstWarp);
        host.objects.put("srcRot", srcRot);
        host.objects.put("dstRot", dstRot);
        host.objects.put("srcPath", srcPath);
        host.objects.put("dstPath", dstPath);
        final VerifiedShapeCopyPasteService service = host.service("5.3.05");
        final ShapeCopySnapshot snapshot = service.copyShapes(List.of("srcWarp", "srcRot", "srcPath"));

        final ShapePasteAttributeFilter filter =
                new ShapePasteAttributeFilter(true, false, true, true, false, true, false, true, false, true, false);
        final ShapeMirrorPasteConfig mirror =
                new ShapeMirrorPasteConfig(true, MirrorAxis.HORIZONTAL, 15.0f, true, true);
        final ShapeCopyPasteResult result = service.mappedPaste(new ShapeMappedPasteRequest(
                snapshot.sessionId(),
                List.of(
                        new ShapeMappedPastePair("srcPath", "dstPath"),
                        new ShapeMappedPastePair("srcWarp", "dstWarp"),
                        new ShapeMappedPastePair("srcRot", "dstRot")),
                0.85f,
                false,
                filter,
                mirror));

        assertEquals(Status.EXECUTED, result.status());
        assertEquals(1, host.undoGroupCount);
        assertEquals(3, host.lastCommittedUndoGroup.undoables.size());
        // Deformers update model instances; ArtPath does not
        assertEquals(1, dstWarp.source.modelSource.updateCount);
        assertEquals(1, dstRot.source.modelSource.updateCount);
        assertEquals(0, dstPath.source.modelSource.updateCount);

        // WarpDeformer option descriptor
        final FakePasteOption warpOpt = dstWarp.currentKeyform.lastOption;
        assertNotNull(warpOpt);
        assertTrue(warpOpt.hasMirror());
        final FakePasteItem warpPos = warpOpt.item("POSITIONS");
        assertTrue(warpPos.hasPointPropertyFlag);
        assertTrue(warpPos.isPointProperty);
        assertEquals(FakeMirrorAxis.HORIZONTAL, warpPos.axis);
        assertEquals(15.0f, warpPos.axisPosition, 1e-5f);
        assertTrue(warpPos.adjustOrder);

        // RotationDeformer option descriptor
        final FakePasteOption rotOpt = dstRot.currentKeyform.lastOption;
        assertNotNull(rotOpt);
        assertTrue(rotOpt.item("ANGLE").reflectAngle);
        assertFalse(rotOpt.item("SCALE").enabled);
        assertEquals(FakeMirrorAxis.HORIZONTAL, rotOpt.item("ORIGIN").axis);

        // ArtPath option descriptor
        final FakePasteOption pathOpt = dstPath.currentKeyform.lastOption;
        assertNotNull(pathOpt);
        assertEquals(9, pathOpt.items.size());
        assertTrue(pathOpt.item("POINT_WIDTH").enabled);
        assertFalse(pathOpt.item("POINT_COLOR").enabled);
        assertTrue(pathOpt.item("POINT_OPACITY").enabled);
        assertFalse(pathOpt.item("POINT_IS_CORNER").enabled);
    }

    @Test
    void morphTargetCopyDataDisablesNonMorphAttributesOnPasteOption() {
        final FakeHost host = new FakeHost();
        final FakeArtMesh src = new FakeArtMesh("guid-src", List.of("v1"), new float[] {1f});
        final FakeArtMesh dst = new FakeArtMesh("guid-dst", List.of("v1"), new float[] {1f});
        host.objects.put("src", src);
        host.objects.put("dst", dst);
        final VerifiedShapeCopyPasteService service = host.service("5.3.05");
        FakeCopyUtil.nextIsMorphTarget = true;
        try {
            final ShapeCopySnapshot snapshot = service.copyShapes(List.of("src"));
            final ShapeCopyPasteResult res = service.blendPaste(new ShapeBlendPasteRequest(
                    snapshot.sessionId(),
                    List.of("dst"),
                    1.0f,
                    false,
                    new ShapePasteAttributeFilter(true, true, false, true, true, true, true, true, true, true, true),
                    ShapeMirrorPasteConfig.disabled()));
            assertEquals(Status.EXECUTED, res.status());
            assertTrue(dst.currentKeyform.lastOption.nonMorphDisabled);
        } finally {
            FakeCopyUtil.nextIsMorphTarget = false;
        }
    }

    @Test
    void blendPasteFailsClosedBeforeMutationWhenCloneOrUndoIsNull() {
        final FakeHost host = new FakeHost();
        final FakeArtMesh src = new FakeArtMesh("guid-src", List.of("v1"), new float[] {1f});
        final FakeArtMesh dst = new FakeArtMesh("guid-dst", List.of("v1"), new float[] {1f});
        host.objects.put("src", src);
        host.objects.put("dst", dst);
        final VerifiedShapeCopyPasteService service = host.service("5.3.05");
        final ShapeCopySnapshot snapshot = service.copyShapes(List.of("src"));

        FakeCopyableHelper.returnNullOnCopy = true;
        try {
            assertThrows(
                    IllegalStateException.class,
                    () -> service.blendPaste(
                            new ShapeBlendPasteRequest(snapshot.sessionId(), List.of("dst"), 1.0f, true)));
            assertEquals(0, FakeCopyUtil.instance.v52Calls);
            assertTrue(host.rolledBack);
        } finally {
            FakeCopyableHelper.returnNullOnCopy = false;
        }

        host.rolledBack = false;
        dst.handler.returnNullUndo = true;
        assertThrows(
                IllegalStateException.class,
                () -> service.blendPaste(new ShapeBlendPasteRequest(snapshot.sessionId(), List.of("dst"), 1.0f, true)));
        assertEquals(0, FakeCopyUtil.instance.v52Calls);
        assertTrue(host.rolledBack);
    }

    @Test
    void constraintPasteFailsClosedWhenSourceConstraintsIsNullBeforeClearingTarget() {
        final FakeHost host = new FakeHost();
        final FakeArtMesh src = new FakeArtMesh("guid-src", List.of("v1"), new float[] {1f});
        final FakeArtMesh dst = new FakeArtMesh("guid-dst", List.of("v1"), new float[] {1f});
        final FakeConstraintSet srcSet = new FakeConstraintSet(null);
        final FakeConstraintSet dstSet = new FakeConstraintSet(new ArrayList<>(List.of(new FakeConstraint("old"))));
        host.objects.put("src", src);
        host.objects.put("dst", dst);
        host.constraintSets.put(src, srcSet);
        host.constraintSets.put(dst, dstSet);
        final VerifiedShapeCopyPasteService service = host.service("5.3.05");

        assertThrows(
                IllegalStateException.class,
                () -> service.constraintPaste(new ShapeConstraintPasteRequest("src", List.of("dst"), true)));
        assertEquals(0, host.undoGroupCount, "must fail before entering undo group");
        assertEquals(0, dstSet.clearCount, "must not clear target when source constraints are null");
        assertEquals(1, dstSet.constraints.size());
    }

    @Test
    void constraintPasteFailsClosedWhenSourceConstraintsContainsNullEntryBeforeClearingTarget() {
        final FakeHost host = new FakeHost();
        final FakeArtMesh src = new FakeArtMesh("guid-src", List.of("v1"), new float[] {1f});
        final FakeArtMesh dst = new FakeArtMesh("guid-dst", List.of("v1"), new float[] {1f});
        final List<FakeConstraint> withNull = new ArrayList<>();
        withNull.add(new FakeConstraint("c1"));
        withNull.add(null);
        final FakeConstraintSet srcSet = new FakeConstraintSet(withNull);
        final FakeConstraintSet dstSet = new FakeConstraintSet(new ArrayList<>(List.of(new FakeConstraint("old"))));
        host.objects.put("src", src);
        host.objects.put("dst", dst);
        host.constraintSets.put(src, srcSet);
        host.constraintSets.put(dst, dstSet);
        final VerifiedShapeCopyPasteService service = host.service("5.3.05");

        assertThrows(
                IllegalStateException.class,
                () -> service.constraintPaste(new ShapeConstraintPasteRequest("src", List.of("dst"), true)));
        assertEquals(0, host.undoGroupCount, "must fail before entering undo group");
        assertEquals(0, dstSet.clearCount, "must not clear target when source constraints contain null");
        assertEquals(1, dstSet.constraints.size());
    }

    @Test
    void constraintPasteFailsClosedWhenCreateUndoReturnsNullBeforeClearingTarget() {
        final FakeHost host = new FakeHost();
        final FakeArtMesh src = new FakeArtMesh("guid-src", List.of("v1"), new float[] {1f});
        final FakeArtMesh dst = new FakeArtMesh("guid-dst", List.of("v1"), new float[] {1f});
        final FakeConstraintSet srcSet = new FakeConstraintSet(List.of(new FakeConstraint("c1")));
        final FakeConstraintSet dstSet = new FakeConstraintSet(new ArrayList<>(List.of(new FakeConstraint("old"))));
        dstSet.returnNullUndo = true;
        host.objects.put("src", src);
        host.objects.put("dst", dst);
        host.constraintSets.put(src, srcSet);
        host.constraintSets.put(dst, dstSet);
        final VerifiedShapeCopyPasteService service = host.service("5.3.05");

        assertThrows(
                IllegalStateException.class,
                () -> service.constraintPaste(new ShapeConstraintPasteRequest("src", List.of("dst"), true)));
        assertEquals(0, dstSet.clearCount, "must not clear target when createUndo returns null");
        assertEquals(1, dstSet.constraints.size());
        assertTrue(host.rolledBack);
    }

    @Test
    void constraintPasteOverwriteReplacesOnlyConflictingKeysWithinToleranceAndPreservesUnrelatedConstraints() {
        final FakeHost host = new FakeHost();
        final FakeArtMesh src = new FakeArtMesh("guid-src", List.of("v1"), new float[] {1f});
        final FakeArtMesh dst = new FakeArtMesh("guid-dst", List.of("v1"), new float[] {1f});
        final FakeConstraintSet srcSet = new FakeConstraintSet(List.of(
                new FakeConstraint("morphA", "paramX", 0.5005f, 0.9f),
                new FakeConstraint("morphC", "paramZ", 1.0f, 0.8f)));
        final FakeConstraintSet dstSet = new FakeConstraintSet(new ArrayList<>(List.of(
                new FakeConstraint("morphA", "paramX", 0.5000f, 0.2f), // conflicts within 0.001f -> replaced
                new FakeConstraint("morphA", "paramX", 0.5020f, 0.3f), // same pair, outside 0.001f -> preserved
                new FakeConstraint("morphB", "paramY", 0.5000f, 0.4f)))); // unrelated pair -> preserved
        host.objects.put("src", src);
        host.objects.put("dst", dst);
        host.constraintSets.put(src, srcSet);
        host.constraintSets.put(dst, dstSet);
        final VerifiedShapeCopyPasteService service = host.service("5.3.05");

        final ShapeCopyPasteResult result =
                service.constraintPaste(new ShapeConstraintPasteRequest("src", List.of("dst"), true));

        assertEquals(Status.EXECUTED, result.status());
        assertEquals(List.of("dst"), result.affectedObjectIds());
        assertEquals(0, dstSet.clearCount, "overwrite mode must never call clear() and wipe unrelated constraints");
        assertEquals(1, dstSet.removeAllCount);
        assertEquals(2, dstSet.addedCount);
        assertFalse(host.rolledBack);
        assertEquals(1, host.lastCommittedUndoGroup.undoables.size());
        assertEquals(4, dstSet.constraints.size());
        assertEquals(
                List.of(
                        new FakeConstraint("morphA", "paramX", 0.5020f, 0.3f),
                        new FakeConstraint("morphB", "paramY", 0.5000f, 0.4f),
                        new FakeConstraint("morphA", "paramX", 0.5005f, 0.9f),
                        new FakeConstraint("morphC", "paramZ", 1.0f, 0.8f)),
                dstSet.constraints);

        // Ctrl+Z undo restores the exact pre-paste constraints.
        host.lastCommittedUndoGroup.undoAll();
        assertEquals(
                List.of(
                        new FakeConstraint("morphA", "paramX", 0.5000f, 0.2f),
                        new FakeConstraint("morphA", "paramX", 0.5020f, 0.3f),
                        new FakeConstraint("morphB", "paramY", 0.5000f, 0.4f)),
                dstSet.constraints);
    }

    @Test
    void constraintPasteNonOverwriteSkipsDuplicatesWithinToleranceWithoutRollingBack() {
        final FakeHost host = new FakeHost();
        final FakeArtMesh src = new FakeArtMesh("guid-src", List.of("v1"), new float[] {1f});
        final FakeArtMesh dst1 = new FakeArtMesh("guid-dst1", List.of("v1"), new float[] {1f});
        final FakeArtMesh dst2 = new FakeArtMesh("guid-dst2", List.of("v1"), new float[] {1f});
        final FakeConstraintSet srcSet = new FakeConstraintSet(List.of(
                new FakeConstraint("morphA", "paramX", 0.5005f, 0.9f), // within 0.001f of dst1's 0.5000f -> skipped
                new FakeConstraint("morphA", "paramX", 0.5010f, 0.7f), // boundary 0.001f of dst1's 0.5000f -> skipped
                new FakeConstraint("morphA", "paramX", 0.5020f, 0.6f), // outside 0.001f -> added
                new FakeConstraint("morphB", "paramY", 1.0f, 0.8f))); // distinct pair -> added
        final FakeConstraintSet dstSet1 =
                new FakeConstraintSet(new ArrayList<>(List.of(new FakeConstraint("morphA", "paramX", 0.5000f, 0.2f))));
        final FakeConstraintSet dstSet2 =
                new FakeConstraintSet(new ArrayList<>(List.of(new FakeConstraint("morphA", "paramX", 0.5005f, 0.1f))));
        host.objects.put("src", src);
        host.objects.put("dst1", dst1);
        host.objects.put("dst2", dst2);
        host.constraintSets.put(src, srcSet);
        host.constraintSets.put(dst1, dstSet1);
        host.constraintSets.put(dst2, dstSet2);
        final VerifiedShapeCopyPasteService service = host.service("5.3.05");

        final ShapeCopyPasteResult result =
                service.constraintPaste(new ShapeConstraintPasteRequest("src", List.of("dst1", "dst2"), false));

        assertEquals(Status.EXECUTED, result.status());
        assertEquals(List.of("dst1", "dst2"), result.affectedObjectIds());
        assertFalse(host.rolledBack, "duplicate key rejection must not roll back non-overwrite paste");
        assertEquals(0, dstSet1.clearCount);
        assertEquals(0, dstSet1.removeAllCount);
        assertEquals(2, dstSet1.rejectedCount);
        assertEquals(2, dstSet1.addedCount);
        assertEquals(
                List.of(
                        new FakeConstraint("morphA", "paramX", 0.5000f, 0.2f),
                        new FakeConstraint("morphA", "paramX", 0.5020f, 0.6f),
                        new FakeConstraint("morphB", "paramY", 1.0f, 0.8f)),
                dstSet1.constraints);
        assertEquals(2, dstSet2.rejectedCount);
        assertEquals(2, dstSet2.addedCount);
        assertEquals(
                List.of(
                        new FakeConstraint("morphA", "paramX", 0.5005f, 0.1f),
                        new FakeConstraint("morphA", "paramX", 0.5020f, 0.6f),
                        new FakeConstraint("morphB", "paramY", 1.0f, 0.8f)),
                dstSet2.constraints);

        // Undo restores both targets cleanly.
        host.lastCommittedUndoGroup.undoAll();
        assertEquals(List.of(new FakeConstraint("morphA", "paramX", 0.5000f, 0.2f)), dstSet1.constraints);
        assertEquals(List.of(new FakeConstraint("morphA", "paramX", 0.5005f, 0.1f)), dstSet2.constraints);
    }

    @Test
    void constraintPasteOverwriteWithEmptySourcePreservesTargetConstraints() {
        final FakeHost host = new FakeHost();
        final FakeArtMesh src = new FakeArtMesh("guid-src", List.of("v1"), new float[] {1f});
        final FakeArtMesh dst = new FakeArtMesh("guid-dst", List.of("v1"), new float[] {1f});
        final FakeConstraintSet srcSet = new FakeConstraintSet(List.of());
        final FakeConstraintSet dstSet =
                new FakeConstraintSet(new ArrayList<>(List.of(new FakeConstraint("morphA", "paramX", 0.5f, 0.2f))));
        host.objects.put("src", src);
        host.objects.put("dst", dst);
        host.constraintSets.put(src, srcSet);
        host.constraintSets.put(dst, dstSet);
        final VerifiedShapeCopyPasteService service = host.service("5.3.05");

        final ShapeCopyPasteResult result =
                service.constraintPaste(new ShapeConstraintPasteRequest("src", List.of("dst"), true));

        assertEquals(Status.EXECUTED, result.status());
        assertEquals(0, dstSet.clearCount);
        assertEquals(0, dstSet.removeAllCount);
        assertEquals(List.of(new FakeConstraint("morphA", "paramX", 0.5f, 0.2f)), dstSet.constraints);
    }

    @Test
    void flatDeformerBatchPasteCoalescesModelInstanceUpdatesToOncePerModelSourceAndSkipsNullModelSource() {
        final FakeHost host = new FakeHost();
        final FakeModelSource sharedModelA = new FakeModelSource();
        final FakeModelSource sharedModelB = new FakeModelSource();
        final FakeWarpDeformer srcW = new FakeWarpDeformer("guid-sw", List.of("w1", "w2"), new float[] {1f});
        final FakeWarpDeformer dstW1 = new FakeWarpDeformer("guid-dw1", List.of("w1", "w2"), new float[] {1f});
        final FakeWarpDeformer dstW2 = new FakeWarpDeformer("guid-dw2", List.of("w1", "w2"), new float[] {1f});
        final FakeWarpDeformer dstW3 = new FakeWarpDeformer("guid-dw3", List.of("w1", "w2"), new float[] {1f});
        final FakeWarpDeformer dstWNull = new FakeWarpDeformer("guid-dwn", List.of("w1", "w2"), new float[] {1f});
        final FakeArtMesh srcM = new FakeArtMesh("guid-sm", List.of("m1"), new float[] {1f});
        final FakeArtMesh dstM = new FakeArtMesh("guid-dm", List.of("m1"), new float[] {1f});
        dstW1.source.modelSource = sharedModelA;
        dstW2.source.modelSource = sharedModelA;
        dstW3.source.modelSource = sharedModelB;
        dstWNull.source.modelSource = null;
        dstM.source.modelSource = sharedModelA;
        host.objects.put("srcW", srcW);
        host.objects.put("dstW1", dstW1);
        host.objects.put("dstW2", dstW2);
        host.objects.put("dstW3", dstW3);
        host.objects.put("dstWNull", dstWNull);
        host.objects.put("srcM", srcM);
        host.objects.put("dstM", dstM);
        final VerifiedShapeCopyPasteService service = host.service("5.3.05");
        final ShapeCopySnapshot snapshot = service.copyShapes(List.of("srcW", "srcM"));

        final ShapePasteAttributeFilter filter =
                new ShapePasteAttributeFilter(true, false, true, true, true, true, true, true, true, true, true);
        // Non-mirrored selective paste across 4 deformers (2 on modelA, 1 on modelB, 1 null) + 1 ArtMesh
        final ShapeCopyPasteResult nonMirrored = service.mappedPaste(new ShapeMappedPasteRequest(
                snapshot.sessionId(),
                List.of(
                        new ShapeMappedPastePair("srcW", "dstW1"),
                        new ShapeMappedPastePair("srcW", "dstW2"),
                        new ShapeMappedPastePair("srcW", "dstW3"),
                        new ShapeMappedPastePair("srcW", "dstWNull"),
                        new ShapeMappedPastePair("srcM", "dstM")),
                0.75f,
                false,
                filter,
                ShapeMirrorPasteConfig.disabled()));

        assertEquals(Status.EXECUTED, nonMirrored.status());
        assertEquals(1, host.undoGroupCount);
        assertEquals(5, host.lastCommittedUndoGroup.undoables.size());
        assertEquals(1, sharedModelA.updateCount, "flat deformers on modelA must coalesce to 1 refresh");
        assertEquals(1, sharedModelB.updateCount, "distinct modelB must refresh once");

        // Mirrored paste on flat (non-nested) deformers also coalesces to 1 refresh per modelSource
        sharedModelA.updateCount = 0;
        sharedModelB.updateCount = 0;
        final ShapeMirrorPasteConfig mirror = new ShapeMirrorPasteConfig(true, MirrorAxis.HORIZONTAL, 0.0f, true, true);
        final ShapeCopyPasteResult mirrored = service.mappedPaste(new ShapeMappedPasteRequest(
                snapshot.sessionId(),
                List.of(
                        new ShapeMappedPastePair("srcW", "dstW1"),
                        new ShapeMappedPastePair("srcW", "dstW2"),
                        new ShapeMappedPastePair("srcW", "dstW3"),
                        new ShapeMappedPastePair("srcW", "dstWNull")),
                0.5f,
                false,
                filter,
                mirror));

        assertEquals(Status.EXECUTED, mirrored.status());
        assertEquals(1, sharedModelA.updateCount, "mirrored flat deformers on modelA must coalesce to 1 refresh");
        assertEquals(1, sharedModelB.updateCount, "mirrored flat deformer on modelB must refresh once");
    }

    @Test
    void nestedDeformerMirroredPasteRefreshesOncePerHierarchyLayerAndMatchesPerDeformerRefresh() {
        // Run the exact same nested hierarchy (root -> midA/midB -> leafA, plus root -> skippedMid -> deepLeaf,
        // plus ArtMesh under leafA) in both coalesced mode and per-deformer fallback mode, passed in reverse order,
        // and verify bit-for-bit identical final mirrored forms and exact per-layer refresh count.
        final NestedHierarchyScenario coalesced = runNestedMirroredScenario(true);
        final NestedHierarchyScenario fallback = runNestedMirroredScenario(false);

        // Coalesced: 3 topological layers (layer 0: root; layer 1: midA, midB, deepLeaf; layer 2: leafA) => 3 refreshes
        // Wait: deepLeaf's only in-batch ancestor is root (skippedMid is NOT in batch), so deepLeaf is layer 1!
        assertEquals(3, coalesced.modelSource.updateCount, "must refresh once per topological depth layer");
        // Fallback (per-deformer): 5 deformers => 5 refreshes
        assertEquals(5, fallback.modelSource.updateCount, "fallback must refresh once per deformer");

        // Every target's final applied mirrored points must match per-deformer refresh point-for-point!
        assertEquals(fallback.root.currentKeyform.lastAppliedPoints, coalesced.root.currentKeyform.lastAppliedPoints);
        assertEquals(fallback.midA.currentKeyform.lastAppliedPoints, coalesced.midA.currentKeyform.lastAppliedPoints);
        assertEquals(fallback.midB.currentKeyform.lastAppliedPoints, coalesced.midB.currentKeyform.lastAppliedPoints);
        assertEquals(fallback.leafA.currentKeyform.lastAppliedPoints, coalesced.leafA.currentKeyform.lastAppliedPoints);
        assertEquals(
                fallback.deepLeaf.currentKeyform.lastAppliedPoints,
                coalesced.deepLeaf.currentKeyform.lastAppliedPoints);
        assertEquals(
                fallback.childMesh.currentKeyform.lastAppliedPoints,
                coalesced.childMesh.currentKeyform.lastAppliedPoints);
        assertTrue(coalesced.leafA.currentKeyform.lastAppliedPoints.get(0).contains("parent=midA:root:srcRoot"));
        assertTrue(coalesced.deepLeaf.currentKeyform.lastAppliedPoints.get(0).contains("parent=skipped:root:srcRoot"));
        assertTrue(
                coalesced.childMesh.currentKeyform.lastAppliedPoints.get(0).contains("parent=leafA:midA:root:srcRoot"));
    }

    private NestedHierarchyScenario runNestedMirroredScenario(final boolean authorizeParentQuery) {
        final FakeHost host = new FakeHost();
        final FakeModelSource modelSource = new FakeModelSource();

        final FakeWarpDeformer srcRoot = new FakeWarpDeformer("srcRoot", List.of("srcRoot"), new float[] {1f});
        final FakeWarpDeformer srcMidA = new FakeWarpDeformer("srcMidA", List.of("srcMidA"), new float[] {1f});
        final FakeRotationDeformer srcMidB = new FakeRotationDeformer("srcMidB", List.of("srcMidB"), new float[] {1f});
        final FakeWarpDeformer srcLeafA = new FakeWarpDeformer("srcLeafA", List.of("srcLeafA"), new float[] {1f});
        final FakeWarpDeformer srcDeepLeaf =
                new FakeWarpDeformer("srcDeepLeaf", List.of("srcDeepLeaf"), new float[] {1f});
        final FakeArtMesh srcMesh = new FakeArtMesh("srcMesh", List.of("srcMesh"), new float[] {1f});

        final FakeWarpDeformer root = new FakeWarpDeformer("root", List.of("initRoot"), new float[] {1f});
        final FakeWarpDeformer midA = new FakeWarpDeformer("midA", List.of("initMidA"), new float[] {1f});
        final FakeRotationDeformer midB = new FakeRotationDeformer("midB", List.of("initMidB"), new float[] {1f});
        final FakeWarpDeformer leafA = new FakeWarpDeformer("leafA", List.of("initLeafA"), new float[] {1f});
        final FakeWarpDeformer skippedMid = new FakeWarpDeformer("skipped", List.of("initSkipped"), new float[] {1f});
        final FakeWarpDeformer deepLeaf = new FakeWarpDeformer("deepLeaf", List.of("initDeepLeaf"), new float[] {1f});
        final FakeArtMesh childMesh = new FakeArtMesh("childMesh", List.of("initMesh"), new float[] {1f});

        for (final FakeControllable c : List.of(root, midA, midB, leafA, skippedMid, deepLeaf, childMesh)) {
            c.source.modelSource = modelSource;
            modelSource.registeredObjects.add(c);
        }
        midA.setParentDeformer(root);
        midB.setParentDeformer(root);
        leafA.setParentDeformer(midA);
        skippedMid.setParentDeformer(root);
        deepLeaf.setParentDeformer(skippedMid);
        childMesh.setParentDeformer(leafA);
        modelSource.updateModelInstances();
        modelSource.updateCount = 0;

        host.objects.put("srcRoot", srcRoot);
        host.objects.put("srcMidA", srcMidA);
        host.objects.put("srcMidB", srcMidB);
        host.objects.put("srcLeafA", srcLeafA);
        host.objects.put("srcDeepLeaf", srcDeepLeaf);
        host.objects.put("srcMesh", srcMesh);
        host.objects.put("root", root);
        host.objects.put("midA", midA);
        host.objects.put("midB", midB);
        host.objects.put("leafA", leafA);
        host.objects.put("deepLeaf", deepLeaf);
        host.objects.put("childMesh", childMesh);

        final VerifiedShapeCopyPasteService service =
                authorizeParentQuery ? host.service("5.3.05") : host.serviceWithoutParentDeformerQuery("5.3.05");
        final ShapeCopySnapshot snapshot =
                service.copyShapes(List.of("srcRoot", "srcMidA", "srcMidB", "srcLeafA", "srcDeepLeaf", "srcMesh"));
        // For fallback comparison, pass top-down order so per-deformer refresh computes parent before child;
        // for coalesced mode, pass reversed/shuffled order to prove topological sorting works regardless of input
        // order!
        final List<ShapeMappedPastePair> pairs = authorizeParentQuery
                ? List.of(
                        new ShapeMappedPastePair("srcMesh", "childMesh"),
                        new ShapeMappedPastePair("srcLeafA", "leafA"),
                        new ShapeMappedPastePair("srcDeepLeaf", "deepLeaf"),
                        new ShapeMappedPastePair("srcMidB", "midB"),
                        new ShapeMappedPastePair("srcMidA", "midA"),
                        new ShapeMappedPastePair("srcRoot", "root"))
                : List.of(
                        new ShapeMappedPastePair("srcRoot", "root"),
                        new ShapeMappedPastePair("srcMidA", "midA"),
                        new ShapeMappedPastePair("srcMidB", "midB"),
                        new ShapeMappedPastePair("srcLeafA", "leafA"),
                        new ShapeMappedPastePair("srcDeepLeaf", "deepLeaf"),
                        new ShapeMappedPastePair("srcMesh", "childMesh"));

        final ShapeMirrorPasteConfig mirror = new ShapeMirrorPasteConfig(true, MirrorAxis.HORIZONTAL, 0.0f, true, true);
        final ShapeCopyPasteResult result = service.mappedPaste(new ShapeMappedPasteRequest(
                snapshot.sessionId(), pairs, 1.0f, false, ShapePasteAttributeFilter.all(), mirror));

        assertEquals(Status.EXECUTED, result.status());
        assertEquals(1, host.undoGroupCount);
        assertEquals(6, host.lastCommittedUndoGroup.undoables.size());
        return new NestedHierarchyScenario(modelSource, root, midA, midB, leafA, deepLeaf, childMesh);
    }

    private record NestedHierarchyScenario(
            FakeModelSource modelSource,
            FakeWarpDeformer root,
            FakeWarpDeformer midA,
            FakeRotationDeformer midB,
            FakeWarpDeformer leafA,
            FakeWarpDeformer deepLeaf,
            FakeArtMesh childMesh) {}

    @Test
    void optionDescriptorCacheReusesPerKindAndIsolatesMorphTargets() {
        final FakeHost host = new FakeHost();
        final FakeArtMesh srcNormal = new FakeArtMesh("guid-sn", List.of("v1"), new float[] {1f});
        final FakeArtMesh srcMorph = new FakeArtMesh("guid-sm", List.of("v1"), new float[] {1f});
        final FakeWarpDeformer srcWarp = new FakeWarpDeformer("guid-sw", List.of("w1"), new float[] {1f});
        final FakeArtMesh dstNormal1 = new FakeArtMesh("guid-dn1", List.of("v1"), new float[] {1f});
        final FakeArtMesh dstNormal2 = new FakeArtMesh("guid-dn2", List.of("v1"), new float[] {1f});
        final FakeArtMesh dstMorph1 = new FakeArtMesh("guid-dm1", List.of("v1"), new float[] {1f});
        final FakeArtMesh dstMorph2 = new FakeArtMesh("guid-dm2", List.of("v1"), new float[] {1f});
        final FakeWarpDeformer dstWarp1 = new FakeWarpDeformer("guid-dw1", List.of("w1"), new float[] {1f});
        final FakeWarpDeformer dstWarp2 = new FakeWarpDeformer("guid-dw2", List.of("w1"), new float[] {1f});
        host.objects.put("srcNormal", srcNormal);
        host.objects.put("srcMorph", srcMorph);
        host.objects.put("srcWarp", srcWarp);
        host.objects.put("dstNormal1", dstNormal1);
        host.objects.put("dstNormal2", dstNormal2);
        host.objects.put("dstMorph1", dstMorph1);
        host.objects.put("dstMorph2", dstMorph2);
        host.objects.put("dstWarp1", dstWarp1);
        host.objects.put("dstWarp2", dstWarp2);
        final VerifiedShapeCopyPasteService service = host.service("5.3.05");

        srcMorph.morphTargetCopy = true;
        final ShapeCopySnapshot snapshot = service.copyShapes(List.of("srcNormal", "srcMorph", "srcWarp"));

        FakePasteOption.constructedCount = 0;
        final ShapePasteAttributeFilter filter =
                new ShapePasteAttributeFilter(true, false, true, true, true, true, true, true, true, true, true);
        final ShapeCopyPasteResult result = service.mappedPaste(new ShapeMappedPasteRequest(
                snapshot.sessionId(),
                List.of(
                        new ShapeMappedPastePair("srcNormal", "dstNormal1"),
                        new ShapeMappedPastePair("srcMorph", "dstMorph1"),
                        new ShapeMappedPastePair("srcNormal", "dstNormal2"),
                        new ShapeMappedPastePair("srcMorph", "dstMorph2"),
                        new ShapeMappedPastePair("srcWarp", "dstWarp1"),
                        new ShapeMappedPastePair("srcWarp", "dstWarp2")),
                0.5f,
                false,
                filter,
                ShapeMirrorPasteConfig.disabled()));

        assertEquals(Status.EXECUTED, result.status());
        // 6 targets across 3 distinct (ShapeObjectKind, isMorphTarget) keys:
        // (ART_MESH, false), (ART_MESH, true), (WARP_DEFORMER, false)
        assertEquals(3, FakePasteOption.constructedCount, "must construct exactly 1 optionDescriptor per cache key");
        assertSame(dstNormal1.currentKeyform.lastOption, dstNormal2.currentKeyform.lastOption);
        assertSame(dstMorph1.currentKeyform.lastOption, dstMorph2.currentKeyform.lastOption);
        assertSame(dstWarp1.currentKeyform.lastOption, dstWarp2.currentKeyform.lastOption);
        assertNotSame(dstNormal1.currentKeyform.lastOption, dstMorph1.currentKeyform.lastOption);
        assertFalse(dstNormal1.currentKeyform.lastOption.nonMorphDisabled, "non-morph descriptor must not be polluted");
        assertTrue(dstMorph1.currentKeyform.lastOption.nonMorphDisabled, "morph descriptor must disable non-morph");
        assertEquals(
                1,
                dstMorph1.currentKeyform.lastOption.disableNonMorphCalls,
                "disableNonMorph must only be invoked once on cache entry initialization");
    }

    @Test
    void selectivePasteMidBatchFailureRollsBackSingleUndoGroup() {
        final FakeHost host = new FakeHost();
        final FakeWarpDeformer src = new FakeWarpDeformer("guid-sw", List.of("w1"), new float[] {1f});
        final FakeWarpDeformer dst1 = new FakeWarpDeformer("guid-dw1", List.of("w1"), new float[] {1f});
        final FakeWarpDeformer dst2 = new FakeWarpDeformer("guid-dw2", List.of("w1"), new float[] {1f});
        dst2.currentKeyform.failOnApplyBlending = true;
        host.objects.put("src", src);
        host.objects.put("dst1", dst1);
        host.objects.put("dst2", dst2);
        final VerifiedShapeCopyPasteService service = host.service("5.3.05");
        final ShapeCopySnapshot snapshot = service.copyShapes(List.of("src"));

        final ShapePasteAttributeFilter filter =
                new ShapePasteAttributeFilter(true, false, true, true, true, true, true, true, true, true, true);
        assertThrows(
                RuntimeException.class,
                () -> service.blendPaste(new ShapeBlendPasteRequest(
                        snapshot.sessionId(),
                        List.of("dst1", "dst2"),
                        0.5f,
                        false,
                        filter,
                        ShapeMirrorPasteConfig.disabled())));
        assertEquals(1, host.undoGroupCount);
        assertTrue(host.rolledBack, "mid-batch exception must roll back the single GroupUndo");
        assertFalse(dst1.mutated, "rollback must undo earlier target mutations");
    }

    static final class FakeHost {
        final Map<String, Object> objects = new LinkedHashMap<>();
        final Map<Object, Object> constraintSets = new LinkedHashMap<>();
        int undoGroupCount;
        boolean rolledBack;
        FakeGroupUndo lastCommittedUndoGroup;

        FakeHost() {
            FakeCopyUtil.instance = new FakeCopyUtil();
            FakeCopyableHelper.returnNullOnCopy = false;
        }

        VerifiedShapeCopyPasteHostBridge bridge(final String cubismVersion) {
            return new VerifiedShapeCopyPasteHostBridge(
                    resolver(cubismVersion, ShapeCopyPasteVerificationManifest.ADAPTER_SLICE_ID_V5_3, true, true, true),
                    modelingSession(cubismVersion));
        }

        VerifiedShapeCopyPasteService service(final String cubismVersion) {
            return new VerifiedShapeCopyPasteService(bridge(cubismVersion), DIRECT_RUNNER);
        }

        VerifiedShapeCopyPasteService serviceWithoutParentDeformerQuery(final String cubismVersion) {
            return new VerifiedShapeCopyPasteService(
                    new VerifiedShapeCopyPasteHostBridge(
                            resolver(
                                    cubismVersion,
                                    ShapeCopyPasteVerificationManifest.ADAPTER_SLICE_ID_V5_3,
                                    true,
                                    true,
                                    false),
                            modelingSession(cubismVersion)),
                    DIRECT_RUNNER);
        }

        VerifiedShapeCopyPasteService serviceV52(final String cubismVersion) {
            return new VerifiedShapeCopyPasteService(
                    new VerifiedShapeCopyPasteHostBridge(
                            resolver(
                                    cubismVersion,
                                    ShapeCopyPasteVerificationManifest.ADAPTER_SLICE_ID_V5_2,
                                    true,
                                    false,
                                    true),
                            modelingSession(cubismVersion)),
                    DIRECT_RUNNER);
        }

        VerifiedShapeCopyPasteService serviceV50(final String cubismVersion) {
            return new VerifiedShapeCopyPasteService(
                    new VerifiedShapeCopyPasteHostBridge(
                            resolver(
                                    cubismVersion,
                                    ShapeCopyPasteVerificationManifest.ADAPTER_SLICE_ID_V5_0,
                                    false,
                                    false,
                                    false),
                            modelingSession(cubismVersion)),
                    DIRECT_RUNNER);
        }

        private VerifiedShapeCopyPasteHostBridge.ModelingSessionAccess modelingSession(final String cubismVersion) {
            return new VerifiedShapeCopyPasteHostBridge.ModelingSessionAccess() {
                @Override
                public boolean isCanvasEditing() {
                    return false;
                }

                @Override
                public Optional<Object> findHostObject(final String objectId) {
                    return Optional.ofNullable(objects.get(objectId));
                }

                @Override
                public Optional<Object> constraintSetOf(final Object hostObject) {
                    return Optional.ofNullable(constraintSets.get(hostObject));
                }

                @Override
                public void runInUndoGroup(
                        final String undoLabel, final VerifiedShapeCopyPasteHostBridge.UndoGroupAction body) {
                    undoGroupCount++;
                    final FakeGroupUndo groupUndo = new FakeGroupUndo(undoLabel);
                    try {
                        body.execute(undoable -> {
                            if (undoable == null) {
                                throw new IllegalStateException("Undoable must not be null");
                            }
                            groupUndo.plusAssign((FakeUndoable) undoable);
                        });
                        if (groupUndo.undoables.isEmpty()) {
                            throw new IllegalStateException("Undo group must not be empty");
                        }
                        lastCommittedUndoGroup = groupUndo;
                    } catch (RuntimeException failure) {
                        rolledBack = true;
                        groupUndo.undoAll();
                        throw failure;
                    }
                }

                @Override
                public PasteBlendSettingsSnapshot readPasteBlendSettings() {
                    return new PasteBlendSettingsSnapshot(false, 1.0f, true, cubismVersion);
                }

                @Override
                public PasteBlendSettingsSnapshot writePasteBlendSettings(
                        final boolean overwriteKeyform, final float blendWeight) {
                    return new PasteBlendSettingsSnapshot(overwriteKeyform, blendWeight, true, cubismVersion);
                }
            };
        }

        private VerifiedMemberResolver resolver(
                final String cubismVersion,
                final String sliceId,
                final boolean includeV52,
                final boolean includeV53,
                final boolean includeParentDeformerQuery) {
            final String util = internal(FakeCopyUtil.class);
            final String controllable = internal(FakeControllable.class);
            final String controllableSource = internal(FakeControllableSource.class);
            final String controllableHandler = internal(FakeControllableHandler.class);
            final String copyHelper = internal(FakeCopyableHelper.class);
            final String cacheEntry = internal(FakeCacheEntry.class);
            final String form = internal(FakeForm.class);
            final String copyData = internal(FakeCopyData.class);
            final String artMesh = internal(FakeArtMesh.class);
            final String artPath = internal(FakeArtPath.class);
            final String warp = internal(FakeWarpDeformer.class);
            final String rotation = internal(FakeRotationDeformer.class);
            final String part = internal(FakePart.class);
            final String alias = internal(FakeAlias.class);
            final String cset = internal(FakeConstraintSet.class);
            final String constraint = internal(FakeConstraint.class);
            final String undoable = internal(FakeUndoable.class);
            final String modelSource = internal(FakeModelSource.class);
            final String pasteOption = internal(FakePasteOption.class);
            final String pasteItemV52Plain = internal(FakePlainItemV52.class);
            final String pasteItemV52Angle = internal(FakeAngleItemV52.class);
            final String pasteItemV52Pos = internal(FakePositionItemV52.class);
            final String pasteItemV53Plain = internal(FakePlainItemV53.class);
            final String pasteItemV53Angle = internal(FakeAngleItemV53.class);
            final String pasteItemV53Pos = internal(FakePositionItemV53.class);
            final String mirrorAxis = internal(FakeMirrorAxis.class);
            final List<StaticSelector> selectors = new ArrayList<>(List.of(
                    StaticSelector.field(
                            VerifiedShapeCopyPasteHostBridge.ALIAS_UTIL_INSTANCE,
                            util,
                            "instance",
                            "L" + util + ";",
                            PUBLIC_STATIC),
                    StaticSelector.method(
                            VerifiedShapeCopyPasteHostBridge.ALIAS_UTIL_COPY_ONE,
                            util,
                            "copyOne",
                            "(L" + controllable + ";)L" + copyData + ";",
                            PUBLIC),
                    StaticSelector.method(
                            VerifiedShapeCopyPasteHostBridge.ALIAS_CONTROLLABLE_GET_CALCULATED_FORM,
                            controllable,
                            "getCalculatedForm",
                            "()L" + form + ";",
                            PUBLIC),
                    StaticSelector.method(
                            VerifiedShapeCopyPasteHostBridge.ALIAS_CONTROLLABLE_GET_GUID,
                            controllable,
                            "getGuid",
                            "()Ljava/lang/String;",
                            PUBLIC),
                    StaticSelector.method(
                            VerifiedShapeCopyPasteHostBridge.ALIAS_CONTROLLABLE_GET_CURRENT_KEYFORM,
                            controllable,
                            "getCurrentKeyform",
                            "()L" + form + ";",
                            PUBLIC),
                    StaticSelector.method(
                            VerifiedShapeCopyPasteHostBridge.ALIAS_CONTROLLABLE_GET_INTERPOLATED_FORM,
                            controllable,
                            "getInterpolatedForm",
                            "()L" + form + ";",
                            PUBLIC),
                    StaticSelector.method(
                            VerifiedShapeCopyPasteHostBridge.ALIAS_CONTROLLABLE_GET_SOURCE,
                            controllable,
                            "getSource",
                            "()L" + controllableSource + ";",
                            PUBLIC),
                    StaticSelector.method(
                            VerifiedShapeCopyPasteHostBridge.ALIAS_CONTROLLABLE_SOURCE_GET_HANDLER,
                            controllableSource,
                            "getHandler",
                            "()L" + controllableHandler + ";",
                            PUBLIC),
                    StaticSelector.method(
                            VerifiedShapeCopyPasteHostBridge.ALIAS_CONTROLLABLE_HANDLER_CREATE_UNDO_KEYFORM_EDIT,
                            controllableHandler,
                            "createUndo_forKeyformEdit",
                            "(Ljava/lang/String;)L" + undoable + ";",
                            PUBLIC),
                    StaticSelector.staticMethod(
                            VerifiedShapeCopyPasteHostBridge.ALIAS_COPYABLE_COPY_DEFAULT,
                            copyHelper,
                            "copyDefault",
                            "(Ljava/lang/Object;Ljava/lang/Object;ILjava/lang/Object;)Ljava/lang/Object;",
                            PUBLIC_STATIC),
                    StaticSelector.method(
                            VerifiedShapeCopyPasteHostBridge.ALIAS_FORM_GET_ALL_POINT_REF,
                            form,
                            "getAllPointRef",
                            "()Ljava/util/List;",
                            PUBLIC),
                    StaticSelector.method(
                            VerifiedShapeCopyPasteHostBridge.ALIAS_COPY_DATA_WEIGHT_LIST,
                            copyData,
                            "weightList",
                            "()[F",
                            PUBLIC),
                    StaticSelector.classSelector(VerifiedShapeCopyPasteHostBridge.ALIAS_TYPE_ART_MESH, artMesh),
                    StaticSelector.classSelector(VerifiedShapeCopyPasteHostBridge.ALIAS_TYPE_ART_PATH, artPath),
                    StaticSelector.classSelector(VerifiedShapeCopyPasteHostBridge.ALIAS_TYPE_WARP_DEFORMER, warp),
                    StaticSelector.classSelector(
                            VerifiedShapeCopyPasteHostBridge.ALIAS_TYPE_ROTATION_DEFORMER, rotation)));
            if (!includeV52) {
                selectors.add(StaticSelector.method(
                        VerifiedShapeCopyPasteHostBridge.ALIAS_V50_BLEND_PASTE,
                        util,
                        "blendPaste",
                        "(Ljava/util/List;FLjava/util/List;Ljava/util/List;)V",
                        PUBLIC));
            }
            if (includeV52) {
                selectors.add(StaticSelector.method(
                        VerifiedShapeCopyPasteHostBridge.ALIAS_V52_APPLY_MAP,
                        util,
                        "applyMap",
                        "(Ljava/util/Map;FLjava/util/List;Z)V",
                        PUBLIC));
                selectors.add(StaticSelector.constructor(
                        VerifiedShapeCopyPasteHostBridge.ALIAS_V52_CACHE_ENTRY_CTOR,
                        cacheEntry,
                        "(Ljava/lang/String;L" + form + ";L" + form + ";L" + form + ";)V",
                        PUBLIC));
                selectors.addAll(List.of(
                        StaticSelector.constructor(
                                VerifiedShapeCopyPasteHostBridge.ALIAS_V52_PASTE_OPTION_CTOR,
                                pasteOption,
                                "(Ljava/util/List;)V",
                                PUBLIC),
                        StaticSelector.method(
                                VerifiedShapeCopyPasteHostBridge.ALIAS_V52_PASTE_OPTION_HAS_MIRROR,
                                pasteOption,
                                "hasMirror",
                                "()Z",
                                PUBLIC),
                        StaticSelector.method(
                                VerifiedShapeCopyPasteHostBridge.ALIAS_V52_PASTE_OPTION_DISABLE_NON_MORPH,
                                pasteOption,
                                "disableNonMorph",
                                "()V",
                                PUBLIC),
                        StaticSelector.field(
                                VerifiedShapeCopyPasteHostBridge.ALIAS_V52_MIRROR_AXIS_NONE,
                                mirrorAxis,
                                "NONE",
                                "L" + mirrorAxis + ";",
                                PUBLIC_STATIC),
                        StaticSelector.field(
                                VerifiedShapeCopyPasteHostBridge.ALIAS_V52_MIRROR_AXIS_VERTICAL,
                                mirrorAxis,
                                "VERTICAL",
                                "L" + mirrorAxis + ";",
                                PUBLIC_STATIC),
                        StaticSelector.field(
                                VerifiedShapeCopyPasteHostBridge.ALIAS_V52_MIRROR_AXIS_HORIZONTAL,
                                mirrorAxis,
                                "HORIZONTAL",
                                "L" + mirrorAxis + ";",
                                PUBLIC_STATIC),
                        StaticSelector.method(
                                VerifiedShapeCopyPasteHostBridge.ALIAS_V52_COPY_DATA_GET_FORM,
                                copyData,
                                "getForm",
                                "()L" + form + ";",
                                PUBLIC),
                        StaticSelector.method(
                                VerifiedShapeCopyPasteHostBridge.ALIAS_V52_COPY_DATA_IS_MORPH_TARGET,
                                copyData,
                                "isMorphTarget",
                                "()Z",
                                PUBLIC),
                        StaticSelector.method(
                                VerifiedShapeCopyPasteHostBridge.ALIAS_V52_COPY_DATA_GET_MIRRORED_FORM,
                                copyData,
                                "getMirroredForm",
                                "(L" + pasteOption + ";L" + controllable + ";)L" + form + ";",
                                PUBLIC),
                        StaticSelector.method(
                                VerifiedShapeCopyPasteHostBridge.ALIAS_V52_COPY_DATA_GET_WEIGHTS_FOR_OPTION,
                                copyData,
                                "getWeightsForOption",
                                "(L" + pasteOption + ";)[F",
                                PUBLIC),
                        StaticSelector.method(
                                VerifiedShapeCopyPasteHostBridge.ALIAS_V52_FORM_APPLY_BLENDING,
                                form,
                                "applyBlending",
                                "(L" + form + ";F[FL" + pasteOption + ";L" + form + ";)V",
                                PUBLIC),
                        StaticSelector.method(
                                VerifiedShapeCopyPasteHostBridge.ALIAS_V52_FORM_INTERPOLATE,
                                form,
                                "interpolate",
                                "(Ljava/lang/Object;F)V",
                                PUBLIC),
                        StaticSelector.method(
                                VerifiedShapeCopyPasteHostBridge.ALIAS_V52_CONTROLLABLE_SOURCE_GET_MODEL_SOURCE,
                                controllableSource,
                                "getModelSource",
                                "()L" + modelSource + ";",
                                PUBLIC),
                        StaticSelector.method(
                                VerifiedShapeCopyPasteHostBridge.ALIAS_V52_MODEL_SOURCE_UPDATE_INSTANCES,
                                modelSource,
                                "updateModelInstances",
                                "()V",
                                PUBLIC)));
                if (includeParentDeformerQuery) {
                    selectors.add(StaticSelector.method(
                            VerifiedShapeCopyPasteHostBridge.ALIAS_V52_CONTROLLABLE_SOURCE_GET_ALL_PARENT_DEFORMERS,
                            controllableSource,
                            "getAllParentDeformers",
                            "()Ljava/lang/Iterable;",
                            PUBLIC));
                }
                if (!includeV53) {
                    selectors.addAll(List.of(
                            StaticSelector.constructor(
                                    VerifiedShapeCopyPasteHostBridge.ALIAS_V52_PASTE_OPTION_ITEM_PLAIN_CTOR,
                                    pasteItemV52Plain,
                                    "(Ljava/lang/String;Z)V",
                                    PUBLIC),
                            StaticSelector.constructor(
                                    VerifiedShapeCopyPasteHostBridge.ALIAS_V52_PASTE_OPTION_ITEM_ANGLE_CTOR,
                                    pasteItemV52Angle,
                                    "(Ljava/lang/String;ZZ)V",
                                    PUBLIC),
                            StaticSelector.constructor(
                                    VerifiedShapeCopyPasteHostBridge.ALIAS_V52_PASTE_OPTION_ITEM_POSITION_CTOR,
                                    pasteItemV52Pos,
                                    "(Ljava/lang/String;ZL" + mirrorAxis + ";FZ)V",
                                    PUBLIC)));
                }
            }
            if (includeV53) {
                selectors.addAll(List.of(
                        StaticSelector.constructor(
                                VerifiedShapeCopyPasteHostBridge.ALIAS_V53_PASTE_OPTION_ITEM_PLAIN_CTOR,
                                pasteItemV53Plain,
                                "(Ljava/lang/String;ZZ)V",
                                PUBLIC),
                        StaticSelector.constructor(
                                VerifiedShapeCopyPasteHostBridge.ALIAS_V53_PASTE_OPTION_ITEM_ANGLE_CTOR,
                                pasteItemV53Angle,
                                "(Ljava/lang/String;ZZZ)V",
                                PUBLIC),
                        StaticSelector.constructor(
                                VerifiedShapeCopyPasteHostBridge.ALIAS_V53_PASTE_OPTION_ITEM_POSITION_CTOR,
                                pasteItemV53Pos,
                                "(Ljava/lang/String;ZZL" + mirrorAxis + ";FZ)V",
                                PUBLIC),
                        StaticSelector.classSelector(VerifiedShapeCopyPasteHostBridge.ALIAS_V53_TYPE_PART, part),
                        StaticSelector.classSelector(VerifiedShapeCopyPasteHostBridge.ALIAS_V53_TYPE_ALIAS, alias),
                        StaticSelector.method(
                                VerifiedShapeCopyPasteHostBridge.ALIAS_V53_CONSTRAINT_GET_LIST,
                                cset,
                                "getConstraints",
                                "()Ljava/util/List;",
                                PUBLIC),
                        StaticSelector.method(
                                VerifiedShapeCopyPasteHostBridge.ALIAS_V53_CONSTRAINT_REMOVE_ALL,
                                cset,
                                "remove",
                                "(Ljava/lang/Iterable;)V",
                                PUBLIC),
                        StaticSelector.method(
                                VerifiedShapeCopyPasteHostBridge.ALIAS_V53_CONSTRAINT_TRY_ADD,
                                cset,
                                "tryAdd",
                                "(Ljava/lang/Object;Ljava/lang/Object;FF)Z",
                                PUBLIC),
                        StaticSelector.method(
                                VerifiedShapeCopyPasteHostBridge.ALIAS_V53_CONSTRAINT_CREATE_UNDO,
                                cset,
                                "createUndo",
                                "(Ljava/lang/String;)L" + undoable + ";",
                                PUBLIC),
                        StaticSelector.method(
                                VerifiedShapeCopyPasteHostBridge.ALIAS_V53_CONSTRAINT_MORPH_PARAM,
                                constraint,
                                "morphParam",
                                "()Ljava/lang/Object;",
                                PUBLIC),
                        StaticSelector.method(
                                VerifiedShapeCopyPasteHostBridge.ALIAS_V53_CONSTRAINT_CONSTRAINT_PARAM,
                                constraint,
                                "constraintParam",
                                "()Ljava/lang/Object;",
                                PUBLIC),
                        StaticSelector.method(
                                VerifiedShapeCopyPasteHostBridge.ALIAS_V53_CONSTRAINT_VALUE,
                                constraint,
                                "constraintValue",
                                "()F",
                                PUBLIC),
                        StaticSelector.method(
                                VerifiedShapeCopyPasteHostBridge.ALIAS_V53_CONSTRAINT_WEIGHT,
                                constraint,
                                "blendWeight",
                                "()F",
                                PUBLIC)));
            }
            return TestVerifiedResolvers.create(
                    cubismVersion,
                    sliceId,
                    Set.of("cubism.shape.copy-paste"),
                    selectors,
                    FakeHost.class.getClassLoader());
        }

        private static String internal(final Class<?> type) {
            return type.getName().replace('.', '/');
        }
    }

    public static final class FakeGroupUndo {
        final String label;
        final List<FakeUndoable> undoables = new ArrayList<>();

        FakeGroupUndo(final String label) {
            this.label = label;
        }

        public void plusAssign(final FakeUndoable undoable) {
            undoables.add(undoable);
        }

        void undoAll() {
            for (int i = undoables.size() - 1; i >= 0; i--) {
                undoables.get(i).undo();
            }
        }
    }

    public static final class FakeUndoable {
        final String label;
        private final Runnable undoAction;

        FakeUndoable(final String label, final Runnable undoAction) {
            this.label = label;
            this.undoAction = undoAction;
        }

        void undo() {
            undoAction.run();
        }
    }

    public static final class FakeCopyableHelper {
        static boolean returnNullOnCopy;

        public static Object copyDefault(
                final Object copyable, final Object context, final int flags, final Object unused) {
            if (returnNullOnCopy) {
                return null;
            }
            if (copyable instanceof FakeForm form) {
                return new FakeForm(new ArrayList<>(form.points));
            }
            throw new IllegalArgumentException("Unsupported copyable: " + copyable);
        }
    }

    public static final class FakeCacheEntry {
        final String guid;
        final FakeForm currentKeyform;
        final FakeForm currentKeyformClone;
        final FakeForm interpolatedFormClone;

        public FakeCacheEntry(
                final String guid,
                final FakeForm currentKeyform,
                final FakeForm currentKeyformClone,
                final FakeForm interpolatedFormClone) {
            this.guid = guid;
            this.currentKeyform = currentKeyform;
            this.currentKeyformClone = currentKeyformClone;
            this.interpolatedFormClone = interpolatedFormClone;
        }
    }

    public static final class FakeControllableHandler {
        private final FakeControllable owner;
        boolean returnNullUndo;

        FakeControllableHandler(final FakeControllable owner) {
            this.owner = owner;
        }

        public FakeUndoable createUndo_forKeyformEdit(final String label) {
            if (returnNullUndo) {
                return null;
            }
            final boolean prevMutated = owner.mutated;
            final boolean prevOverwritten = owner.keyformOverwritten;
            return new FakeUndoable(label, () -> {
                owner.mutated = prevMutated;
                owner.keyformOverwritten = prevOverwritten;
            });
        }
    }

    public static final class FakeModelSource {
        int updateCount;
        final List<FakeControllable> registeredObjects = new ArrayList<>();

        public void updateModelInstances() {
            updateCount++;
            // Recompute published world transforms top-down for any registered objects
            for (final FakeControllable obj : registeredObjects) {
                obj.publishedWorldTransform = computeWorldTransform(obj);
            }
        }

        private static String computeWorldTransform(final FakeControllable obj) {
            final String local = obj.currentKeyform != null && !obj.currentKeyform.lastAppliedPoints.isEmpty()
                    ? obj.currentKeyform.lastAppliedPoints.get(0)
                    : obj.guid;
            final FakeControllable parent = obj.parentDeformer;
            if (parent == null) {
                return obj.guid + ":" + local;
            }
            return obj.guid + ":" + computeWorldTransform(parent);
        }
    }

    public static final class FakeControllableSource {
        private final FakeControllable owner;
        private final FakeControllableHandler handler;
        FakeModelSource modelSource = new FakeModelSource();

        FakeControllableSource(final FakeControllable owner, final FakeControllableHandler handler) {
            this.owner = owner;
            this.handler = handler;
        }

        public FakeControllableHandler getHandler() {
            return handler;
        }

        public FakeModelSource getModelSource() {
            return modelSource;
        }

        public Iterable<FakeControllableSource> getAllParentDeformers() {
            final List<FakeControllableSource> ancestors = new ArrayList<>();
            FakeControllable cursor = owner.parentDeformer;
            while (cursor != null) {
                ancestors.add(cursor.source);
                cursor = cursor.parentDeformer;
            }
            return ancestors;
        }
    }

    public static class FakeControllable {
        final String guid;
        final FakeForm form;
        FakeForm currentKeyform;
        FakeForm interpolatedForm;
        final float[] weights;
        final FakeControllableHandler handler;
        final FakeControllableSource source;
        FakeControllable parentDeformer;
        String publishedWorldTransform = "root";
        boolean morphTargetCopy;
        boolean mutated;
        boolean keyformOverwritten;

        FakeControllable(final String guid, final List<String> points, final float[] weights) {
            this.guid = guid;
            this.form = new FakeForm(points);
            this.currentKeyform = new FakeForm(points, this);
            this.interpolatedForm = new FakeForm(points);
            this.weights = weights;
            this.handler = new FakeControllableHandler(this);
            this.source = new FakeControllableSource(this, handler);
        }

        void setParentDeformer(final FakeControllable parent) {
            this.parentDeformer = parent;
        }

        public FakeForm getCalculatedForm() {
            return form;
        }

        public String getGuid() {
            return guid;
        }

        public FakeForm getCurrentKeyform() {
            return currentKeyform;
        }

        public FakeForm getInterpolatedForm() {
            return interpolatedForm;
        }

        public FakeControllableSource getSource() {
            return source;
        }
    }

    public static final class FakeArtMesh extends FakeControllable {
        FakeArtMesh(final String guid, final List<String> points, final float[] weights) {
            super(guid, points, weights);
        }
    }

    public static final class FakeArtPath extends FakeControllable {
        FakeArtPath(final String guid, final List<String> points, final float[] weights) {
            super(guid, points, weights);
        }
    }

    public static final class FakeWarpDeformer extends FakeControllable {
        FakeWarpDeformer(final String guid, final List<String> points, final float[] weights) {
            super(guid, points, weights);
        }
    }

    public static final class FakeRotationDeformer extends FakeControllable {
        FakeRotationDeformer(final String guid, final List<String> points, final float[] weights) {
            super(guid, points, weights);
        }
    }

    public static final class FakePart extends FakeControllable {
        FakePart(final String guid, final List<String> points, final float[] weights) {
            super(guid, points, weights);
        }
    }

    public static final class FakeAlias extends FakeControllable {
        FakeAlias(final String guid, final List<String> points, final float[] weights) {
            super(guid, points, weights);
        }
    }

    public static final class FakeForm {
        final List<String> points;
        private final FakeControllable owner;
        int interpolateCalls;
        int applyBlendingCalls;
        float lastBlendWeight;
        FakePasteOption lastOption;
        List<String> lastAppliedPoints = List.of();
        boolean failOnApplyBlending;

        FakeForm(final List<String> points) {
            this(points, null);
        }

        FakeForm(final List<String> points, final FakeControllable owner) {
            this.points = List.copyOf(points);
            this.owner = owner;
        }

        public List<String> getAllPointRef() {
            return points;
        }

        public void interpolate(final Object other, final float weight) {
            interpolateCalls++;
        }

        public void applyBlending(
                final FakeForm sourceForm,
                final float weight,
                final float[] weights,
                final FakePasteOption option,
                final FakeForm baseForm) {
            if (failOnApplyBlending) {
                throw new IllegalStateException("Simulated applyBlending failure");
            }
            applyBlendingCalls++;
            lastBlendWeight = weight;
            lastOption = option;
            lastAppliedPoints = List.copyOf(sourceForm.points);
            if (owner != null) {
                owner.mutated = true;
            }
        }
    }

    public enum FakeMirrorAxis {
        NONE,
        VERTICAL,
        HORIZONTAL
    }

    public static class FakePasteItem {
        final String name;
        final boolean enabled;
        final boolean hasPointPropertyFlag;
        final boolean isPointProperty;
        final FakeMirrorAxis axis;
        final float axisPosition;
        final boolean adjustOrder;
        final boolean reflectAngle;

        FakePasteItem(
                final String name,
                final boolean enabled,
                final boolean hasPointPropertyFlag,
                final boolean isPointProperty,
                final FakeMirrorAxis axis,
                final float axisPosition,
                final boolean adjustOrder,
                final boolean reflectAngle) {
            this.name = name;
            this.enabled = enabled;
            this.hasPointPropertyFlag = hasPointPropertyFlag;
            this.isPointProperty = isPointProperty;
            this.axis = axis;
            this.axisPosition = axisPosition;
            this.adjustOrder = adjustOrder;
            this.reflectAngle = reflectAngle;
        }
    }

    public static final class FakePlainItemV52 extends FakePasteItem {
        public FakePlainItemV52(final String name, final boolean enabled) {
            super(name, enabled, false, false, FakeMirrorAxis.NONE, 0.0f, false, false);
        }
    }

    public static final class FakeAngleItemV52 extends FakePasteItem {
        public FakeAngleItemV52(final String name, final boolean enabled, final boolean reflectAngle) {
            super(name, enabled, false, false, FakeMirrorAxis.NONE, 0.0f, false, reflectAngle);
        }
    }

    public static final class FakePositionItemV52 extends FakePasteItem {
        public FakePositionItemV52(
                final String name,
                final boolean enabled,
                final FakeMirrorAxis axis,
                final float axisPosition,
                final boolean adjustOrder) {
            super(name, enabled, false, false, axis, axisPosition, adjustOrder, false);
        }
    }

    public static final class FakePlainItemV53 extends FakePasteItem {
        public FakePlainItemV53(final String name, final boolean enabled, final boolean isPointProperty) {
            super(name, enabled, true, isPointProperty, FakeMirrorAxis.NONE, 0.0f, false, false);
        }
    }

    public static final class FakeAngleItemV53 extends FakePasteItem {
        public FakeAngleItemV53(
                final String name, final boolean enabled, final boolean isPointProperty, final boolean reflectAngle) {
            super(name, enabled, true, isPointProperty, FakeMirrorAxis.NONE, 0.0f, false, reflectAngle);
        }
    }

    public static final class FakePositionItemV53 extends FakePasteItem {
        public FakePositionItemV53(
                final String name,
                final boolean enabled,
                final boolean isPointProperty,
                final FakeMirrorAxis axis,
                final float axisPosition,
                final boolean adjustOrder) {
            super(name, enabled, true, isPointProperty, axis, axisPosition, adjustOrder, false);
        }
    }

    public static final class FakePasteOption {
        static int constructedCount;
        final List<FakePasteItem> items;
        boolean nonMorphDisabled;
        int disableNonMorphCalls;

        @SuppressWarnings("unchecked")
        public FakePasteOption(final List<?> items) {
            constructedCount++;
            this.items = List.copyOf((List<FakePasteItem>) items);
        }

        public boolean hasMirror() {
            for (final FakePasteItem item : items) {
                if (item.enabled && item.axis != FakeMirrorAxis.NONE) {
                    return true;
                }
            }
            return false;
        }

        public void disableNonMorph() {
            disableNonMorphCalls++;
            nonMorphDisabled = true;
        }

        FakePasteItem item(final String name) {
            return items.stream()
                    .filter(i -> i.name.equals(name))
                    .findFirst()
                    .orElseThrow(() -> new AssertionError("Missing paste item: " + name));
        }
    }

    public static final class FakeCopyData {
        static FakeCopyData lastCreated;
        private final FakeForm form;
        private final float[] weights;
        private final boolean morphTarget;
        int getFormCalls;
        int getMirroredFormCalls;
        int getWeightsForOptionCalls;

        FakeCopyData(final FakeForm form, final float[] weights, final boolean morphTarget) {
            this.form = form;
            this.weights = weights;
            this.morphTarget = morphTarget;
            lastCreated = this;
        }

        public float[] weightList() {
            return weights;
        }

        public FakeForm getForm() {
            getFormCalls++;
            return form;
        }

        public boolean isMorphTarget() {
            return morphTarget;
        }

        public FakeForm getMirroredForm(final FakePasteOption option, final FakeControllable target) {
            getMirroredFormCalls++;
            if (target != null && target.parentDeformer != null) {
                final String parentWorld = target.parentDeformer.publishedWorldTransform;
                final List<String> mirrored = new ArrayList<>(form.points.size());
                for (final String p : form.points) {
                    mirrored.add(p + "@parent=" + parentWorld);
                }
                return new FakeForm(mirrored);
            }
            return new FakeForm(form.points);
        }

        public float[] getWeightsForOption(final FakePasteOption option) {
            getWeightsForOptionCalls++;
            return weights;
        }
    }

    public static final class FakeCopyUtil {
        public static FakeCopyUtil instance;
        static boolean nextIsMorphTarget;
        int v50Calls;
        int v52Calls;
        List<FakeForm> lastV50BaseForms = List.of();
        List<FakeCacheEntry> lastV52CacheEntries = List.of();
        float lastV52Weight;
        boolean lastV52Overwrite;

        public FakeCopyData copyOne(final FakeControllable target) {
            return new FakeCopyData(target.form, target.weights, nextIsMorphTarget || target.morphTargetCopy);
        }

        public void blendPaste(
                final List<?> copyDataList, final float weight, final List<?> targetList, final List<?> baseFormList) {
            v50Calls++;
            final List<FakeForm> captured = new ArrayList<>(targetList.size());
            for (int i = 0; i < targetList.size(); i++) {
                // Mirrors Cubism 5.0-5.1 unconditional List.get(i) contract.
                final FakeForm baseForm = (FakeForm) baseFormList.get(i);
                if (baseForm == null) {
                    throw new NullPointerException("baseForm[" + i + "] is null");
                }
                captured.add(baseForm);
                ((FakeControllable) targetList.get(i)).mutated = true;
            }
            lastV50BaseForms = List.copyOf(captured);
        }

        public void applyMap(
                final Map<?, ?> map, final float weight, final List<?> cacheEntries, final boolean overwriteKeyform) {
            v52Calls++;
            lastV52Weight = weight;
            lastV52Overwrite = overwriteKeyform;
            final List<FakeCacheEntry> entries = new ArrayList<>(cacheEntries.size());
            final Map<String, FakeCacheEntry> byGuid = new LinkedHashMap<>();
            for (final Object entryObj : cacheEntries) {
                final FakeCacheEntry entry = (FakeCacheEntry) entryObj;
                entries.add(entry);
                byGuid.put(entry.guid, entry);
            }
            lastV52CacheEntries = List.copyOf(entries);
            for (final Object key : map.keySet()) {
                final FakeControllable target = (FakeControllable) key;
                final FakeCacheEntry entry = byGuid.get(target.guid);
                if (entry == null) {
                    continue;
                }
                target.mutated = true;
                if (overwriteKeyform && entry.currentKeyform != null && entry.currentKeyformClone != null) {
                    target.keyformOverwritten = true;
                }
            }
        }
    }

    public static final class FakeConstraintSet {
        final List<FakeConstraint> constraints;
        int clearCount;
        int removeAllCount;
        int addedCount;
        int rejectedCount;
        boolean returnNullUndo;

        FakeConstraintSet(final List<FakeConstraint> constraints) {
            this.constraints = constraints;
        }

        public List<FakeConstraint> getConstraints() {
            return constraints;
        }

        public void clear() {
            clearCount++;
            if (constraints != null) {
                constraints.clear();
            }
        }

        public void remove(final Iterable<?> toRemove) {
            removeAllCount++;
            if (constraints == null || toRemove == null) {
                return;
            }
            for (final Object item : toRemove) {
                constraints.remove(item);
            }
        }

        public boolean tryAdd(
                final Object morphParam,
                final Object constraintParam,
                final float constraintValue,
                final float blendWeight) {
            if (constraints != null) {
                for (final FakeConstraint existing : constraints) {
                    if (existing.morphParam.equals(morphParam)
                            && existing.constraintParam.equals(constraintParam)
                            && existing.constraintValue - 0.001f <= constraintValue
                            && constraintValue <= existing.constraintValue + 0.001f) {
                        rejectedCount++;
                        return false;
                    }
                }
                constraints.add(new FakeConstraint(
                        String.valueOf(morphParam), String.valueOf(constraintParam), constraintValue, blendWeight));
            }
            addedCount++;
            return true;
        }

        public FakeUndoable createUndo(final String label) {
            if (returnNullUndo) {
                return null;
            }
            final List<FakeConstraint> snapshot = constraints == null ? List.of() : List.copyOf(constraints);
            return new FakeUndoable(label, () -> {
                if (constraints != null) {
                    constraints.clear();
                    constraints.addAll(snapshot);
                }
            });
        }
    }

    public record FakeConstraint(Object morphParam, Object constraintParam, float constraintValue, float blendWeight) {

        FakeConstraint(final String name) {
            this(name.startsWith("morph:") ? name : "morph:" + name, "constraint:" + name, 1.0f, 0.5f);
        }
    }
}
