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
import dev.turboism.mapping.verification.StaticSelector;
import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.shapecopypaste.ShapeCopyPasteService.PasteBlendSettingsSnapshot;
import dev.turboism.sdk.cubism.shapecopypaste.ShapeCopyPasteService.ShapeBlendPasteRequest;
import dev.turboism.sdk.cubism.shapecopypaste.ShapeCopyPasteService.ShapeConstraintPasteRequest;
import dev.turboism.sdk.cubism.shapecopypaste.ShapeCopyPasteService.ShapeCopyPasteResult;
import dev.turboism.sdk.cubism.shapecopypaste.ShapeCopyPasteService.ShapeCopySnapshot;
import dev.turboism.sdk.cubism.shapecopypaste.ShapeCopyPasteService.ShapeMappedPastePair;
import dev.turboism.sdk.cubism.shapecopypaste.ShapeCopyPasteService.ShapeMappedPasteRequest;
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
        final FakeConstraintSet dstSet1 = new FakeConstraintSet(
                new ArrayList<>(List.of(new FakeConstraint("morphA", "paramX", 0.5000f, 0.2f))));
        final FakeConstraintSet dstSet2 = new FakeConstraintSet(
                new ArrayList<>(List.of(new FakeConstraint("morphA", "paramX", 0.5005f, 0.1f))));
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
        final FakeConstraintSet dstSet = new FakeConstraintSet(
                new ArrayList<>(List.of(new FakeConstraint("morphA", "paramX", 0.5f, 0.2f))));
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
                    resolver(cubismVersion, ShapeCopyPasteVerificationManifest.ADAPTER_SLICE_ID_V5_3, true, true),
                    modelingSession(cubismVersion));
        }

        VerifiedShapeCopyPasteService service(final String cubismVersion) {
            return new VerifiedShapeCopyPasteService(bridge(cubismVersion), DIRECT_RUNNER);
        }

        VerifiedShapeCopyPasteService serviceV52(final String cubismVersion) {
            return new VerifiedShapeCopyPasteService(
                    new VerifiedShapeCopyPasteHostBridge(
                            resolver(
                                    cubismVersion,
                                    ShapeCopyPasteVerificationManifest.ADAPTER_SLICE_ID_V5_2,
                                    true,
                                    false),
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
                final String cubismVersion, final String sliceId, final boolean includeV52, final boolean includeV53) {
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
            }
            if (includeV53) {
                selectors.addAll(List.of(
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

    public static final class FakeControllableSource {
        private final FakeControllableHandler handler;

        FakeControllableSource(final FakeControllableHandler handler) {
            this.handler = handler;
        }

        public FakeControllableHandler getHandler() {
            return handler;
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
        boolean mutated;
        boolean keyformOverwritten;

        FakeControllable(final String guid, final List<String> points, final float[] weights) {
            this.guid = guid;
            this.form = new FakeForm(points);
            this.currentKeyform = new FakeForm(points);
            this.interpolatedForm = new FakeForm(points);
            this.weights = weights;
            this.handler = new FakeControllableHandler(this);
            this.source = new FakeControllableSource(handler);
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

        FakeForm(final List<String> points) {
            this.points = List.copyOf(points);
        }

        public List<String> getAllPointRef() {
            return points;
        }
    }

    public static final class FakeCopyData {
        private final float[] weights;

        FakeCopyData(final float[] weights) {
            this.weights = weights;
        }

        public float[] weightList() {
            return weights;
        }
    }

    public static final class FakeCopyUtil {
        public static FakeCopyUtil instance;
        int v50Calls;
        int v52Calls;
        List<FakeForm> lastV50BaseForms = List.of();
        List<FakeCacheEntry> lastV52CacheEntries = List.of();
        float lastV52Weight;
        boolean lastV52Overwrite;

        public FakeCopyData copyOne(final FakeControllable target) {
            return new FakeCopyData(target.weights);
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

    public record FakeConstraint(
            Object morphParam, Object constraintParam, float constraintValue, float blendWeight) {

        FakeConstraint(final String name) {
            this(name.startsWith("morph:") ? name : "morph:" + name, "constraint:" + name, 1.0f, 0.5f);
        }
    }
}
