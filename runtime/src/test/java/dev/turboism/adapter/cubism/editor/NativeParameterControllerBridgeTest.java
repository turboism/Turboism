package dev.turboism.adapter.cubism.editor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.editor.bridge.*;
import dev.turboism.adapter.cubism.editor.bridge.NativeParameterControllerBridge;
import dev.turboism.adapter.cubism.editor.physics.PhysicsAuthoringRuntime;
import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.Color;
import dev.turboism.sdk.cubism.model.ParameterControllerAssessorMode;
import dev.turboism.sdk.cubism.model.ParameterControllerKind;
import dev.turboism.sdk.cubism.model.ParameterControllerPoint;
import dev.turboism.sdk.cubism.model.ParameterControllerPointKind;
import dev.turboism.sdk.cubism.model.ParameterControllerTargetTracking;
import dev.turboism.sdk.cubism.model.ParameterControllerTrianglePoint;
import dev.turboism.sdk.cubism.model.ParameterControllers;
import dev.turboism.sdk.cubism.model.Point2;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;

final class NativeParameterControllerBridgeTest {

    @Test
    void trackingWeightAndControllerSpecValidateInvariants() {
        final ParameterControllerTargetTracking valid = new ParameterControllerTargetTracking("target-guid-1", 50.0F);
        assertEquals("target-guid-1", valid.targetControllerGuid());
        assertEquals(50.0F, valid.weight());

        assertThrows(
                IllegalArgumentException.class, () -> new ParameterControllerTargetTracking("target-guid-1", -0.1F));
        assertThrows(
                IllegalArgumentException.class, () -> new ParameterControllerTargetTracking("target-guid-1", 100.1F));
        assertThrows(
                IllegalArgumentException.class,
                () -> new ParameterControllerTargetTracking("target-guid-1", Float.NaN));
        assertThrows(IllegalArgumentException.class, () -> new ParameterControllerTargetTracking("  ", 50.0F));

        final ParameterControllers.ControllerSpec spec = new ParameterControllers.ControllerSpec(
                null,
                "HeadAim",
                ParameterControllerKind.DIRECTION,
                true,
                List.of(new ParameterId("ParamAngleX"), new ParameterId("ParamAngleY")),
                valid);
        assertEquals("HeadAim", spec.name());
        assertEquals(ParameterControllerKind.DIRECTION, spec.kind());

        assertThrows(
                IllegalArgumentException.class,
                () -> new ParameterControllers.ControllerSpec(
                        "   ", "HeadAim", ParameterControllerKind.SINGLE_POINT, false, List.of(), null));
        assertThrows(
                IllegalArgumentException.class,
                () -> new ParameterControllers.ControllerSpec(
                        null, "   ", ParameterControllerKind.SINGLE_POINT, false, List.of(), null));
    }

    @Test
    void failsClosedWhenParameterControllerCapabilityIsNotAuthorized() {
        final VerifiedMemberResolver resolver = TestVerifiedResolvers.create(
                "5.3.05",
                "fixture",
                Set.of("cubism.editor-model.objects.read"),
                Map.of("cubism.editor-model.objects.read", List.of("cubism.editor-model.objects.read.dummy")),
                List.of(EditorTestFixtures.method(
                        "cubism.editor-model.objects.read.dummy", Object.class, "toString", "()Ljava/lang/String;")),
                NativeParameterControllerBridgeTest.class.getClassLoader());
        final EditorDocumentReadAccess access = new EditorDocumentReadAccess(resolver, (id, m) -> {}, null, null);
        assertThrows(
                UnsupportedOperationException.class,
                () -> access.parameterControllers("model-1", new Object(), new Object()));
    }

    @Test
    void calculationOrderAndPreviewBakeRecordsValidateInvariants() {
        final ParameterControllers.CalculationOrderEntry entry =
                new ParameterControllers.CalculationOrderEntry("track-1", "head-1", List.of("head-1"), true);
        assertEquals("track-1", entry.trackGuid());
        assertEquals("head-1", entry.headControllerGuid());
        assertEquals(List.of("head-1"), entry.controllerGuids());
        assertEquals(true, entry.enabled());
        assertThrows(
                IllegalArgumentException.class,
                () -> new ParameterControllers.CalculationOrderEntry("  ", "head-1", List.of(), true));
        assertThrows(
                IllegalArgumentException.class,
                () -> new ParameterControllers.CalculationOrderEntry("track-1", "  ", List.of(), true));

        final ParameterControllers.CalculationOrderUpdate update =
                new ParameterControllers.CalculationOrderUpdate("head-1", false);
        assertEquals("head-1", update.headControllerGuid());
        assertEquals(false, update.enabled());
        assertThrows(IllegalArgumentException.class, () -> new ParameterControllers.CalculationOrderUpdate("  ", true));

        final ParameterControllers.PreviewBakeResult bakeResult =
                new ParameterControllers.PreviewBakeResult(2, List.of("head-1", "head-2"), true);
        assertEquals(2, bakeResult.bakedGroupCount());
        assertEquals(List.of("head-1", "head-2"), bakeResult.bakedHeadControllerGuids());
        assertEquals(true, bakeResult.succeeded());
        assertThrows(
                IllegalArgumentException.class, () -> new ParameterControllers.PreviewBakeResult(-1, List.of(), false));
    }

    @Test
    void cubism52ParameterControllerMethodsFailClosedOn51OrUnauthorizedResolver() {
        final VerifiedMemberResolver resolver51 = TestVerifiedResolvers.create(
                "5.1.03",
                "fixture",
                Set.of("cubism.editor-model.objects.read"),
                Map.of("cubism.editor-model.objects.read", List.of("cubism.editor-model.objects.read.dummy")),
                List.of(EditorTestFixtures.method(
                        "cubism.editor-model.objects.read.dummy", Object.class, "toString", "()Ljava/lang/String;")),
                NativeParameterControllerBridgeTest.class.getClassLoader());
        final Object doc = new Object();
        final Object src = new Object();
        assertThrows(
                UnsupportedOperationException.class,
                () -> NativeParameterControllerBridge.convertToLineController(
                        resolver51, (id, m) -> {}, null, "m1", doc, src, "p1", "p2"));
        assertThrows(
                UnsupportedOperationException.class,
                () -> NativeParameterControllerBridge.splitLineController(
                        resolver51, (id, m) -> {}, null, "m1", doc, src, "l1"));
        assertThrows(
                UnsupportedOperationException.class,
                () -> NativeParameterControllerBridge.reverseLineControllerDirection(
                        resolver51, (id, m) -> {}, null, "m1", doc, src, "l1"));
        assertThrows(
                UnsupportedOperationException.class,
                () -> NativeParameterControllerBridge.calculationOrder(resolver51, doc));
        assertThrows(
                UnsupportedOperationException.class,
                () -> NativeParameterControllerBridge.setCalculationOrder(
                        resolver51, (id, m) -> {}, null, "m1", doc, src, List.of()));
        assertThrows(
                UnsupportedOperationException.class,
                () -> NativeParameterControllerBridge.previewBake(
                        resolver51, (id, m) -> {}, null, null, "m1", doc, src));
        assertThrows(
                UnsupportedOperationException.class, () -> NativeParameterControllerBridge.listPoints(resolver51, doc));
        assertThrows(
                UnsupportedOperationException.class,
                () -> NativeParameterControllerBridge.upsertPoint(
                        resolver51,
                        (id, m) -> {},
                        null,
                        "m1",
                        doc,
                        src,
                        new ParameterControllers.PointSpec(
                                null, ParameterControllerPointKind.INSTANT_DRAG, null, null, new Point2(1f, 2f))));
        assertThrows(
                UnsupportedOperationException.class,
                () -> NativeParameterControllerBridge.movePoint(
                        resolver51,
                        (id, m) -> {},
                        null,
                        "m1",
                        doc,
                        src,
                        "pt-1",
                        new ParameterControllers.PointPosition(null, null, new Point2(3f, 4f))));
        assertThrows(
                UnsupportedOperationException.class,
                () -> NativeParameterControllerBridge.removePoint(
                        resolver51, (id, m) -> {}, null, "m1", doc, src, "pt-1"));
    }

    @Test
    void pointLifecycleArtMeshAndInstantDragWithUndoAndDanglingRefGuard() {
        final FakeParamCtrlHost host = new FakeParamCtrlHost();
        final VerifiedMemberResolver resolver = host.resolver();
        final List<String> commits = new ArrayList<>();
        final PhysicsAuthoringRuntime runtime = host.authoringRuntime(resolver, commits);

        // 1. Create an ArtMesh point
        final var tri = new ParameterControllerTrianglePoint(0, 0.25f, 1, 0.25f, 2, 0.5f);
        final String artMeshPtGuid = NativeParameterControllerBridge.upsertPoint(
                resolver,
                (id, m) -> {},
                runtime,
                "model-1",
                host.modelSource,
                host.model,
                new ParameterControllers.PointSpec(
                        null, ParameterControllerPointKind.ART_MESH, "ArtMeshFace", tri, new Point2(10f, 20f)));
        assertTrue(artMeshPtGuid != null && !artMeshPtGuid.isBlank());

        // 2. Create an InstantDrag point
        final String instantPtGuid = NativeParameterControllerBridge.upsertPoint(
                resolver,
                (id, m) -> {},
                runtime,
                "model-1",
                host.modelSource,
                host.model,
                new ParameterControllers.PointSpec(
                        null, ParameterControllerPointKind.INSTANT_DRAG, null, null, new Point2(30f, 40f)));
        assertTrue(instantPtGuid != null && !instantPtGuid.isBlank());

        // 3. List points and verify kinds, canUseEffector, triangle, drawableId, canvasPosition
        final List<ParameterControllerPoint> points =
                NativeParameterControllerBridge.listPoints(resolver, host.modelSource);
        assertEquals(2, points.size());
        final ParameterControllerPoint artPt = points.stream()
                .filter(p -> artMeshPtGuid.equals(p.pointGuid()))
                .findFirst()
                .orElseThrow();
        assertEquals(ParameterControllerPointKind.ART_MESH, artPt.kind());
        assertTrue(artPt.canUseEffector(), "ArtMeshParamCtrlPoint must report canUseEffector=true");
        assertEquals("ArtMeshFace", artPt.drawableId());
        assertEquals(tri, artPt.triangle());
        assertEquals(new Point2(10f, 20f), artPt.canvasPosition());

        final ParameterControllerPoint instantPt = points.stream()
                .filter(p -> instantPtGuid.equals(p.pointGuid()))
                .findFirst()
                .orElseThrow();
        assertEquals(ParameterControllerPointKind.INSTANT_DRAG, instantPt.kind());
        assertFalse(instantPt.canUseEffector(), "InstantDragEditPoint must report canUseEffector=false");
        assertEquals(new Point2(30f, 40f), instantPt.canvasPosition());

        // 4. Move both points and verify updated state & undo admission
        final var tri2 = new ParameterControllerTrianglePoint(1, 0.5f, 2, 0.25f, 3, 0.25f);
        NativeParameterControllerBridge.movePoint(
                resolver,
                (id, m) -> {},
                runtime,
                "model-1",
                host.modelSource,
                host.model,
                artMeshPtGuid,
                new ParameterControllers.PointPosition("ArtMeshHead", tri2, new Point2(12f, 22f)));
        assertFalse(host.lastEdit.undos.isEmpty());

        NativeParameterControllerBridge.movePoint(
                resolver,
                (id, m) -> {},
                runtime,
                "model-1",
                host.modelSource,
                host.model,
                instantPtGuid,
                new ParameterControllers.PointPosition(null, null, new Point2(35f, 45f)));
        assertFalse(host.lastEdit.undos.isEmpty());

        final List<ParameterControllerPoint> movedPoints =
                NativeParameterControllerBridge.listPoints(resolver, host.modelSource);
        final ParameterControllerPoint movedArt = movedPoints.stream()
                .filter(p -> artMeshPtGuid.equals(p.pointGuid()))
                .findFirst()
                .orElseThrow();
        assertEquals("ArtMeshHead", movedArt.drawableId());
        assertEquals(tri2, movedArt.triangle());
        assertEquals(new Point2(12f, 22f), movedArt.canvasPosition());

        final ParameterControllerPoint movedInstant = movedPoints.stream()
                .filter(p -> instantPtGuid.equals(p.pointGuid()))
                .findFirst()
                .orElseThrow();
        assertEquals(new Point2(35f, 45f), movedInstant.canvasPosition());

        // 5. Bind artMeshPtGuid to a SINGLE_POINT controller via pointGuids
        NativeParameterControllerBridge.upsertController(
                resolver,
                (id, m) -> {},
                runtime,
                "model-1",
                host.modelSource,
                host.model,
                new ParameterControllers.ControllerSpec(
                        null,
                        "FaceAim",
                        ParameterControllerKind.SINGLE_POINT,
                        false,
                        List.of(new ParameterId("ParamAngleX")),
                        null,
                        List.of(artMeshPtGuid),
                        List.of()));
        final var markers = NativeParameterControllerBridge.listControllers(resolver, host.modelSource);
        assertEquals(1, markers.size());
        assertEquals(List.of(artMeshPtGuid), markers.get(0).pointGuids());

        // 6. Attempt to remove referenced point -> must fail closed!
        assertThrows(
                IllegalStateException.class,
                () -> NativeParameterControllerBridge.removePoint(
                        resolver, (id, m) -> {}, runtime, "model-1", host.modelSource, host.model, artMeshPtGuid));

        // 7. Remove unreferenced instantPtGuid -> succeeds with undo
        NativeParameterControllerBridge.removePoint(
                resolver, (id, m) -> {}, runtime, "model-1", host.modelSource, host.model, instantPtGuid);
        assertEquals(
                1,
                NativeParameterControllerBridge.listPoints(resolver, host.modelSource)
                        .size());
        assertFalse(host.lastEdit.undos.isEmpty());

        // 8. Create a DIRECTION controller with inline points
        NativeParameterControllerBridge.upsertController(
                resolver,
                (id, m) -> {},
                runtime,
                "model-1",
                host.modelSource,
                host.model,
                new ParameterControllers.ControllerSpec(
                        null,
                        "HairLine",
                        ParameterControllerKind.DIRECTION,
                        false,
                        List.of(new ParameterId("ParamHair")),
                        null,
                        List.of(),
                        List.of(
                                new ParameterControllers.PointSpec(
                                        null,
                                        ParameterControllerPointKind.INSTANT_DRAG,
                                        null,
                                        null,
                                        new Point2(0f, 10f)),
                                new ParameterControllers.PointSpec(
                                        null,
                                        ParameterControllerPointKind.INSTANT_DRAG,
                                        null,
                                        null,
                                        new Point2(0f, -10f)))));
        final var afterLine = NativeParameterControllerBridge.listControllers(resolver, host.modelSource);
        assertEquals(2, afterLine.size());
        assertEquals(2, afterLine.get(1).pointGuids().size());
        assertEquals(
                3,
                NativeParameterControllerBridge.listPoints(resolver, host.modelSource)
                        .size());
    }

