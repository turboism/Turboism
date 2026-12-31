package dev.turboism.adapter.cubism.shapecopypaste;

import static org.junit.jupiter.api.Assertions.*;

import dev.turboism.sdk.cubism.shapecopypaste.ShapeCopyPasteService.*;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;

final class VerifiedShapeCopyPasteServiceTest {

    private static final VerifiedShapeCopyPasteService.UiRunner DIRECT_RUNNER =
            new VerifiedShapeCopyPasteService.UiRunner() {
                @Override
                public <T> T run(final String label, final java.util.function.Supplier<T> work) {
                    return work.get();
                }
            };

    @Test
    void copyAndBlendPasteSingleAtomicUndoAcrossAllVersions() {
        for (final String version : List.of("5.0.00", "5.2.00", "5.3.05")) {
            final FakeBridge bridge = new FakeBridge(version);
            bridge.addObject("MeshA", ShapeObjectKind.ART_MESH, 12, 0, "shape-A");
            bridge.addObject("MeshB", ShapeObjectKind.ART_MESH, 12, 0, "shape-B");
            final VerifiedShapeCopyPasteService service = new VerifiedShapeCopyPasteService(bridge, DIRECT_RUNNER);

            final ShapeCopySnapshot snapshot = service.copyShapes(List.of("MeshA"));
            assertEquals(version, snapshot.cubismVersion());
            assertEquals(1, snapshot.entries().size());
            assertEquals("MeshA", snapshot.entries().get(0).objectId());

            final ShapeCopyPasteResult result =
                    service.blendPaste(new ShapeBlendPasteRequest(snapshot.sessionId(), List.of("MeshB"), 0.6f, true));
            assertTrue(result.executed());
            assertEquals(Status.EXECUTED, result.status());
            assertEquals(List.of("MeshB"), result.affectedObjectIds());
            assertEquals(0.6f, result.appliedWeight(), 1e-5f);
            assertTrue(result.overwriteKeyform());
            assertEquals(1, bridge.undoStack.size());
            assertEquals("shape-A@0.6:overwrite=true", bridge.currentShape.get("MeshB"));

            // Single Undo restores original state completely
            bridge.undoLast();
            assertEquals("shape-B", bridge.currentShape.get("MeshB"));
            assertTrue(service.releaseSession(snapshot.sessionId()));
            assertFalse(service.releaseSession(snapshot.sessionId()));
        }
    }

    @Test
    void mappedPasteSupportedOn52And53AndRejectedOn50() {
        final FakeBridge bridge50 = new FakeBridge("5.0.00");
        bridge50.addObject("MeshA", ShapeObjectKind.ART_MESH, 10, 0, "A");
        bridge50.addObject("MeshB", ShapeObjectKind.ART_MESH, 10, 0, "B");
        final VerifiedShapeCopyPasteService svc50 = new VerifiedShapeCopyPasteService(bridge50, DIRECT_RUNNER);
        final ShapeCopySnapshot snap50 = svc50.copyShapes(List.of("MeshA"));
        final ShapeCopyPasteResult res50 = svc50.mappedPaste(new ShapeMappedPasteRequest(
                snap50.sessionId(), List.of(new ShapeMappedPastePair("MeshA", "MeshB")), 0.5f, false));
        assertEquals(Status.UNSUPPORTED_VERSION, res50.status());
        assertEquals("B", bridge50.currentShape.get("MeshB"));
        assertTrue(bridge50.undoStack.isEmpty());

        final FakeBridge bridge53 = new FakeBridge("5.3.05");
        bridge53.addObject("MeshA", ShapeObjectKind.ART_MESH, 10, 0, "A");
        bridge53.addObject("MeshB", ShapeObjectKind.ART_MESH, 10, 0, "B");
        bridge53.addObject("PartA", ShapeObjectKind.PART, 0, 0, "PA");
        bridge53.addObject("PartB", ShapeObjectKind.PART, 0, 0, "PB");
        bridge53.addObject("AliasA", ShapeObjectKind.ALIAS, 0, 0, "AA");
        bridge53.addObject("AliasB", ShapeObjectKind.ALIAS, 0, 0, "AB");
        final VerifiedShapeCopyPasteService svc53 = new VerifiedShapeCopyPasteService(bridge53, DIRECT_RUNNER);
        final ShapeCopySnapshot snap53 = svc53.copyShapes(List.of("MeshA", "PartA", "AliasA"));
        assertEquals(3, snap53.entries().size());
        final ShapeCopyPasteResult res53 = svc53.mappedPaste(new ShapeMappedPasteRequest(
                snap53.sessionId(),
                List.of(
                        new ShapeMappedPastePair("MeshA", "MeshB"),
                        new ShapeMappedPastePair("PartA", "PartB"),
                        new ShapeMappedPastePair("AliasA", "AliasB")),
                0.8f,
                true));
        assertTrue(res53.executed());
        assertEquals(List.of("MeshB", "PartB", "AliasB"), res53.affectedObjectIds());
        assertEquals(1, bridge53.undoStack.size());
    }