    @Test
    void upsertControllerCreatesEffectAttrsPersistsWeightAdmitsUndoAndReadsBackNormalizedGuid() {
        final FakeParamCtrlHost host = new FakeParamCtrlHost();
        final VerifiedMemberResolver resolver = host.resolver();
        final List<String> commits = new ArrayList<>();
        final PhysicsAuthoringRuntime runtime = host.authoringRuntime(resolver, commits);

        final var targetSpec = new ParameterControllers.ControllerSpec(
                null,
                "TargetCtrl",
                ParameterControllerKind.SINGLE_POINT,
                false,
                List.of(new ParameterId("ParamAngleX")),
                null);
        NativeParameterControllerBridge.upsertController(
                resolver, (id, m) -> {}, runtime, "model-1", host.modelSource, host.model, targetSpec);

        assertEquals(1, host.groupSet.markers.size());
        final String targetGuid = host.groupSet.markers.get(0).guid.value;
        assertEquals(1, host.groupEffect.attrs.size());
        assertEquals(1, host.calcOrderSet.refreshCalls);

        // Create second controller tracking target with custom weight 42.5
        final var followerSpec = new ParameterControllers.ControllerSpec(
                null,
                "FollowerCtrl",
                ParameterControllerKind.SINGLE_POINT,
                true,
                List.of(new ParameterId("ParamAngleY")),
                new ParameterControllerTargetTracking(targetGuid, 42.5f));
        NativeParameterControllerBridge.upsertController(
                resolver, (id, m) -> {}, runtime, "model-1", host.modelSource, host.model, followerSpec);

        assertEquals(2, host.groupSet.markers.size());
        final String followerGuid = host.groupSet.markers.get(1).guid.value;
        assertEquals(2, host.groupEffect.attrs.size());
        assertEquals(2, host.calcOrderSet.refreshCalls);

        // Verify weight was written to the prefixed group-effect attribute with SimpleUndo admitted
        final FakeAttr followerAttr = host.groupEffect.findAttrContaining(followerGuid);
        assertEquals(42.5, followerAttr.value);
        assertEquals(0, followerAttr.lastFrame);
        assertTrue(host.lastEdit.undos.stream()
                .anyMatch(u -> u instanceof FakeSimpleUndo su && su.target == followerAttr));

        // Verify listControllers reads back 42.5 despite attrId being prefixed ("ParamCtrlGroupBlend_" + guid)
        final var listed = NativeParameterControllerBridge.listControllers(resolver, host.modelSource);
        assertEquals(2, listed.size());
        final var followerMarker = listed.stream()
                .filter(m -> followerGuid.equals(m.guid()))
                .findFirst()
                .orElseThrow();
        assertTrue(followerMarker.targetTracking().isPresent());
        assertEquals(targetGuid, followerMarker.targetTracking().get().targetControllerGuid());
        assertEquals(42.5f, followerMarker.targetTracking().get().weight());

        // Update weight to 77.0 and verify SimpleUndo is admitted and read back
        final var updateSpec = new ParameterControllers.ControllerSpec(
                followerGuid,
                "FollowerCtrl",
                ParameterControllerKind.SINGLE_POINT,
                true,
                List.of(new ParameterId("ParamAngleY")),
                new ParameterControllerTargetTracking(targetGuid, 77.0f));
        NativeParameterControllerBridge.upsertController(
                resolver, (id, m) -> {}, runtime, "model-1", host.modelSource, host.model, updateSpec);

        assertEquals(77.0, followerAttr.value);
        assertTrue(host.lastEdit.undos.stream()
                .anyMatch(u -> u instanceof FakeSimpleUndo su && su.target == followerAttr));
        final var afterUpdate = NativeParameterControllerBridge.listControllers(resolver, host.modelSource);
        final var updatedFollower = afterUpdate.stream()
                .filter(m -> followerGuid.equals(m.guid()))
                .findFirst()
                .orElseThrow();
        assertEquals(77.0f, updatedFollower.targetTracking().orElseThrow().weight());
    }

    @Test
    void removeControllerCleansUpEffectAttrsAndRefreshesCalculationOrder() {
        final FakeParamCtrlHost host = new FakeParamCtrlHost();
        final VerifiedMemberResolver resolver = host.resolver();
        final List<String> commits = new ArrayList<>();
        final PhysicsAuthoringRuntime runtime = host.authoringRuntime(resolver, commits);

        NativeParameterControllerBridge.upsertController(
                resolver,
                (id, m) -> {},
                runtime,
                "model-1",
                host.modelSource,
                host.model,
                new ParameterControllers.ControllerSpec(
                        null, "Removable", ParameterControllerKind.SINGLE_POINT, false, List.of(), null));

        final String guid = host.groupSet.markers.get(0).guid.value;
        assertEquals(1, host.groupEffect.attrs.size());
        final int refreshesBeforeRemove = host.calcOrderSet.refreshCalls;

        NativeParameterControllerBridge.removeController(
                resolver, (id, m) -> {}, runtime, "model-1", host.modelSource, host.model, guid);

        assertTrue(host.groupSet.markers.isEmpty());
        assertTrue(host.groupEffect.attrs.isEmpty());
        assertEquals(refreshesBeforeRemove + 1, host.calcOrderSet.refreshCalls);
        assertEquals(1, host.groupEffect.removeAttrCalls);
    }

    @Test
    void previewBakeRejectsAmbientTransactionAndNotifiesCommittedOnSuccess() throws Exception {
        final FakeParamCtrlHost host = new FakeParamCtrlHost();
        final VerifiedMemberResolver resolver = host.resolver();
        final List<String> commits = new ArrayList<>();
        final PhysicsAuthoringRuntime runtime = host.authoringRuntime(resolver, commits);
        final var coordinator =
                new dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringTransactionCoordinator(
                        new dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringTransactionCoordinator
                                .Host() {
                            @Override
                            public boolean isCurrent(
                                    final dev.turboism.adapter.cubism.editor.transaction
                                                    .EditorAuthoringTransactionCoordinator.Binding
                                            binding) {
                                return true;
                            }

                            @Override
                            public dev.turboism.sdk.cubism.history.HistorySnapshot history(
                                    final dev.turboism.adapter.cubism.editor.transaction
                                                    .EditorAuthoringTransactionCoordinator.Binding
                                            binding) {
                                return new dev.turboism.sdk.cubism.history.HistorySnapshot(
                                        dev.turboism.sdk.cubism.history.HistorySnapshot.Availability.AVAILABLE,
                                        1L,
                                        0L,
                                        0,
                                        List.of(),
                                        false,
                                        false);
                            }

                            @Override
                            public Object beginEdit(
                                    final dev.turboism.adapter.cubism.editor.transaction
                                                    .EditorAuthoringTransactionCoordinator.Binding
                                            binding,
                                    final String label) {
                                return new FakeUndoEdit();
                            }

                            @Override
                            public void endEdit(
                                    final dev.turboism.adapter.cubism.editor.transaction
                                                    .EditorAuthoringTransactionCoordinator.Binding
                                            binding,
                                    final Object edit,
                                    final boolean abort) {}

                            @Override
                            public void undoEditGroup(
                                    final dev.turboism.adapter.cubism.editor.transaction
                                                    .EditorAuthoringTransactionCoordinator.Binding
                                            binding,
                                    final Object edit) {}

                            @Override
                            public void refresh(
                                    final dev.turboism.adapter.cubism.editor.transaction
                                                    .EditorAuthoringTransactionCoordinator.Binding
                                            binding,
                                    final Set<dev.turboism.adapter.cubism.editor.transaction.EditorRefreshRequirement>
                                            requirements) {}

                            @Override
                            public java.util.Optional<String> committedHistoryEntryId(
                                    final dev.turboism.adapter.cubism.editor.transaction
                                                    .EditorAuthoringTransactionCoordinator.Binding
                                            binding,
                                    final dev.turboism.sdk.cubism.history.HistorySnapshot before,
                                    final dev.turboism.sdk.cubism.history.HistorySnapshot after,
                                    final String transactionId,
                                    final String label) {
                                return java.util.Optional.empty();
                            }

                            @Override
                            public String diagnosticId(final String code, final Throwable failure) {
                                return code;
                            }
                        });

        // Active ambient transaction on the host thread must reject previewBake before touching native bake utils
        final var rejected = new java.util.concurrent.atomic.AtomicBoolean(false);
        javax.swing.SwingUtilities.invokeAndWait(() -> {
            final var binding =
                    new dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringTransactionCoordinator.Binding(
                            "test-plugin", "doc-1", 1L, "model-1", 1L, Thread.currentThread());
            coordinator.execute(
                    binding, dev.turboism.sdk.cubism.transaction.AuthoringTransactionOptions.of("ambient-tx"), () -> {
                        assertThrows(
                                dev.turboism.adapter.cubism.editor.transaction.EditorAmbientTransactionRejection.class,
                                () -> NativeParameterControllerBridge.previewBake(
                                        resolver,
                                        (id, m) -> {},
                                        coordinator,
                                        runtime,
                                        "model-1",
                                        host.modelSource,
                                        host.model));
                        rejected.set(true);
                        return null;
                    });
        });
        assertTrue(rejected.get());
        assertEquals(0, host.bakeUtils.previewBakeCalls);
        assertTrue(commits.isEmpty());

        // Outside ambient transaction, failed bake does not emit commit notice
        host.bakeUtils.nextResult = false;
        final var failedResult = NativeParameterControllerBridge.previewBake(
                resolver, (id, m) -> {}, coordinator, runtime, "model-1", host.modelSource, host.model);
        assertFalse(failedResult.succeeded());
        assertEquals(1, host.bakeUtils.previewBakeCalls);
        assertTrue(commits.isEmpty());

        // Successful bake emits commit notice
        host.bakeUtils.nextResult = true;
        final var okResult = NativeParameterControllerBridge.previewBake(
                resolver, (id, m) -> {}, coordinator, runtime, "model-1", host.modelSource, host.model);
        assertTrue(okResult.succeeded());
        assertEquals(1, okResult.bakedGroupCount());
        assertEquals(List.of("head-guid-1"), okResult.bakedHeadControllerGuids());
        assertEquals(1, commits.size());
        assertTrue(commits.get(0).contains("model-1:parameter-controller:preview-bake"));
    }

    @Test
    void allFourAssessorModesCreateReadUpdateAndValidateModeCompatibility() {
        final FakeParamCtrlHost host = new FakeParamCtrlHost();
        final VerifiedMemberResolver resolver = host.resolver();
        final List<String> commits = new ArrayList<>();
        final PhysicsAuthoringRuntime runtime = host.authoringRuntime(resolver, commits);

        // Create base targets: one SINGLE_POINT and one DIRECTION
        NativeParameterControllerBridge.upsertController(
                resolver,
                (id, m) -> {},
                runtime,
                "model-1",
                host.modelSource,
                host.model,
                new ParameterControllers.ControllerSpec(
                        null, "SingleTarget", ParameterControllerKind.SINGLE_POINT, false, List.of(), null));
        final String singleTargetGuid = host.groupSet.markers.get(0).guid.value;

        NativeParameterControllerBridge.upsertController(
                resolver,
                (id, m) -> {},
                runtime,
                "model-1",
                host.modelSource,
                host.model,
                new ParameterControllers.ControllerSpec(
                        null, "LineTarget", ParameterControllerKind.DIRECTION, false, List.of(), null));
        final String lineTargetGuid = host.groupSet.markers.get(1).guid.value;

        // 1. SINGLE_POINT -> SINGLE_POINT (SINGLE_POINT_POSITION)
        NativeParameterControllerBridge.upsertController(
                resolver,
                (id, m) -> {},
                runtime,
                "model-1",
                host.modelSource,
                host.model,
                new ParameterControllers.ControllerSpec(
                        null,
                        "SingleFollower",
                        ParameterControllerKind.SINGLE_POINT,
                        false,
                        List.of(),
                        new ParameterControllerTargetTracking(
                                singleTargetGuid,
                                55.0f,
                                ParameterControllerAssessorMode.SINGLE_POINT_POSITION,
                                false,
                                false,
                                null)));

        // 2. DIRECTION -> DIRECTION (DIRECTION)
        NativeParameterControllerBridge.upsertController(
                resolver,
                (id, m) -> {},
                runtime,
                "model-1",
                host.modelSource,
                host.model,
                new ParameterControllers.ControllerSpec(
                        null,
                        "DirFollower",
                        ParameterControllerKind.DIRECTION,
                        false,
                        List.of(),
                        new ParameterControllerTargetTracking(
                                lineTargetGuid, 60.0f, ParameterControllerAssessorMode.DIRECTION, false, false, null)));

        // 3. DIRECTION -> SINGLE_POINT (AIM with contact flags)
        NativeParameterControllerBridge.upsertController(
                resolver,
                (id, m) -> {},
                runtime,
                "model-1",
                host.modelSource,
                host.model,
                new ParameterControllers.ControllerSpec(
                        null,
                        "AimFollower",
                        ParameterControllerKind.DIRECTION,
                        false,
                        List.of(),
                        new ParameterControllerTargetTracking(
                                singleTargetGuid, 70.0f, ParameterControllerAssessorMode.AIM, true, false, null)));

        // 4. SINGLE_POINT -> DIRECTION (AREA_POSITION with contact flags)
        NativeParameterControllerBridge.upsertController(
                resolver,
                (id, m) -> {},
                runtime,
                "model-1",
                host.modelSource,
                host.model,
                new ParameterControllers.ControllerSpec(
                        null,
                        "AreaFollower",
                        ParameterControllerKind.SINGLE_POINT,
                        false,
                        List.of(),
                        new ParameterControllerTargetTracking(
                                lineTargetGuid,
                                80.0f,
                                ParameterControllerAssessorMode.AREA_POSITION,
                                false,
                                true,
                                null)));

        final var listed = NativeParameterControllerBridge.listControllers(resolver, host.modelSource);
        assertEquals(6, listed.size());

        final var singleFollower = listed.stream()
                .filter(m -> "SingleFollower".equals(m.name()))
                .findFirst()
                .orElseThrow();
        final var singleTrack = singleFollower.targetTracking().orElseThrow();
        assertEquals(ParameterControllerAssessorMode.SINGLE_POINT_POSITION, singleTrack.mode());
        assertEquals(singleTargetGuid, singleTrack.targetControllerGuid());
        assertEquals(55.0f, singleTrack.weight());
        assertEquals("track-guid-1", singleTrack.targetTrackGuid());

        final var dirFollower = listed.stream()
                .filter(m -> "DirFollower".equals(m.name()))
                .findFirst()
                .orElseThrow();
        final var dirTrack = dirFollower.targetTracking().orElseThrow();
        assertEquals(ParameterControllerAssessorMode.DIRECTION, dirTrack.mode());
        assertEquals(lineTargetGuid, dirTrack.targetControllerGuid());
        assertEquals(60.0f, dirTrack.weight());

        final var aimFollower = listed.stream()
                .filter(m -> "AimFollower".equals(m.name()))
                .findFirst()
                .orElseThrow();
        final var aimTrack = aimFollower.targetTracking().orElseThrow();
        assertEquals(ParameterControllerAssessorMode.AIM, aimTrack.mode());
        assertEquals(singleTargetGuid, aimTrack.targetControllerGuid());
        assertTrue(aimTrack.enablePreStartContact());
        assertFalse(aimTrack.enablePostEndContact());
        assertEquals(70.0f, aimTrack.weight());

        final var areaFollower = listed.stream()
                .filter(m -> "AreaFollower".equals(m.name()))
                .findFirst()
                .orElseThrow();
        final var areaTrack = areaFollower.targetTracking().orElseThrow();
        assertEquals(ParameterControllerAssessorMode.AREA_POSITION, areaTrack.mode());
        assertEquals(lineTargetGuid, areaTrack.targetControllerGuid());
        assertFalse(areaTrack.enablePreStartContact());
        assertTrue(areaTrack.enablePostEndContact());
        assertEquals(80.0f, areaTrack.weight());

        // Update contact flags on AIM follower and verify read-back
        NativeParameterControllerBridge.upsertController(
                resolver,
                (id, m) -> {},
                runtime,
                "model-1",
                host.modelSource,
                host.model,
                new ParameterControllers.ControllerSpec(
                        aimFollower.guid(),
                        "AimFollower",
                        ParameterControllerKind.DIRECTION,
                        false,
                        List.of(),
                        new ParameterControllerTargetTracking(
                                singleTargetGuid, 72.5f, ParameterControllerAssessorMode.AIM, false, true, null)));
        final var updatedAim = NativeParameterControllerBridge.listControllers(resolver, host.modelSource).stream()
                .filter(m -> aimFollower.guid().equals(m.guid()))
                .findFirst()
                .orElseThrow()
                .targetTracking()
                .orElseThrow();
        assertFalse(updatedAim.enablePreStartContact());
        assertTrue(updatedAim.enablePostEndContact());
        assertEquals(72.5f, updatedAim.weight());

        // Incompatible explicit mode must fail fast with IllegalArgumentException
        assertThrows(
                IllegalArgumentException.class,
                () -> NativeParameterControllerBridge.upsertController(
                        resolver,
                        (id, m) -> {},
                        runtime,
                        "model-1",
                        host.modelSource,
                        host.model,
                        new ParameterControllers.ControllerSpec(
                                null,
                                "BadMode",
                                ParameterControllerKind.DIRECTION,
                                false,
                                List.of(),
                                new ParameterControllerTargetTracking(
                                        singleTargetGuid,
                                        50.0f,
                                        ParameterControllerAssessorMode.DIRECTION,
                                        false,
                                        false,
                                        null))));
        assertThrows(
                IllegalArgumentException.class,
                () -> NativeParameterControllerBridge.upsertController(
                        resolver,
                        (id, m) -> {},
                        runtime,
                        "model-1",
                        host.modelSource,
                        host.model,
                        new ParameterControllers.ControllerSpec(
                                null,
                                "BadMode2",
                                ParameterControllerKind.SINGLE_POINT,
                                false,
                                List.of(),
                                new ParameterControllerTargetTracking(
                                        singleTargetGuid,
                                        50.0f,
                                        ParameterControllerAssessorMode.AIM,
                                        false,
                                        false,
                                        null))));
    }

    @Test
    void crossTrackTargetTrackingResolvesExplicitUniqueAndRejectsAmbiguous() {
        final FakeParamCtrlHost host = FakeParamCtrlHost.withSecondaryTrack();
        final VerifiedMemberResolver resolver = host.resolver();
        final List<String> commits = new ArrayList<>();
        final PhysicsAuthoringRuntime runtime = host.authoringRuntime(resolver, commits);

        // Add target marker on secondary track (track-guid-2)
        final FakeSingleMarker remoteTarget = new FakeSingleMarker();
        remoteTarget.name = "RemoteTarget";
        host.secondaryGroupSet.addMarker(remoteTarget);
        final String remoteTargetGuid = remoteTarget.guid.value;

        // 1. Explicit targetTrackGuid = "track-guid-2"
        NativeParameterControllerBridge.upsertController(
                resolver,
                (id, m) -> {},
                runtime,
                "model-1",
                host.modelSource,
                host.model,
                new ParameterControllers.ControllerSpec(
                        null,
                        "ExplicitCrossTrack",
                        ParameterControllerKind.SINGLE_POINT,
                        false,
                        List.of(),
                        new ParameterControllerTargetTracking(
                                remoteTargetGuid,
                                90.0f,
                                ParameterControllerAssessorMode.SINGLE_POINT_POSITION,
                                false,
                                false,
                                "track-guid-2")));

        // 2. Omitted targetTrackGuid resolves uniquely across scene tracks
        NativeParameterControllerBridge.upsertController(
                resolver,
                (id, m) -> {},
                runtime,
                "model-1",
                host.modelSource,
                host.model,
                new ParameterControllers.ControllerSpec(
                        null,
                        "ImplicitCrossTrack",
                        ParameterControllerKind.SINGLE_POINT,
                        false,
                        List.of(),
                        new ParameterControllerTargetTracking(remoteTargetGuid, 45.0f)));

        final var listed = NativeParameterControllerBridge.listControllers(resolver, host.modelSource);
        assertEquals(2, listed.size());
        for (final var marker : listed) {
            final var tt = marker.targetTracking().orElseThrow();
            assertEquals(remoteTargetGuid, tt.targetControllerGuid());
            assertEquals("track-guid-2", tt.targetTrackGuid());
        }

        // 3. Duplicate target GUID on track-1 makes omitted targetTrackGuid ambiguous -> fail fast
        final FakeSingleMarker duplicateOnTrack1 = new FakeSingleMarker(remoteTargetGuid);
        host.groupSet.addMarker(duplicateOnTrack1);

        assertThrows(
                IllegalArgumentException.class,
                () -> NativeParameterControllerBridge.upsertController(
                        resolver,
                        (id, m) -> {},
                        runtime,
                        "model-1",
                        host.modelSource,
                        host.model,
                        new ParameterControllers.ControllerSpec(
                                null,
                                "AmbiguousFollower",
                                ParameterControllerKind.SINGLE_POINT,
                                false,
                                List.of(),
                                new ParameterControllerTargetTracking(remoteTargetGuid, 50.0f))));

        // 4. Explicit targetTrackGuid disambiguates and succeeds
        NativeParameterControllerBridge.upsertController(
                resolver,
                (id, m) -> {},
                runtime,
                "model-1",
                host.modelSource,
                host.model,
                new ParameterControllers.ControllerSpec(
                        null,
                        "DisambiguatedFollower",
                        ParameterControllerKind.SINGLE_POINT,
                        false,
                        List.of(),
                        new ParameterControllerTargetTracking(
                                remoteTargetGuid,
                                50.0f,
                                ParameterControllerAssessorMode.SINGLE_POINT_POSITION,
                                false,
                                false,
                                "track-guid-2")));
        final var disambiguated = NativeParameterControllerBridge.listControllers(resolver, host.modelSource).stream()
                .filter(m -> "DisambiguatedFollower".equals(m.name()))
                .findFirst()
                .orElseThrow();
        assertEquals(
                "track-guid-2", disambiguated.targetTracking().orElseThrow().targetTrackGuid());
    }