    @Test
    void constraintPasteSupportedOn53AndRejectedOnLowerVersions() {
        for (final String lower : List.of("5.0.00", "5.2.00")) {
            final FakeBridge bridge = new FakeBridge(lower);
            bridge.addObject("WarpA", ShapeObjectKind.WARP_DEFORMER, 4, 0, "WA");
            bridge.addObject("WarpB", ShapeObjectKind.WARP_DEFORMER, 4, 0, "WB");
            final VerifiedShapeCopyPasteService svc = new VerifiedShapeCopyPasteService(bridge, DIRECT_RUNNER);
            final ShapeCopyPasteResult res =
                    svc.constraintPaste(new ShapeConstraintPasteRequest("WarpA", List.of("WarpB"), true));
            assertEquals(Status.UNSUPPORTED_VERSION, res.status());
        }

        final FakeBridge bridge53 = new FakeBridge("5.3.05");
        bridge53.addObject("WarpA", ShapeObjectKind.WARP_DEFORMER, 4, 0, "WA");
        bridge53.addObject("WarpB", ShapeObjectKind.WARP_DEFORMER, 4, 0, "WB");
        bridge53.constraints.put("WarpA", new ArrayList<>(List.of("C1", "C2")));
        bridge53.constraints.put("WarpB", new ArrayList<>(List.of("OLD")));
        final VerifiedShapeCopyPasteService svc53 = new VerifiedShapeCopyPasteService(bridge53, DIRECT_RUNNER);
        final ShapeCopyPasteResult res53 =
                svc53.constraintPaste(new ShapeConstraintPasteRequest("WarpA", List.of("WarpB"), true));
        assertTrue(res53.executed());
        assertEquals(List.of("C1", "C2"), bridge53.constraints.get("WarpB"));
        assertEquals(1, bridge53.undoStack.size());
        bridge53.undoLast();
        assertEquals(List.of("OLD"), bridge53.constraints.get("WarpB"));
    }

    @Test
    void rejectsCanvasEditingAndTypeAndTopologyMismatchWithoutMutatingState() {
        final FakeBridge bridge = new FakeBridge("5.3.05");
        bridge.addObject("Mesh12", ShapeObjectKind.ART_MESH, 12, 0, "M12");
        bridge.addObject("Mesh16", ShapeObjectKind.ART_MESH, 16, 0, "M16");
        bridge.addObject("Warp4", ShapeObjectKind.WARP_DEFORMER, 4, 0, "W4");
        final VerifiedShapeCopyPasteService svc = new VerifiedShapeCopyPasteService(bridge, DIRECT_RUNNER);

        final ShapeCopySnapshot snap = svc.copyShapes(List.of("Mesh12"));

        // Kind mismatch
        final ShapeCopyPasteResult kindMismatch =
                svc.blendPaste(new ShapeBlendPasteRequest(snap.sessionId(), List.of("Warp4"), 0.5f, false));
        assertEquals(Status.TYPE_MISMATCH, kindMismatch.status());
        assertEquals("W4", bridge.currentShape.get("Warp4"));

        // Topology vertex count mismatch
        final ShapeCopyPasteResult topoMismatch =
                svc.blendPaste(new ShapeBlendPasteRequest(snap.sessionId(), List.of("Mesh16"), 0.5f, false));
        assertEquals(Status.TYPE_MISMATCH, topoMismatch.status());
        assertEquals("M16", bridge.currentShape.get("Mesh16"));

        // Canvas editing guard
        bridge.canvasEditing = true;
        assertThrows(IllegalStateException.class, () -> svc.copyShapes(List.of("Mesh12")));
        assertThrows(IllegalStateException.class, () -> svc.updatePasteBlendSettings(true, 0.5f));
        final ShapeCopyPasteResult editingBlend =
                svc.blendPaste(new ShapeBlendPasteRequest(snap.sessionId(), List.of("Mesh12"), 0.5f, false));
        assertEquals(Status.INVALID_STATE, editingBlend.status());
        assertTrue(bridge.undoStack.isEmpty());
    }