    @Test
    void reverseLineControllerDirectionPreservesAimAssessorContactFlagsCrossTrackColorAndSelectLock() {
        final FakeParamCtrlHost host = FakeParamCtrlHost.withSecondaryTrack();
        final VerifiedMemberResolver resolver = host.resolver();
        final List<String> commits = new ArrayList<>();
        final PhysicsAuthoringRuntime runtime = host.authoringRuntime(resolver, commits);

        final FakeSingleMarker remoteTarget = new FakeSingleMarker();
        remoteTarget.name = "RemoteSingleTarget";
        host.secondaryGroupSet.addMarker(remoteTarget);
        final String remoteTargetGuid = remoteTarget.guid.value;

        final Color customColor = new Color(0.2f, 0.4f, 0.8f, 0.9f);
        NativeParameterControllerBridge.upsertController(
                resolver,
                (id, m) -> {},
                runtime,
                "model-1",
                host.modelSource,
                host.model,
                new ParameterControllers.ControllerSpec(
                        null,
                        "AimLine",
                        ParameterControllerKind.DIRECTION,
                        true,
                        List.of(new ParameterId("ParamAngleX")),
                        new ParameterControllerTargetTracking(
                                remoteTargetGuid,
                                65.0f,
                                ParameterControllerAssessorMode.AIM,
                                true,
                                true,
                                "track-guid-2"),
                        List.of(),
                        List.of(
                                new ParameterControllers.PointSpec(
                                        null,
                                        ParameterControllerPointKind.INSTANT_DRAG,
                                        null,
                                        null,
                                        new Point2(0f, 10f)),
                                new ParameterControllers.PointSpec(
                                        null,
                                        ParameterControllerPointKind.INSTANT_DRAG,
                                        null,
                                        null,
                                        new Point2(0f, -10f))),
                        customColor,
                        Boolean.TRUE));

        final var before = NativeParameterControllerBridge.listControllers(resolver, host.modelSource)
                .get(0);
        assertEquals(2, before.pointGuids().size());
        final String origStart = before.pointGuids().get(0);
        final String origEnd = before.pointGuids().get(1);

        final String reversedGuid = NativeParameterControllerBridge.reverseLineControllerDirection(
                resolver, (id, m) -> {}, runtime, "model-1", host.modelSource, host.model, before.guid());
        assertTrue(reversedGuid != null && !reversedGuid.isBlank());

        final var afterList = NativeParameterControllerBridge.listControllers(resolver, host.modelSource);
        assertEquals(1, afterList.size());
        final var reversed = afterList.get(0);
        assertEquals(reversedGuid, reversed.guid());
        assertEquals(List.of(origEnd, origStart), reversed.pointGuids());
        assertTrue(reversed.standAlone());
        assertEquals(List.of(new ParameterId("ParamAngleX")), reversed.controlParameterIds());
        assertEquals(Optional.of(customColor), reversed.pointColor());
        assertEquals(Optional.of(Boolean.TRUE), reversed.selectLock());

        final var tt = reversed.targetTracking().orElseThrow();
        assertEquals(ParameterControllerAssessorMode.AIM, tt.mode());
        assertEquals(remoteTargetGuid, tt.targetControllerGuid());
        assertEquals("track-guid-2", tt.targetTrackGuid());
        assertTrue(tt.enablePreStartContact());
        assertTrue(tt.enablePostEndContact());
        assertEquals(65.0f, tt.weight());
    }

    @Test
    void pointColorAndVersionGatedSelectLockBehavior() {
        final FakeParamCtrlHost host = new FakeParamCtrlHost();
        final VerifiedMemberResolver resolver53 = host.resolver(true);
        final VerifiedMemberResolver resolver52 = host.resolver(false);
        final List<String> commits = new ArrayList<>();
        final PhysicsAuthoringRuntime runtime53 = host.authoringRuntime(resolver53, commits);
        final PhysicsAuthoringRuntime runtime52 = host.authoringRuntime(resolver52, commits);

        final Color coral = new Color(0.95f, 0.35f, 0.25f, 0.85f);

        // 5.3.05: pointColor and selectLock round-trip
        NativeParameterControllerBridge.upsertController(
                resolver53,
                (id, m) -> {},
                runtime53,
                "model-1",
                host.modelSource,
                host.model,
                new ParameterControllers.ControllerSpec(
                        null,
                        "ColoredLocked",
                        ParameterControllerKind.SINGLE_POINT,
                        false,
                        List.of(),
                        null,
                        List.of(),
                        List.of(),
                        coral,
                        Boolean.TRUE));
        final var marker53 = NativeParameterControllerBridge.listControllers(resolver53, host.modelSource)
                .get(0);
        assertEquals(Optional.of(coral), marker53.pointColor());
        assertEquals(Optional.of(Boolean.TRUE), marker53.selectLock());

        // 5.2.03: read returns pointColor present and selectLock Optional.empty()
        final var marker52 = NativeParameterControllerBridge.listControllers(resolver52, host.modelSource)
                .get(0);
        assertEquals(Optional.of(coral), marker52.pointColor());
        assertEquals(Optional.empty(), marker52.selectLock());

        // 5.2.03: updating pointColor with selectLock == null succeeds
        final Color teal = new Color(0.1f, 0.8f, 0.7f, 1.0f);
        NativeParameterControllerBridge.upsertController(
                resolver52,
                (id, m) -> {},
                runtime52,
                "model-1",
                host.modelSource,
                host.model,
                new ParameterControllers.ControllerSpec(
                        marker53.guid(),
                        "ColoredLocked",
                        ParameterControllerKind.SINGLE_POINT,
                        false,
                        List.of(),
                        null,
                        List.of(),
                        List.of(),
                        teal,
                        null));
        assertEquals(
                Optional.of(teal),
                NativeParameterControllerBridge.listControllers(resolver52, host.modelSource)
                        .get(0)
                        .pointColor());

        // 5.2.03: writing selectLock != null fails closed with UnsupportedOperationException
        assertThrows(
                UnsupportedOperationException.class,
                () -> NativeParameterControllerBridge.upsertController(
                        resolver52,
                        (id, m) -> {},
                        runtime52,
                        "model-1",
                        host.modelSource,
                        host.model,
                        new ParameterControllers.ControllerSpec(
                                marker53.guid(),
                                "ColoredLocked",
                                ParameterControllerKind.SINGLE_POINT,
                                false,
                                List.of(),
                                null,
                                List.of(),
                                List.of(),
                                null,
                                Boolean.FALSE)));
    }

    private static final class FakeParamCtrlHost {
        final FakeModelSource modelSource = new FakeModelSource("model-guid-1");
        final Object model = new Object();
        final FakeGroupSet groupSet = new FakeGroupSet(new FakeGuid("track-guid-1"));
        final FakeGroupEffect groupEffect = new FakeGroupEffect();
        final FakeCalcOrderSet calcOrderSet = new FakeCalcOrderSet();
        final FakeBakeUtils bakeUtils = new FakeBakeUtils();
        final FakeTrackModel track =
                new FakeTrackModel(new FakeGuid("track-guid-1"), modelSource, groupSet, groupEffect);
        final FakeModelSource secondaryModelSource;
        final FakeGroupSet secondaryGroupSet;
        final FakeGroupEffect secondaryGroupEffect;
        final FakeTrackModel secondaryTrack;
        final FakeScene scene;
        final FakeAnimation animation;
        final FakeAnimFileContent animFileContent;
        final FakeProject project;
        final FakeAppController app;
        FakeUndoEdit lastEdit = new FakeUndoEdit();

        FakeParamCtrlHost() {
            this(false);
        }

        private FakeParamCtrlHost(final boolean withSecondary) {
            if (withSecondary) {
                this.secondaryModelSource = new FakeModelSource("model-guid-2");
                this.secondaryGroupSet = new FakeGroupSet(new FakeGuid("track-guid-2"));
                this.secondaryGroupEffect = new FakeGroupEffect();
                this.secondaryTrack = new FakeTrackModel(
                        new FakeGuid("track-guid-2"), secondaryModelSource, secondaryGroupSet, secondaryGroupEffect);
                this.scene = new FakeScene(new FakeTrackGroup(List.of(track, secondaryTrack)), calcOrderSet);
            } else {
                this.secondaryModelSource = null;
                this.secondaryGroupSet = null;
                this.secondaryGroupEffect = null;
                this.secondaryTrack = null;
                this.scene = new FakeScene(track, calcOrderSet);
            }
            this.animation = new FakeAnimation(scene);
            this.animFileContent = new FakeAnimFileContent(animation);
            this.project = new FakeProject(animFileContent);
            this.app = new FakeAppController(project);
            FakeAppController.INSTANCE = app;
            FakeBakeUtils.INSTANCE = bakeUtils;
        }

        static FakeParamCtrlHost withSecondaryTrack() {
            return new FakeParamCtrlHost(true);
        }

        PhysicsAuthoringRuntime authoringRuntime(final VerifiedMemberResolver resolver, final List<String> commits) {
            final dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWriter writer = write -> {
                lastEdit = new FakeUndoEdit();
                final var contribution = write.contribution(() -> true);
                contribution.undoAdmission().admit(lastEdit, contribution.standaloneLabel());
                contribution.mutation().run();
                if (!contribution.applied().getAsBoolean()) {
                    throw new AssertionError("applied returned false for " + write.operationId());
                }
                contribution.afterCommit().run();
            };
            return new PhysicsAuthoringRuntime(
                    writer, resolver, (subject, label) -> commits.add(subject + "|" + label));
        }

        VerifiedMemberResolver resolver() {
            return resolver(true);
        }