    @Test
    void pasteBlendSettingsWriteReadbackAndRollbackOnFailure() {
        final FakeBridge bridge = new FakeBridge("5.3.05");
        final VerifiedShapeCopyPasteService svc = new VerifiedShapeCopyPasteService(bridge, DIRECT_RUNNER);

        final PasteBlendSettingsSnapshot updated = svc.updatePasteBlendSettings(true, 0.42f);
        assertTrue(updated.overwriteKeyform());
        assertEquals(0.42f, updated.blendWeight(), 1e-5f);
        assertTrue(updated.readbackVerified());

        bridge.failNextSettingsWrite = true;
        assertThrows(IllegalStateException.class, () -> svc.updatePasteBlendSettings(false, 0.99f));
        final PasteBlendSettingsSnapshot afterRollback = svc.pasteBlendSettings();
        assertTrue(afterRollback.overwriteKeyform());
        assertEquals(0.42f, afterRollback.blendWeight(), 1e-5f);
    }

    @Test
    void selectiveFilterAndMirrorFailClosedOnV50AndSucceedOnV52Plus() {
        final ShapePasteAttributeFilter positionsOnly = new ShapePasteAttributeFilter(
                true, false, false, false, false, false, false, false, false, false, false);
        final ShapeMirrorPasteConfig mirrorH =
                new ShapeMirrorPasteConfig(true, MirrorAxis.HORIZONTAL, 0.0f, true, false);

        for (final String legacy : List.of("5.0.00", "5.1.03")) {
            final FakeBridge bridge50 = new FakeBridge(legacy);
            bridge50.addObject("MeshA", ShapeObjectKind.ART_MESH, 10, 0, "A");
            bridge50.addObject("MeshB", ShapeObjectKind.ART_MESH, 10, 0, "B");
            final VerifiedShapeCopyPasteService svc50 = new VerifiedShapeCopyPasteService(bridge50, DIRECT_RUNNER);
            final ShapeCopySnapshot snap50 = svc50.copyShapes(List.of("MeshA"));

            final ShapeCopyPasteResult filteredRes = svc50.blendPaste(new ShapeBlendPasteRequest(
                    snap50.sessionId(),
                    List.of("MeshB"),
                    0.5f,
                    false,
                    positionsOnly,
                    ShapeMirrorPasteConfig.disabled()));
            assertEquals(Status.UNSUPPORTED_VERSION, filteredRes.status());
            assertTrue(bridge50.undoStack.isEmpty());
            assertEquals("B", bridge50.currentShape.get("MeshB"));

            final ShapeCopyPasteResult mirroredRes = svc50.blendPaste(new ShapeBlendPasteRequest(
                    snap50.sessionId(), List.of("MeshB"), 0.5f, false, ShapePasteAttributeFilter.all(), mirrorH));
            assertEquals(Status.UNSUPPORTED_VERSION, mirroredRes.status());
            assertTrue(bridge50.undoStack.isEmpty());
            assertEquals("B", bridge50.currentShape.get("MeshB"));
        }

        for (final String modern : List.of("5.2.00", "5.3.05")) {
            final FakeBridge bridge = new FakeBridge(modern);
            bridge.addObject("MeshA", ShapeObjectKind.ART_MESH, 10, 0, "A");
            bridge.addObject("MeshB", ShapeObjectKind.ART_MESH, 10, 0, "B");
            final VerifiedShapeCopyPasteService svc = new VerifiedShapeCopyPasteService(bridge, DIRECT_RUNNER);
            final ShapeCopySnapshot snap = svc.copyShapes(List.of("MeshA"));

            final ShapeCopyPasteResult res = svc.blendPaste(new ShapeBlendPasteRequest(
                    snap.sessionId(), List.of("MeshB"), 0.75f, true, positionsOnly, mirrorH));
            assertTrue(res.executed());
            assertEquals(Status.EXECUTED, res.status());
            assertEquals(1, bridge.undoStack.size());
        }
    }

    private static final class FakeBridge implements ShapeCopyPasteHostBridge {
        private final String version;
        private final Map<String, ResolvedObject> objects = new LinkedHashMap<>();
        private final Map<String, String> currentShape = new LinkedHashMap<>();
        private final Map<String, List<String>> constraints = new LinkedHashMap<>();
        private final List<Runnable> undoStack = new ArrayList<>();
        private boolean canvasEditing;
        private boolean overwriteKeyform;
        private float blendWeight = 1.0f;
        private boolean failNextSettingsWrite;

        FakeBridge(final String version) {
            this.version = version;
        }

        void addObject(
                final String id,
                final ShapeObjectKind kind,
                final int vertices,
                final int weights,
                final String initialShape) {
            objects.put(id, new ResolvedObject(id, kind, new Object(), vertices, weights));
            currentShape.put(id, initialShape);
            constraints.put(id, new ArrayList<>());
        }

        void undoLast() {
            if (!undoStack.isEmpty()) {
                undoStack.remove(undoStack.size() - 1).run();
            }
        }

        @Override
        public String cubismVersion() {
            return version;
        }

        @Override
        public boolean supportsMappedPaste() {
            return version.compareTo("5.2.00") >= 0;
        }

        @Override
        public boolean supportsConstraintPaste() {
            return version.compareTo("5.3.00") >= 0;
        }

        @Override
        public boolean isCanvasEditing() {
            return canvasEditing;
        }

        @Override
        public Optional<ResolvedObject> findObject(final String objectId) {
            return Optional.ofNullable(objects.get(objectId));
        }

        @Override
        public CapturedShape captureShape(final ResolvedObject source) {
            return new CapturedShape(source, currentShape.get(source.objectId()));
        }

        @Override
        public void applyBlendPaste(
                final List<Map.Entry<CapturedShape, ResolvedObject>> pairs,
                final float weight,
                final boolean overwrite,
                final String undoLabel) {
            final Map<String, String> previous = new LinkedHashMap<>();
            for (final Map.Entry<CapturedShape, ResolvedObject> pair : pairs) {
                final String targetId = pair.getValue().objectId();
                previous.put(targetId, currentShape.get(targetId));
                currentShape.put(targetId, pair.getKey().hostCopyData() + "@" + weight + ":overwrite=" + overwrite);
            }
            undoStack.add(() -> currentShape.putAll(previous));
        }

        @Override
        public void applyMappedPaste(
                final List<Map.Entry<CapturedShape, ResolvedObject>> pairs,
                final float weight,
                final boolean overwrite,
                final String undoLabel) {
            applyBlendPaste(pairs, weight, overwrite, undoLabel);
        }

        @Override
        public void applyConstraintPaste(
                final ResolvedObject source,
                final List<ResolvedObject> targets,
                final boolean overwriteExisting,
                final String undoLabel) {
            final List<String> srcList = List.copyOf(constraints.getOrDefault(source.objectId(), List.of()));
            final Map<String, List<String>> previous = new LinkedHashMap<>();
            for (final ResolvedObject target : targets) {
                final String tid = target.objectId();
                previous.put(tid, new ArrayList<>(constraints.getOrDefault(tid, List.of())));
                final List<String> next = overwriteExisting
                        ? new ArrayList<>(srcList)
                        : new ArrayList<>(constraints.getOrDefault(tid, List.of()));
                if (!overwriteExisting) {
                    next.addAll(srcList);
                }
                constraints.put(tid, next);
            }
            undoStack.add(() -> constraints.putAll(previous));
        }

        @Override
        public PasteBlendSettingsSnapshot readPasteBlendSettings() {
            return new PasteBlendSettingsSnapshot(overwriteKeyform, blendWeight, true, version);
        }

        @Override
        public PasteBlendSettingsSnapshot writePasteBlendSettings(final boolean overwrite, final float weight) {
            final boolean prevOverwrite = this.overwriteKeyform;
            final float prevWeight = this.blendWeight;
            this.overwriteKeyform = overwrite;
            this.blendWeight = weight;
            if (failNextSettingsWrite) {
                failNextSettingsWrite = false;
                this.overwriteKeyform = prevOverwrite;
                this.blendWeight = prevWeight;
                throw new IllegalStateException("Simulated readback mismatch");
            }
            return new PasteBlendSettingsSnapshot(this.overwriteKeyform, this.blendWeight, true, version);
        }
    }
}