        VerifiedMemberResolver resolver(final boolean includeSelectLock) {
            final List<dev.turboism.mapping.verification.contract.StaticSelector> selectors = new ArrayList<>();
            selectors.add(dev.turboism.mapping.verification.contract.StaticSelector.staticMethod(
                    "cubism.editor-model.app-controller.instance",
                    EditorTestFixtures.internal(FakeAppController.class),
                    "instance",
                    "()L" + EditorTestFixtures.internal(FakeAppController.class) + ";",
                    dev.turboism.mapping.verification.contract.StaticSelector.ACCESS_PUBLIC
                            | dev.turboism.mapping.verification.contract.StaticSelector.ACCESS_STATIC));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.app-controller.current-project",
                    FakeAppController.class,
                    "currentProject",
                    "()L" + EditorTestFixtures.internal(FakeProject.class) + ";"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.app-controller.current-document",
                    FakeAppController.class,
                    "currentProject",
                    "()L" + EditorTestFixtures.internal(FakeProject.class) + ";"));
            selectors.add(dev.turboism.mapping.verification.contract.StaticSelector.classSelector(
                    "cubism.editor-model.project.class", EditorTestFixtures.internal(FakeProject.class)));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.project.children", FakeProject.class, "children", "()Ljava/util/List;"));
            selectors.add(dev.turboism.mapping.verification.contract.StaticSelector.classSelector(
                    "cubism.editor-model.animation-file-content.class",
                    EditorTestFixtures.internal(FakeAnimFileContent.class)));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.animation-file-content.animation",
                    FakeAnimFileContent.class,
                    "animation",
                    "()L" + EditorTestFixtures.internal(FakeAnimation.class) + ";"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.animation.scenes", FakeAnimation.class, "scenes", "()Ljava/util/List;"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.scene-source.scene-name", FakeScene.class, "name", "()Ljava/lang/String;"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.scene-source.root-track",
                    FakeScene.class,
                    "rootTrack",
                    "()Ljava/lang/Object;"));
            selectors.add(dev.turboism.mapping.verification.contract.StaticSelector.classSelector(
                    "cubism.editor-model.track-group.class", EditorTestFixtures.internal(FakeTrackGroup.class)));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.track-group.children",
                    FakeTrackGroup.class,
                    "children",
                    "()Ljava/util/List;"));
            selectors.add(dev.turboism.mapping.verification.contract.StaticSelector.classSelector(
                    "cubism.editor-model.track-model.class", EditorTestFixtures.internal(FakeTrackModel.class)));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.track-model.model",
                    FakeTrackModel.class,
                    "model",
                    "()L" + EditorTestFixtures.internal(FakeModelSource.class) + ";"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.track-model.resource-ref",
                    FakeTrackModel.class,
                    "resourceRef",
                    "()Ljava/lang/Object;"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.resource-file.src-file",
                    FakeModelSource.class,
                    "file",
                    "()Ljava/lang/Object;"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.file-content.file", FakeModelSource.class, "file", "()Ljava/lang/Object;"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.model-source.guid",
                    FakeModelSource.class,
                    "guid",
                    "()L" + EditorTestFixtures.internal(FakeGuid.class) + ";"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.guid.value", FakeGuid.class, "value", "()Ljava/lang/String;"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.id.value", FakeId.class, "value", "()Ljava/lang/String;"));
            selectors.add(dev.turboism.mapping.verification.contract.StaticSelector.constructor(
                    "cubism.editor-model.parameter-id.create",
                    EditorTestFixtures.internal(FakeId.class),
                    "(Ljava/lang/String;)V",
                    dev.turboism.mapping.verification.contract.StaticSelector.ACCESS_PUBLIC));
            selectors.add(dev.turboism.mapping.verification.contract.StaticSelector.constructor(
                    "cubism.editor-model.simple-undo.create",
                    EditorTestFixtures.internal(FakeSimpleUndo.class),
                    "(Ljava/lang/String;Ljava/lang/Object;Ljava/lang/Object;)V",
                    dev.turboism.mapping.verification.contract.StaticSelector.ACCESS_PUBLIC));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.undo.add", FakeUndoEdit.class, "add", "(Ljava/lang/Object;Z)Z"));
            selectors.add(dev.turboism.mapping.verification.contract.StaticSelector.classSelector(
                    "cubism.editor-model.undo-listener.class", EditorTestFixtures.internal(FakeUndoListener.class)));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.undo.add-listener",
                    FakeSimpleUndo.class,
                    "addListener",
                    "(L" + EditorTestFixtures.internal(FakeUndoListener.class) + ";)Z"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.effect.attrs",
                    FakeGroupEffect.class,
                    "attrArray",
                    "()[L" + EditorTestFixtures.internal(FakeAttr.class) + ";"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.attr.id",
                    FakeAttr.class,
                    "id",
                    "()L" + EditorTestFixtures.internal(FakeId.class) + ";"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.attr.value", FakeAttr.class, "getValue", "(I)Ljava/lang/Object;"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.attr.set-value-auto",
                    FakeAttr.class,
                    "setValueAuto",
                    "(ILjava/lang/Object;)V"));
            selectors.add(dev.turboism.mapping.verification.contract.StaticSelector.classSelector(
                    "cubism.editor-model.param-ctrl-track-source.class",
                    EditorTestFixtures.internal(FakeTrackModel.class)));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.param-ctrl-track-source.group-set",
                    FakeTrackModel.class,
                    "groupSet",
                    "()L" + EditorTestFixtures.internal(FakeGroupSet.class) + ";"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.param-ctrl-track-source.group-effect",
                    FakeTrackModel.class,
                    "groupEffect",
                    "()L" + EditorTestFixtures.internal(FakeGroupEffect.class) + ";"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.param-ctrl-track-source.or-add-group-effect",
                    FakeTrackModel.class,
                    "groupEffect",
                    "()L" + EditorTestFixtures.internal(FakeGroupEffect.class) + ";"));
            selectors.add(dev.turboism.mapping.verification.contract.StaticSelector.classSelector(
                    "cubism.editor-model.param-ctrl-group-set.class", EditorTestFixtures.internal(FakeGroupSet.class)));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.param-ctrl-group-set.markers",
                    FakeGroupSet.class,
                    "markers",
                    "()Ljava/util/List;"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.param-ctrl-group-set.add-marker",
                    FakeGroupSet.class,
                    "addMarker",
                    "(L" + EditorTestFixtures.internal(FakeMarker.class) + ";)Ljava/lang/Object;"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.param-ctrl-group-set.remove-marker",
                    FakeGroupSet.class,
                    "removeMarker",
                    "(L" + EditorTestFixtures.internal(FakeMarker.class) + ";)Ljava/lang/Object;"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.param-ctrl-group-set.point",
                    FakeGroupSet.class,
                    "point",
                    "(Ljava/lang/Object;)Ljava/lang/Object;"));
            selectors.add(dev.turboism.mapping.verification.contract.StaticSelector.classSelector(
                    "cubism.editor-model.param-ctrl-marker.class", EditorTestFixtures.internal(FakeMarker.class)));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.param-ctrl-marker.guid",
                    FakeMarker.class,
                    "guid",
                    "()L" + EditorTestFixtures.internal(FakeGuid.class) + ";"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.param-ctrl-marker.name", FakeMarker.class, "name", "()Ljava/lang/String;"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.param-ctrl-marker.set-name",
                    FakeMarker.class,
                    "setName",
                    "(Ljava/lang/String;)V"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.param-ctrl-marker.stand-alone", FakeMarker.class, "standAlone", "()Z"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.param-ctrl-marker.set-stand-alone",
                    FakeMarker.class,
                    "setStandAlone",
                    "(Z)Ljava/lang/Object;"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.param-ctrl-marker.control-param-ids",
                    FakeMarker.class,
                    "controlParamIds",
                    "()Ljava/util/List;"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.param-ctrl-marker.add-or-remove-control-param",
                    FakeMarker.class,
                    "addOrRemoveControlParam",
                    "(L" + EditorTestFixtures.internal(FakeId.class) + ";Z)Ljava/lang/Object;"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.param-ctrl-marker.point-guids",
                    FakeMarker.class,
                    "pointGuids",
                    "()Ljava/util/List;"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.param-ctrl-marker.target-assessor",
                    FakeMarker.class,
                    "assessor",
                    "()L" + EditorTestFixtures.internal(FakeAssessor.class) + ";"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.param-ctrl-marker.set-target-assessor",
                    FakeMarker.class,
                    "setAssessor",
                    "(L" + EditorTestFixtures.internal(FakeAssessor.class) + ";)Ljava/lang/Object;"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.param-ctrl-marker.track-guid",
                    FakeMarker.class,
                    "trackGuid",
                    "()L" + EditorTestFixtures.internal(FakeGuid.class) + ";"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.param-ctrl-marker.point-color",
                    FakeMarker.class,
                    "pointColor",
                    "()L" + EditorTestFixtures.internal(FakeFloatColor.class) + ";"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.float-color.red", FakeFloatColor.class, "red", "()F"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.float-color.green", FakeFloatColor.class, "green", "()F"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.float-color.blue", FakeFloatColor.class, "blue", "()F"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.float-color.alpha", FakeFloatColor.class, "alpha", "()F"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.float-color.set-red", FakeFloatColor.class, "setRed", "(F)V"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.float-color.set-green", FakeFloatColor.class, "setGreen", "(F)V"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.float-color.set-blue", FakeFloatColor.class, "setBlue", "(F)V"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.float-color.set-alpha", FakeFloatColor.class, "setAlpha", "(F)V"));
            if (includeSelectLock) {
                selectors.add(EditorTestFixtures.method(
                        "cubism.editor-model.param-ctrl-marker.select-lock", FakeMarker.class, "isSelectLock", "()Z"));
                selectors.add(EditorTestFixtures.method(
                        "cubism.editor-model.param-ctrl-marker.set-select-lock",
                        FakeMarker.class,
                        "setSelectLock",
                        "(Z)V"));
            }
            selectors.add(dev.turboism.mapping.verification.contract.StaticSelector.classSelector(
                    "cubism.editor-model.param-ctrl-single-marker.class",
                    EditorTestFixtures.internal(FakeSingleMarker.class)));
            selectors.add(dev.turboism.mapping.verification.contract.StaticSelector.constructor(
                    "cubism.editor-model.param-ctrl-single-marker.create",
                    EditorTestFixtures.internal(FakeSingleMarker.class),
                    "()V",
                    dev.turboism.mapping.verification.contract.StaticSelector.ACCESS_PUBLIC));
            selectors.add(dev.turboism.mapping.verification.contract.StaticSelector.constructor(
                    "cubism.editor-model.param-ctrl-single-marker.create-with-point",
                    EditorTestFixtures.internal(FakeSingleMarker.class),
                    "(L" + EditorTestFixtures.internal(FakeGuid.class) + ";L"
                            + EditorTestFixtures.internal(FakePoint.class) + ";Ljava/lang/String;)V",
                    dev.turboism.mapping.verification.contract.StaticSelector.ACCESS_PUBLIC));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.param-ctrl-single-marker.point-guid",
                    FakeSingleMarker.class,
                    "pointGuid",
                    "()L" + EditorTestFixtures.internal(FakeGuid.class) + ";"));
            selectors.add(dev.turboism.mapping.verification.contract.StaticSelector.classSelector(
                    "cubism.editor-model.param-ctrl-line-marker.class",
                    EditorTestFixtures.internal(FakeLineMarker.class)));
            selectors.add(dev.turboism.mapping.verification.contract.StaticSelector.constructor(
                    "cubism.editor-model.param-ctrl-line-marker.create",
                    EditorTestFixtures.internal(FakeLineMarker.class),
                    "()V",
                    dev.turboism.mapping.verification.contract.StaticSelector.ACCESS_PUBLIC));
            selectors.add(dev.turboism.mapping.verification.contract.StaticSelector.constructor(
                    "cubism.editor-model.param-ctrl-line-marker.create-with-points",
                    EditorTestFixtures.internal(FakeLineMarker.class),
                    "(L" + EditorTestFixtures.internal(FakeGuid.class) + ";L"
                            + EditorTestFixtures.internal(FakePoint.class) + ";L"
                            + EditorTestFixtures.internal(FakePoint.class) + ";Ljava/lang/String;)V",
                    dev.turboism.mapping.verification.contract.StaticSelector.ACCESS_PUBLIC));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.param-ctrl-line-marker.start-point-guid",
                    FakeLineMarker.class,
                    "startPointGuid",
                    "()L" + EditorTestFixtures.internal(FakeGuid.class) + ";"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.param-ctrl-line-marker.end-point-guid",
                    FakeLineMarker.class,
                    "endPointGuid",
                    "()L" + EditorTestFixtures.internal(FakeGuid.class) + ";"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.param-ctrl-target-assessor.target-marker-guid",
                    FakeAssessor.class,
                    "targetGuid",
                    "()L" + EditorTestFixtures.internal(FakeGuid.class) + ";"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.param-ctrl-target-assessor.target-track-guid",
                    FakeAssessor.class,
                    "targetTrackGuid",
                    "()L" + EditorTestFixtures.internal(FakeGuid.class) + ";"));
            selectors.add(dev.turboism.mapping.verification.contract.StaticSelector.classSelector(
                    "cubism.editor-model.param-ctrl-single-assessor.class",
                    EditorTestFixtures.internal(FakeSingleAssessor.class)));
            selectors.add(dev.turboism.mapping.verification.contract.StaticSelector.constructor(
                    "cubism.editor-model.param-ctrl-single-assessor.create",
                    EditorTestFixtures.internal(FakeSingleAssessor.class),
                    "(L" + EditorTestFixtures.internal(FakeSingleMarker.class) + ";L"
                            + EditorTestFixtures.internal(FakeSingleMarker.class) + ";)V",
                    dev.turboism.mapping.verification.contract.StaticSelector.ACCESS_PUBLIC));
            selectors.add(dev.turboism.mapping.verification.contract.StaticSelector.classSelector(
                    "cubism.editor-model.param-ctrl-direction-assessor.class",
                    EditorTestFixtures.internal(FakeDirectionAssessor.class)));
            selectors.add(dev.turboism.mapping.verification.contract.StaticSelector.constructor(
                    "cubism.editor-model.param-ctrl-direction-assessor.create",
                    EditorTestFixtures.internal(FakeDirectionAssessor.class),
                    "(L" + EditorTestFixtures.internal(FakeLineMarker.class) + ";L"
                            + EditorTestFixtures.internal(FakeLineMarker.class) + ";)V",
                    dev.turboism.mapping.verification.contract.StaticSelector.ACCESS_PUBLIC));
            selectors.add(dev.turboism.mapping.verification.contract.StaticSelector.classSelector(
                    "cubism.editor-model.param-ctrl-aim-assessor.class",
                    EditorTestFixtures.internal(FakeAimAssessor.class)));
            selectors.add(dev.turboism.mapping.verification.contract.StaticSelector.constructor(
                    "cubism.editor-model.param-ctrl-aim-assessor.create",
                    EditorTestFixtures.internal(FakeAimAssessor.class),
                    "(L" + EditorTestFixtures.internal(FakeLineMarker.class) + ";L"
                            + EditorTestFixtures.internal(FakeSingleMarker.class) + ";)V",
                    dev.turboism.mapping.verification.contract.StaticSelector.ACCESS_PUBLIC));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.param-ctrl-aim-assessor.enable-pre-start-contact",
                    FakeAimAssessor.class,
                    "isEnablePreStartContact",
                    "()Z"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.param-ctrl-aim-assessor.set-enable-pre-start-contact",
                    FakeAimAssessor.class,
                    "setEnablePreStartContact",
                    "(Z)V"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.param-ctrl-aim-assessor.enable-post-end-contact",
                    FakeAimAssessor.class,
                    "isEnablePostEndContact",
                    "()Z"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.param-ctrl-aim-assessor.set-enable-post-end-contact",
                    FakeAimAssessor.class,
                    "setEnablePostEndContact",
                    "(Z)V"));
            selectors.add(dev.turboism.mapping.verification.contract.StaticSelector.classSelector(
                    "cubism.editor-model.param-ctrl-area-assessor.class",
                    EditorTestFixtures.internal(FakeAreaAssessor.class)));
            selectors.add(dev.turboism.mapping.verification.contract.StaticSelector.constructor(
                    "cubism.editor-model.param-ctrl-area-assessor.create",
                    EditorTestFixtures.internal(FakeAreaAssessor.class),
                    "(L" + EditorTestFixtures.internal(FakeSingleMarker.class) + ";L"
                            + EditorTestFixtures.internal(FakeLineMarker.class) + ";)V",
                    dev.turboism.mapping.verification.contract.StaticSelector.ACCESS_PUBLIC));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.param-ctrl-area-assessor.enable-pre-start-contact",
                    FakeAreaAssessor.class,
                    "isEnablePreStartContact",
                    "()Z"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.param-ctrl-area-assessor.set-enable-pre-start-contact",
                    FakeAreaAssessor.class,
                    "setEnablePreStartContact",
                    "(Z)V"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.param-ctrl-area-assessor.enable-post-end-contact",
                    FakeAreaAssessor.class,
                    "isEnablePostEndContact",
                    "()Z"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.param-ctrl-area-assessor.set-enable-post-end-contact",
                    FakeAreaAssessor.class,
                    "setEnablePostEndContact",
                    "(Z)V"));
            selectors.add(dev.turboism.mapping.verification.contract.StaticSelector.constructor(
                    "cubism.editor-model.c-array-list.create",
                    EditorTestFixtures.internal(ArrayList.class),
                    "()V",
                    dev.turboism.mapping.verification.contract.StaticSelector.ACCESS_PUBLIC));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.param-ctrl-group-effect.add-marker-attrs",
                    FakeGroupEffect.class,
                    "addMarkerAttrs",
                    "(L" + EditorTestFixtures.internal(FakeMarker.class) + ";)Ljava/lang/Object;"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.param-ctrl-group-effect.remove-marker-attrs",
                    FakeGroupEffect.class,
                    "removeMarkerAttrs",
                    "(L" + EditorTestFixtures.internal(FakeMarker.class) + ";)Ljava/lang/Object;"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.scene-source.param-ctrl-calc-order-set",
                    FakeScene.class,
                    "calcOrderSet",
                    "()L" + EditorTestFixtures.internal(FakeCalcOrderSet.class) + ";"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.param-ctrl-calc-order-set.list",
                    FakeCalcOrderSet.class,
                    "list",
                    "()Ljava/util/List;"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.param-ctrl-calc-order-set.set-list",
                    FakeCalcOrderSet.class,
                    "setList",
                    "(Ljava/util/List;)V"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.param-ctrl-calc-order-set.refresh",
                    FakeCalcOrderSet.class,
                    "refresh",
                    "(L" + EditorTestFixtures.internal(FakeScene.class) + ";)V"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.param-ctrl-calc-order-set.undo",
                    FakeCalcOrderSet.class,
                    "undo",
                    "()Ljava/lang/Object;"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.param-ctrl-calc-group-info.track-guid",
                    FakeCalcGroupInfo.class,
                    "trackGuid",
                    "()L" + EditorTestFixtures.internal(FakeGuid.class) + ";"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.param-ctrl-calc-group-info.enabled",
                    FakeCalcGroupInfo.class,
                    "enabled",
                    "()Z"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.param-ctrl-calc-group-info.set-enabled",
                    FakeCalcGroupInfo.class,
                    "setEnabled",
                    "(Z)V"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.param-ctrl-calc-group-info.group-from-scene",
                    FakeCalcGroupInfo.class,
                    "groupFromScene",
                    "(L" + EditorTestFixtures.internal(FakeScene.class) + ";)L"
                            + EditorTestFixtures.internal(FakeGroup.class) + ";"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.param-ctrl-group.head-guid",
                    FakeGroup.class,
                    "headGuid",
                    "()L" + EditorTestFixtures.internal(FakeGuid.class) + ";"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.param-ctrl-group.markers", FakeGroup.class, "markers", "()Ljava/util/List;"));
            selectors.add(dev.turboism.mapping.verification.contract.StaticSelector.field(
                    "cubism.editor-model.param-ctrl-bake-utils.instance",
                    EditorTestFixtures.internal(FakeBakeUtils.class),
                    "INSTANCE",
                    "L" + EditorTestFixtures.internal(FakeBakeUtils.class) + ";",
                    dev.turboism.mapping.verification.contract.StaticSelector.ACCESS_PUBLIC
                            | dev.turboism.mapping.verification.contract.StaticSelector.ACCESS_STATIC));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.param-ctrl-bake-utils.bake-groups",
                    FakeBakeUtils.class,
                    "bakeGroups",
                    "(L" + EditorTestFixtures.internal(FakeScene.class) + ";)Ljava/util/List;"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.param-ctrl-bake-utils.preview-bake",
                    FakeBakeUtils.class,
                    "previewBake",
                    "(L" + EditorTestFixtures.internal(FakeScene.class) + ";Ljava/util/List;Z)Z"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.param-ctrl-bake-utils.clear-preview-cache",
                    FakeBakeUtils.class,
                    "clearPreviewCache",
                    "(L" + EditorTestFixtures.internal(FakeScene.class) + ";)V"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.param-ctrl-bake-utils.preview-cache-frame",
                    FakeBakeUtils.class,
                    "hasPreviewCacheForFrame",
                    "(L" + EditorTestFixtures.internal(FakeScene.class) + ";I)Z"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.param-ctrl-bake-utils.preview-cache-range",
                    FakeBakeUtils.class,
                    "countPreviewCachedFrames",
                    "(L" + EditorTestFixtures.internal(FakeScene.class) + ";Ljava/lang/Object;)I"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.param-ctrl-bake-utils.refresh-preview-cache-frame",
                    FakeBakeUtils.class,
                    "refreshPreviewCacheFrame",
                    "(Ljava/lang/Object;I)Ljava/lang/Object;"));
            selectors.add(dev.turboism.mapping.verification.contract.StaticSelector.field(
                    "cubism.editor-model.editor-window-holder.instance",
                    EditorTestFixtures.internal(FakeBakeUtils.class),
                    "INSTANCE",
                    "L" + EditorTestFixtures.internal(FakeBakeUtils.class) + ";",
                    dev.turboism.mapping.verification.contract.StaticSelector.ACCESS_PUBLIC
                            | dev.turboism.mapping.verification.contract.StaticSelector.ACCESS_STATIC));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.editor-window-holder.active-frame",
                    FakeBakeUtils.class,
                    "activeFrame",
                    "()Ljava/lang/Object;"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.scene-source.scene-instances",
                    FakeScene.class,
                    "sceneInstances",
                    "()Ljava/util/List;"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.scene-source.movie-info",
                    FakeScene.class,
                    "movieInfo",
                    "()L" + EditorTestFixtures.internal(FakeMovieInfo.class) + ";"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.movie-info.workspace-start", FakeMovieInfo.class, "workspaceStart", "()I"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.movie-info.workspace-end", FakeMovieInfo.class, "workspaceEnd", "()I"));
            selectors.add(dev.turboism.mapping.verification.contract.StaticSelector.field(
                    "cubism.editor-model.param-ctrl-json-serializer.companion",
                    EditorTestFixtures.internal(FakeBakeUtils.class),
                    "INSTANCE",
                    "L" + EditorTestFixtures.internal(FakeBakeUtils.class) + ";",
                    dev.turboism.mapping.verification.contract.StaticSelector.ACCESS_PUBLIC
                            | dev.turboism.mapping.verification.contract.StaticSelector.ACCESS_STATIC));
            selectors.add(dev.turboism.mapping.verification.contract.StaticSelector.constructor(
                    "cubism.editor-model.param-ctrl-json-serializer.create",
                    EditorTestFixtures.internal(FakeBakeUtils.class),
                    "()V",
                    dev.turboism.mapping.verification.contract.StaticSelector.ACCESS_PUBLIC));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.param-ctrl-json-serializer.export",
                    FakeBakeUtils.class,
                    "exportJson",
                    "(Ljava/lang/Object;)Ljava/lang/String;"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.param-ctrl-json-serializer.import",
                    FakeBakeUtils.class,
                    "importJson",
                    "(Ljava/lang/Object;Ljava/lang/String;)Ljava/lang/Object;"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.track-source.guid",
                    FakeTrackModel.class,
                    "guid",
                    "()L" + EditorTestFixtures.internal(FakeGuid.class) + ";"));
            selectors.add(dev.turboism.mapping.verification.contract.StaticSelector.constructor(
                    "cubism.editor-model.drawable-id.create",
                    EditorTestFixtures.internal(FakeId.class),
                    "(Ljava/lang/String;)V",
                    dev.turboism.mapping.verification.contract.StaticSelector.ACCESS_PUBLIC));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.param-ctrl-group-set.point-list",
                    FakeGroupSet.class,
                    "points",
                    "()Ljava/util/List;"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.param-ctrl-group-set.add-point",
                    FakeGroupSet.class,
                    "addPoint",
                    "(L" + EditorTestFixtures.internal(FakePoint.class) + ";)Ljava/lang/Object;"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.param-ctrl-group-set.remove-point",
                    FakeGroupSet.class,
                    "removePoint",
                    "(L" + EditorTestFixtures.internal(FakePoint.class) + ";)Ljava/lang/Object;"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.param-ctrl-group-set.set-dirty", FakeGroupSet.class, "setDirty", "()V"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.param-ctrl-single-marker.set-point-guid",
                    FakeSingleMarker.class,
                    "setPointGuid",
                    "(L" + EditorTestFixtures.internal(FakeGuid.class) + ";)Ljava/lang/Object;"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.param-ctrl-line-marker.set-start-point-guid",
                    FakeLineMarker.class,
                    "setStartPointGuid",
                    "(L" + EditorTestFixtures.internal(FakeGuid.class) + ";)Ljava/lang/Object;"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.param-ctrl-line-marker.set-end-point-guid",
                    FakeLineMarker.class,
                    "setEndPointGuid",
                    "(L" + EditorTestFixtures.internal(FakeGuid.class) + ";)Ljava/lang/Object;"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.param-ctrl-point.guid",
                    FakePoint.class,
                    "guid",
                    "()L" + EditorTestFixtures.internal(FakeGuid.class) + ";"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.param-ctrl-point.can-use-effector", FakePoint.class, "canUseEffector", "()Z"));
            selectors.add(dev.turboism.mapping.verification.contract.StaticSelector.classSelector(
                    "cubism.editor-model.art-mesh-param-ctrl-point.class",
                    EditorTestFixtures.internal(FakeArtMeshPoint.class)));
            selectors.add(dev.turboism.mapping.verification.contract.StaticSelector.constructor(
                    "cubism.editor-model.art-mesh-param-ctrl-point.create",
                    EditorTestFixtures.internal(FakeArtMeshPoint.class),
                    "()V",
                    dev.turboism.mapping.verification.contract.StaticSelector.ACCESS_PUBLIC));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.art-mesh-param-ctrl-point.owner-art-mesh-id",
                    FakeArtMeshPoint.class,
                    "drawableId",
                    "()L" + EditorTestFixtures.internal(FakeId.class) + ";"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.art-mesh-param-ctrl-point.set-owner-art-mesh-id",
                    FakeArtMeshPoint.class,
                    "setDrawableId",
                    "(L" + EditorTestFixtures.internal(FakeId.class) + ";)V"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.art-mesh-param-ctrl-point.triangle",
                    FakeArtMeshPoint.class,
                    "trianglePoint",
                    "()L" + EditorTestFixtures.internal(FakeTrianglePoint.class) + ";"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.art-mesh-param-ctrl-point.set-triangle",
                    FakeArtMeshPoint.class,
                    "setTrianglePoint",
                    "(L" + EditorTestFixtures.internal(FakeTrianglePoint.class) + ";)V"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.art-mesh-param-ctrl-point.recovery-point",
                    FakeArtMeshPoint.class,
                    "recoveryPoint",
                    "()L" + EditorTestFixtures.internal(FakeFloat2D.class) + ";"));
            selectors.add(dev.turboism.mapping.verification.contract.StaticSelector.classSelector(
                    "cubism.editor-model.instant-drag-edit-point.class",
                    EditorTestFixtures.internal(FakeInstantDragPoint.class)));
            selectors.add(dev.turboism.mapping.verification.contract.StaticSelector.constructor(
                    "cubism.editor-model.instant-drag-edit-point.create",
                    EditorTestFixtures.internal(FakeInstantDragPoint.class),
                    "(L" + EditorTestFixtures.internal(FakeFloat2D.class) + ";)V",
                    dev.turboism.mapping.verification.contract.StaticSelector.ACCESS_PUBLIC));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.instant-drag-edit-point.canvas-pos",
                    FakeInstantDragPoint.class,
                    "canvasPos",
                    "()L" + EditorTestFixtures.internal(FakeFloat2D.class) + ";"));
            selectors.add(dev.turboism.mapping.verification.contract.StaticSelector.constructor(
                    "cubism.editor-model.point-in-triangle.create",
                    EditorTestFixtures.internal(FakeTrianglePoint.class),
                    "(IDIDID)V",
                    dev.turboism.mapping.verification.contract.StaticSelector.ACCESS_PUBLIC));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.point-in-triangle.pt-index-1", FakeTrianglePoint.class, "index1", "()I"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.point-in-triangle.weight-1", FakeTrianglePoint.class, "weight1", "()D"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.point-in-triangle.pt-index-2", FakeTrianglePoint.class, "index2", "()I"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.point-in-triangle.weight-2", FakeTrianglePoint.class, "weight2", "()D"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.point-in-triangle.pt-index-3", FakeTrianglePoint.class, "index3", "()I"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.point-in-triangle.weight-3", FakeTrianglePoint.class, "weight3", "()D"));
            selectors.add(dev.turboism.mapping.verification.contract.StaticSelector.constructor(
                    "cubism.editor-model.vector2.create",
                    EditorTestFixtures.internal(FakeFloat2D.class),
                    "(FF)V",
                    dev.turboism.mapping.verification.contract.StaticSelector.ACCESS_PUBLIC));
            selectors.add(
                    EditorTestFixtures.method("cubism.editor-model.vector2.set", FakeFloat2D.class, "set", "(FF)V"));
            selectors.add(EditorTestFixtures.method("cubism.editor-model.vector2.x", FakeFloat2D.class, "x", "()F"));
            selectors.add(EditorTestFixtures.method("cubism.editor-model.vector2.y", FakeFloat2D.class, "y", "()F"));

            final List<String> allAliases = selectors.stream()
                    .map(dev.turboism.mapping.verification.contract.StaticSelector::alias)
                    .toList();
            final java.util.LinkedHashSet<String> caps = new java.util.LinkedHashSet<>();
            caps.add(
                    dev.turboism.mapping.verification.selector.EditorParameterControllerReadSelectorContract
                            .CAPABILITY_ID);
            caps.add(
                    dev.turboism.mapping.verification.selector.EditorParameterControllerWriteSelectorContract
                            .CAPABILITY_ID);
            final Map<String, List<String>> capAliases = new LinkedHashMap<>();
            capAliases.put(
                    dev.turboism.mapping.verification.selector.EditorParameterControllerReadSelectorContract
                            .CAPABILITY_ID,
                    allAliases);
            capAliases.put(
                    dev.turboism.mapping.verification.selector.EditorParameterControllerWriteSelectorContract
                            .CAPABILITY_ID,
                    allAliases);
            if (includeSelectLock) {
                caps.add(
                        dev.turboism.mapping.verification.selector.EditorParameterControllerSelectLockSelectorContract
                                .CAPABILITY_ID);
                capAliases.put(
                        dev.turboism.mapping.verification.selector.EditorParameterControllerSelectLockSelectorContract
                                .CAPABILITY_ID,
                        List.of(
                                "cubism.editor-model.param-ctrl-marker.select-lock",
                                "cubism.editor-model.param-ctrl-marker.set-select-lock"));
            }
            return TestVerifiedResolvers.create(
                    includeSelectLock ? "5.3.05" : "5.2.03",
                    dev.turboism.mapping.verification.selector.EditorParameterControllerWriteSelectorContract
                            .ADAPTER_SLICE_ID,
                    caps,
                    capAliases,
                    selectors,
                    NativeParameterControllerBridgeTest.class.getClassLoader());
        }
    }

    public static final class FakeAppController {
        public static FakeAppController INSTANCE;
        final FakeProject project;

        FakeAppController(final FakeProject project) {
            this.project = project;
        }

        public static FakeAppController instance() {
            return INSTANCE;
        }

        public FakeProject currentProject() {
            return project;
        }
    }

    public static final class FakeProject {
        final List<Object> children;

        FakeProject(final FakeAnimFileContent content) {
            this.children = List.of(content);
        }

        public List<Object> children() {
            return children;
        }
    }

    public static final class FakeAnimFileContent {
        final FakeAnimation animation;

        FakeAnimFileContent(final FakeAnimation animation) {
            this.animation = animation;
        }

        public FakeAnimation animation() {
            return animation;
        }
    }

    public static final class FakeAnimation {
        final List<FakeScene> scenes;

        FakeAnimation(final FakeScene scene) {
            this.scenes = List.of(scene);
        }

        public List<FakeScene> scenes() {
            return scenes;
        }
    }

    public static final class FakeMovieInfo {
        int workspaceStart = 0;
        int workspaceEnd = 5;

        public int workspaceStart() {
            return workspaceStart;
        }

        public int workspaceEnd() {
            return workspaceEnd;
        }
    }

    public static final class FakeScene {
        final Object root;
        final FakeCalcOrderSet calcOrderSet;
        final FakeMovieInfo movieInfo = new FakeMovieInfo();

        FakeScene(final Object root, final FakeCalcOrderSet calcOrderSet) {
            this.root = root;
            this.calcOrderSet = calcOrderSet;
        }

        public String name() {
            return "Scene1";
        }

        public Object rootTrack() {
            return root;
        }

        public List<Object> sceneInstances() {
            return List.of("scene-instance-1");
        }

        public FakeMovieInfo movieInfo() {
            return movieInfo;
        }

        public FakeCalcOrderSet calcOrderSet() {
            return calcOrderSet;
        }
    }

    public static final class FakeTrackGroup {
        final List<Object> children;

        FakeTrackGroup(final List<Object> children) {
            this.children = children;
        }

        public List<Object> children() {
            return children;
        }
    }

    public static final class FakeTrackModel {
        final FakeGuid guid;
        final FakeModelSource model;
        final FakeGroupSet groupSet;
        final FakeGroupEffect groupEffect;

        FakeTrackModel(
                final FakeGuid guid,
                final FakeModelSource model,
                final FakeGroupSet groupSet,
                final FakeGroupEffect groupEffect) {
            this.guid = guid;
            this.model = model;
            this.groupSet = groupSet;
            this.groupEffect = groupEffect;
        }

        public FakeGuid guid() {
            return guid;
        }

        public FakeModelSource model() {
            return model;
        }

        public Object resourceRef() {
            return null;
        }

        public FakeGroupSet groupSet() {
            return groupSet;
        }

        public FakeGroupEffect groupEffect() {
            return groupEffect;
        }
    }

    public static final class FakeModelSource {
        final FakeGuid guid;

        FakeModelSource(final String guidValue) {
            this.guid = new FakeGuid(guidValue);
        }

        public FakeGuid guid() {
            return guid;
        }

        public Object file() {
            return null;
        }
    }

    public static final class FakeGuid {
        final String value;

        FakeGuid(final String value) {
            this.value = value;
        }

        public String value() {
            return value;
        }
    }

    public static final class FakeId {
        final String value;

        public FakeId(final String value) {
            this.value = value;
        }

        public String value() {
            return value;
        }
    }

    public static final class FakeUndoEdit {
        final List<Object> undos = new ArrayList<>();

        public boolean add(final Object undo, final boolean merge) {
            undos.add(undo);
            return true;
        }
    }

    @FunctionalInterface
    public interface FakeUndoListener {
        void onUndo(Object event);
    }

    public static final class FakeSimpleUndo {
        final String label;
        final Object target;

        public FakeSimpleUndo(final String label, final Object target, final Object unused) {
            this.label = label;
            this.target = target;
        }

        public boolean addListener(final FakeUndoListener listener) {
            return true;
        }
    }

    public static final class FakeAttr {
        final FakeId id;
        double value = 100.0;
        int lastFrame = -1;

        FakeAttr(final String attrId) {
            this.id = new FakeId(attrId);
        }

        public FakeId id() {
            return id;
        }

        public Object getValue(final int frame) {
            return value;
        }

        public void setValueAuto(final int frame, final Object newValue) {
            this.lastFrame = frame;
            this.value = ((Number) newValue).doubleValue();
        }
    }

    public static final class FakeGroupEffect {
        final List<FakeAttr> attrs = new ArrayList<>();
        int removeAttrCalls;

        public FakeAttr[] attrArray() {
            return attrs.toArray(new FakeAttr[0]);
        }

        public Object addMarkerAttrs(final FakeMarker marker) {
            attrs.add(new FakeAttr("ParamCtrlGroupBlend_" + marker.guid.value));
            return "add-attr-undo:" + marker.guid.value;
        }

        public Object removeMarkerAttrs(final FakeMarker marker) {
            removeAttrCalls++;
            attrs.removeIf(a -> a.id.value.contains(marker.guid.value));
            return "remove-attr-undo:" + marker.guid.value;
        }

        FakeAttr findAttrContaining(final String guid) {
            return attrs.stream()
                    .filter(a -> a.id.value.contains(guid))
                    .findFirst()
                    .orElseThrow();
        }
    }

    public static final class FakeGroupSet {
        final FakeGuid trackGuid;
        final List<FakeMarker> markers = new ArrayList<>();
        final List<FakePoint> points = new ArrayList<>();
        boolean dirty;

        FakeGroupSet(final FakeGuid trackGuid) {
            this.trackGuid = trackGuid;
        }

        public List<FakeMarker> markers() {
            return markers;
        }

        public Object addMarker(final FakeMarker marker) {
            marker.trackGuid = trackGuid;
            markers.add(marker);
            return "add-marker-undo:" + marker.guid.value;
        }

        public Object removeMarker(final FakeMarker marker) {
            markers.remove(marker);
            return "remove-marker-undo:" + marker.guid.value;
        }

        public List<FakePoint> points() {
            return points;
        }

        public Object addPoint(final FakePoint point) {
            points.add(point);
            return "add-point-undo:" + point.guid.value;
        }

        public Object removePoint(final FakePoint point) {
            points.remove(point);
            return "remove-point-undo:" + point.guid.value;
        }

        public void setDirty() {
            this.dirty = true;
        }

        public Object point(final Object guid) {
            if (guid instanceof FakeGuid g) {
                for (final FakePoint pt : points) {
                    if (g.value.equals(pt.guid.value)) {
                        return pt;
                    }
                }
            }
            return null;
        }
    }

    public static final class FakeFloatColor {
        float red;
        float green;
        float blue;
        float alpha;

        FakeFloatColor(final float red, final float green, final float blue, final float alpha) {
            this.red = red;
            this.green = green;
            this.blue = blue;
            this.alpha = alpha;
        }

        public float red() {
            return red;
        }

        public float green() {
            return green;
        }

        public float blue() {
            return blue;
        }

        public float alpha() {
            return alpha;
        }

        public void setRed(final float red) {
            this.red = red;
        }

        public void setGreen(final float green) {
            this.green = green;
        }

        public void setBlue(final float blue) {
            this.blue = blue;
        }

        public void setAlpha(final float alpha) {
            this.alpha = alpha;
        }
    }

    public abstract static class FakeMarker {
        private static int nextId = 1;
        final FakeGuid guid;
        FakeGuid trackGuid = new FakeGuid("track-guid-1");
        String name = "";
        boolean standAlone;
        final List<FakeId> controlParams = new ArrayList<>();
        FakeAssessor assessor;
        final FakeFloatColor pointColor = new FakeFloatColor(1.0f, 0.5f, 0.25f, 1.0f);
        boolean selectLock;

        FakeMarker() {
            this.guid = new FakeGuid("marker-guid-" + (nextId++));
        }

        FakeMarker(final String explicitGuid) {
            this.guid = new FakeGuid(explicitGuid);
        }

        public FakeGuid guid() {
            return guid;
        }

        public FakeGuid trackGuid() {
            return trackGuid;
        }

        public FakeFloatColor pointColor() {
            return pointColor;
        }

        public boolean isSelectLock() {
            return selectLock;
        }

        public void setSelectLock(final boolean selectLock) {
            this.selectLock = selectLock;
        }

        public String name() {
            return name;
        }

        public void setName(final String name) {
            this.name = name;
        }

        public boolean standAlone() {
            return standAlone;
        }

        public Object setStandAlone(final boolean standAlone) {
            this.standAlone = standAlone;
            return "standalone-undo";
        }

        public List<FakeId> controlParamIds() {
            return controlParams;
        }

        public Object addOrRemoveControlParam(final FakeId id, final boolean add) {
            if (add) {
                controlParams.add(id);
            } else {
                controlParams.removeIf(existing -> existing.value.equals(id.value));
            }
            return "param-undo";
        }

        public List<FakeGuid> pointGuids() {
            return List.of();
        }

        public FakeAssessor assessor() {
            return assessor;
        }

        public Object setAssessor(final FakeAssessor assessor) {
            this.assessor = assessor;
            return "assessor-undo";
        }
    }

    public static final class FakeSingleMarker extends FakeMarker {
        FakeGuid pointGuid;

        public FakeSingleMarker() {}

        public FakeSingleMarker(final String explicitGuid) {
            super(explicitGuid);
        }

        public FakeSingleMarker(final FakeGuid trackGuid, final FakePoint point, final String name) {
            this.trackGuid = trackGuid;
            this.pointGuid = point.guid;
            this.name = name;
        }

        public FakeGuid pointGuid() {
            return pointGuid;
        }

        public Object setPointGuid(final FakeGuid pointGuid) {
            this.pointGuid = pointGuid;
            return "set-point-guid-undo";
        }

        @Override
        public List<FakeGuid> pointGuids() {
            return pointGuid != null ? List.of(pointGuid) : List.of();
        }
    }

    public static final class FakeLineMarker extends FakeMarker {
        FakeGuid startPointGuid;
        FakeGuid endPointGuid;

        public FakeLineMarker() {}

        public FakeLineMarker(
                final FakeGuid trackGuid, final FakePoint startPoint, final FakePoint endPoint, final String name) {
            this.startPointGuid = startPoint.guid;
            this.endPointGuid = endPoint.guid;
            this.name = name;
        }

        public FakeGuid startPointGuid() {
            return startPointGuid;
        }

        public FakeGuid endPointGuid() {
            return endPointGuid;
        }

        public Object setStartPointGuid(final FakeGuid startPointGuid) {
            this.startPointGuid = startPointGuid;
            return "set-start-point-guid-undo";
        }

        public Object setEndPointGuid(final FakeGuid endPointGuid) {
            this.endPointGuid = endPointGuid;
            return "set-end-point-guid-undo";
        }

        @Override
        public List<FakeGuid> pointGuids() {
            final List<FakeGuid> out = new ArrayList<>();
            if (startPointGuid != null) {
                out.add(startPointGuid);
            }
            if (endPointGuid != null) {
                out.add(endPointGuid);
            }
            return out;
        }
    }

    public abstract static class FakePoint {
        private static int nextPointId = 1;
        final FakeGuid guid = new FakeGuid("point-guid-" + (nextPointId++));

        public FakeGuid guid() {
            return guid;
        }

        public abstract boolean canUseEffector();
    }

    public static final class FakeArtMeshPoint extends FakePoint {
        FakeId drawableId;
        FakeTrianglePoint trianglePoint;
        final FakeFloat2D recoveryPoint = new FakeFloat2D(0f, 0f);

        public FakeArtMeshPoint() {}

        @Override
        public boolean canUseEffector() {
            return true;
        }

        public FakeId drawableId() {
            return drawableId;
        }

        public void setDrawableId(final FakeId drawableId) {
            this.drawableId = drawableId;
        }

        public FakeTrianglePoint trianglePoint() {
            return trianglePoint;
        }

        public void setTrianglePoint(final FakeTrianglePoint trianglePoint) {
            this.trianglePoint = trianglePoint;
        }

        public FakeFloat2D recoveryPoint() {
            return recoveryPoint;
        }
    }

    public static final class FakeInstantDragPoint extends FakePoint {
        final FakeFloat2D canvasPos;

        public FakeInstantDragPoint(final FakeFloat2D canvasPos) {
            this.canvasPos = canvasPos;
        }

        @Override
        public boolean canUseEffector() {
            return false;
        }

        public FakeFloat2D canvasPos() {
            return canvasPos;
        }
    }

    public static final class FakeTrianglePoint {
        final int index1;
        final double weight1;
        final int index2;
        final double weight2;
        final int index3;
        final double weight3;

        public FakeTrianglePoint(
                final int index1,
                final double weight1,
                final int index2,
                final double weight2,
                final int index3,
                final double weight3) {
            this.index1 = index1;
            this.weight1 = weight1;
            this.index2 = index2;
            this.weight2 = weight2;
            this.index3 = index3;
            this.weight3 = weight3;
        }

        public int index1() {
            return index1;
        }

        public double weight1() {
            return weight1;
        }

        public int index2() {
            return index2;
        }

        public double weight2() {
            return weight2;
        }

        public int index3() {
            return index3;
        }

        public double weight3() {
            return weight3;
        }
    }

    public static final class FakeFloat2D {
        float x;
        float y;

        public FakeFloat2D(final float x, final float y) {
            this.x = x;
            this.y = y;
        }

        public void set(final float x, final float y) {
            this.x = x;
            this.y = y;
        }

        public float x() {
            return x;
        }

        public float y() {
            return y;
        }
    }

    public abstract static class FakeAssessor {
        final FakeGuid targetGuid;
        final FakeGuid targetTrackGuid;

        protected FakeAssessor(final FakeMarker owner, final FakeMarker target) {
            this.targetGuid = target.guid;
            this.targetTrackGuid = target.trackGuid;
        }

        public FakeGuid targetGuid() {
            return targetGuid;
        }

        public FakeGuid targetTrackGuid() {
            return targetTrackGuid;
        }
    }

    public static final class FakeSingleAssessor extends FakeAssessor {
        public FakeSingleAssessor(final FakeSingleMarker owner, final FakeSingleMarker target) {
            super(owner, target);
        }
    }

    public static final class FakeDirectionAssessor extends FakeAssessor {
        public FakeDirectionAssessor(final FakeLineMarker owner, final FakeLineMarker target) {
            super(owner, target);
        }
    }

    public static final class FakeAimAssessor extends FakeAssessor {
        boolean enablePreStartContact;
        boolean enablePostEndContact;

        public FakeAimAssessor(final FakeLineMarker owner, final FakeSingleMarker target) {
            super(owner, target);
        }

        public boolean isEnablePreStartContact() {
            return enablePreStartContact;
        }

        public void setEnablePreStartContact(final boolean enablePreStartContact) {
            this.enablePreStartContact = enablePreStartContact;
        }

        public boolean isEnablePostEndContact() {
            return enablePostEndContact;
        }

        public void setEnablePostEndContact(final boolean enablePostEndContact) {
            this.enablePostEndContact = enablePostEndContact;
        }
    }

    public static final class FakeAreaAssessor extends FakeAssessor {
        boolean enablePreStartContact;
        boolean enablePostEndContact;

        public FakeAreaAssessor(final FakeSingleMarker owner, final FakeLineMarker target) {
            super(owner, target);
        }

        public boolean isEnablePreStartContact() {
            return enablePreStartContact;
        }

        public void setEnablePreStartContact(final boolean enablePreStartContact) {
            this.enablePreStartContact = enablePreStartContact;
        }

        public boolean isEnablePostEndContact() {
            return enablePostEndContact;
        }

        public void setEnablePostEndContact(final boolean enablePostEndContact) {
            this.enablePostEndContact = enablePostEndContact;
        }
    }

    public static final class FakeCalcOrderSet {
        int refreshCalls;

        public List<Object> list() {
            return List.of();
        }

        public void setList(final List<Object> list) {}

        public void refresh(final FakeScene scene) {
            refreshCalls++;
        }

        public Object undo() {
            return "calc-order-undo";
        }
    }

    public static final class FakeCalcGroupInfo {
        final FakeGroup group = new FakeGroup();

        public FakeGuid trackGuid() {
            return new FakeGuid("track-guid-1");
        }

        public boolean enabled() {
            return true;
        }

        public void setEnabled(final boolean enabled) {}

        public FakeGroup groupFromScene(final FakeScene scene) {
            return group;
        }
    }

    public static final class FakeGroup {
        public FakeGuid headGuid() {
            return new FakeGuid("head-guid-1");
        }

        public List<FakeMarker> markers() {
            return List.of();
        }
    }

    public static final class FakeBakeUtils {
        public static FakeBakeUtils INSTANCE;
        int previewBakeCalls;
        Boolean lastApplyFlag;
        int clearPreviewCacheCalls;
        int refreshPreviewCacheCalls;
        boolean nextResult = true;
        Object activeFrame = new Object();

        public List<FakeCalcGroupInfo> bakeGroups(final FakeScene scene) {
            return List.of(new FakeCalcGroupInfo());
        }

        public boolean previewBake(final FakeScene scene, final List<Object> groups, final boolean apply) {
            previewBakeCalls++;
            lastApplyFlag = apply;
            return nextResult;
        }

        public void clearPreviewCache(final FakeScene scene) {
            clearPreviewCacheCalls++;
        }

        public boolean hasPreviewCacheForFrame(final FakeScene scene, final int frame) {
            return frame == 0;
        }

        public int countPreviewCachedFrames(final FakeScene scene, final Object range) {
            return 1;
        }

        public Object refreshPreviewCacheFrame(final Object sceneInstance, final int frame) {
            refreshPreviewCacheCalls++;
            return new Object();
        }

        public Object activeFrame() {
            return activeFrame;
        }

        public Object importJson(final Object groupSet, final String json) {
            return null;
        }

        public String exportJson(final Object groupSet) {
            return "{}";
        }
    }
}
