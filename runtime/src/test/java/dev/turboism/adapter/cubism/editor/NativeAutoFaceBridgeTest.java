package dev.turboism.adapter.cubism.editor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.editor.bridge.*;
import dev.turboism.adapter.cubism.editor.bridge.NativeAutoFaceBridge;
import dev.turboism.adapter.cubism.editor.history.decoder.NativeHistoryDecodeResult;
import dev.turboism.adapter.cubism.editor.history.decoder.NativeHistoryDecoderRegistry;
import dev.turboism.adapter.cubism.editor.model.ModelExtensionLifecycleEvents;
import dev.turboism.adapter.cubism.editor.physics.PhysicsAuthoringRuntime;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringTransactionCoordinator;
import dev.turboism.adapter.cubism.editor.transaction.EditorRefreshRequirement;
import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.runtime.RuntimeScheduler;
import dev.turboism.mapping.verification.StaticSelector;
import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.history.HistorySnapshot;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.AutoFace;
import dev.turboism.sdk.cubism.model.AutoFaceDeformerRequest;
import dev.turboism.sdk.cubism.model.AutoFaceModelStatus;
import dev.turboism.sdk.cubism.model.AutoFaceMotionRequest;
import dev.turboism.sdk.cubism.model.AutoFacePartSlot;
import dev.turboism.sdk.cubism.model.PartId;
import dev.turboism.sdk.cubism.modeling.ModelExtensionLifecycleEvent;
import dev.turboism.testkit.RuntimeTestKit;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

final class NativeAutoFaceBridgeTest {

    @Test
    void modelStatusDetectsLocalOnnxFilesWithoutNetworkOrOrtInitialization(@TempDir final Path tempDir)
            throws Exception {
        final String previous = System.getProperty(NativeAutoFaceBridge.DATA_DIR_PROPERTY);
        try {
            System.setProperty(NativeAutoFaceBridge.DATA_DIR_PROPERTY, tempDir.toString());

            final AutoFaceModelStatus missingAll = NativeAutoFaceBridge.modelStatus();
            assertFalse(missingAll.ready());
            assertFalse(missingAll.xyModelPresent());
            assertFalse(missingAll.fourCornerModelPresent());
            assertEquals(
                    List.of(
                            NativeAutoFaceBridge.XY_MODEL_RELATIVE_PATH,
                            NativeAutoFaceBridge.FOUR_CORNER_MODEL_RELATIVE_PATH),
                    missingAll.missingModelFiles());

            final Path aiDir = tempDir.resolve("data/AI");
            Files.createDirectories(aiDir);
            Files.writeString(aiDir.resolve("face_deformer_xy.onnx"), "stub-xy");

            final AutoFaceModelStatus onlyXy = NativeAutoFaceBridge.modelStatus();
            assertFalse(onlyXy.ready());
            assertTrue(onlyXy.xyModelPresent());
            assertFalse(onlyXy.fourCornerModelPresent());
            assertEquals(List.of(NativeAutoFaceBridge.FOUR_CORNER_MODEL_RELATIVE_PATH), onlyXy.missingModelFiles());

            Files.writeString(aiDir.resolve("face_deformer_4corner.onnx"), "stub-4corner");
            final AutoFaceModelStatus ready = NativeAutoFaceBridge.modelStatus();
            assertTrue(ready.ready());
            assertTrue(ready.xyModelPresent());
            assertTrue(ready.fourCornerModelPresent());
            assertTrue(ready.missingModelFiles().isEmpty());
        } finally {
            if (previous == null) {
                System.clearProperty(NativeAutoFaceBridge.DATA_DIR_PROPERTY);
            } else {
                System.setProperty(NativeAutoFaceBridge.DATA_DIR_PROPERTY, previous);
            }
        }
    }

    @Test
    void generateMotionFailsClosedWhenLocalOnnxFilesAreMissing(@TempDir final Path tempDir) throws Exception {
        final String previous = System.getProperty(NativeAutoFaceBridge.DATA_DIR_PROPERTY);
        try {
            System.setProperty(NativeAutoFaceBridge.DATA_DIR_PROPERTY, tempDir.toString());
            final VerifiedMemberResolver resolver = TestVerifiedResolvers.create(
                    "5.3.05",
                    "fixture",
                    Set.of("cubism.editor-model.objects.read"),
                    Map.of("cubism.editor-model.objects.read", List.of("cubism.editor-model.objects.read.dummy")),
                    List.of(EditorTestFixtures.method(
                            "cubism.editor-model.objects.read.dummy",
                            Object.class,
                            "toString",
                            "()Ljava/lang/String;")),
                    NativeAutoFaceBridgeTest.class.getClassLoader());
            final AutoFaceMotionRequest xyOnly = new AutoFaceMotionRequest(
                    Map.of(AutoFacePartSlot.FACE, new DeformerId("WarpFace")),
                    new ParameterId("ParamAngleX"),
                    new ParameterId("ParamAngleY"),
                    false);
            final IllegalStateException missingXy = assertThrows(
                    IllegalStateException.class,
                    () -> NativeAutoFaceBridge.generateMotion(
                            resolver, (id, m) -> {}, null, "model-1", new Object(), new Object(), xyOnly));
            assertTrue(missingXy.getMessage().contains("ONNX"));

            // Create only XY model and request 4-corner generation -> must still fail closed
            final Path aiDir = tempDir.resolve("data/AI");
            Files.createDirectories(aiDir);
            Files.writeString(aiDir.resolve("face_deformer_xy.onnx"), "stub-xy");
            final AutoFaceMotionRequest withCorners = new AutoFaceMotionRequest(
                    Map.of(AutoFacePartSlot.FACE, new DeformerId("WarpFace")),
                    new ParameterId("ParamAngleX"),
                    new ParameterId("ParamAngleY"),
                    true);
            final IllegalStateException missing4Corner = assertThrows(
                    IllegalStateException.class,
                    () -> NativeAutoFaceBridge.generateMotion(
                            resolver, (id, m) -> {}, null, "model-1", new Object(), new Object(), withCorners));
            assertTrue(missing4Corner.getMessage().contains("4-corner"));
        } finally {
            if (previous == null) {
                System.clearProperty(NativeAutoFaceBridge.DATA_DIR_PROPERTY);
            } else {
                System.setProperty(NativeAutoFaceBridge.DATA_DIR_PROPERTY, previous);
            }
        }
    }

    @Test
    void failsClosedWhenAutoFaceWriteCapabilityIsNotAuthorized(@TempDir final Path tempDir) {
        final String previous = System.getProperty(NativeAutoFaceBridge.DATA_DIR_PROPERTY);
        try {
            System.setProperty(NativeAutoFaceBridge.DATA_DIR_PROPERTY, tempDir.toString());
            final VerifiedMemberResolver resolver = TestVerifiedResolvers.create(
                    "5.3.05",
                    "fixture",
                    Set.of("cubism.editor-model.objects.read"),
                    Map.of("cubism.editor-model.objects.read", List.of("cubism.editor-model.objects.read.dummy")),
                    List.of(EditorTestFixtures.method(
                            "cubism.editor-model.objects.read.dummy",
                            Object.class,
                            "toString",
                            "()Ljava/lang/String;")),
                    NativeAutoFaceBridgeTest.class.getClassLoader());
            final EditorDocumentReadAccess access = new EditorDocumentReadAccess(resolver, (id, m) -> {}, null, null);
            final AutoFace autoFace = access.autoFace("model-1", new Object(), new Object());

            assertFalse(autoFace.modelStatus().ready());
            assertThrows(
                    UnsupportedOperationException.class,
                    () -> autoFace.generateDeformers(
                            new AutoFaceDeformerRequest(Map.of(AutoFacePartSlot.FACE, new PartId("PartFace")))));
            assertThrows(
                    UnsupportedOperationException.class,
                    () -> autoFace.generateMotion(new AutoFaceMotionRequest(
                            Map.of(AutoFacePartSlot.FACE, new DeformerId("WarpFace")),
                            new ParameterId("ParamAngleX"),
                            new ParameterId("ParamAngleY"),
                            false)));
        } finally {
            if (previous == null) {
                System.clearProperty(NativeAutoFaceBridge.DATA_DIR_PROPERTY);
            } else {
                System.setProperty(NativeAutoFaceBridge.DATA_DIR_PROPERTY, previous);
            }
        }
    }

    @Test
    void unauthorizedAutoFaceWritesRejectBeforePublishingBeforeVeto(@TempDir final Path tempDir) {
        final String previous = System.getProperty(NativeAutoFaceBridge.DATA_DIR_PROPERTY);
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try {
            System.setProperty(NativeAutoFaceBridge.DATA_DIR_PROPERTY, tempDir.toString());
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            final RuntimeEventBroker.Owner owner = broker.admit("dev.example.autoface.authorder");
            owner.activate();

            final AtomicInteger interceptCalls = new AtomicInteger();
            broker.subscribe(owner.key(), ModelExtensionLifecycleEvent.BeforeVeto.class, e -> {
                interceptCalls.incrementAndGet();
                e.cancel("vetoed by subscriber");
            });

            final ModelExtensionLifecycleEvents lifecycle = new ModelExtensionLifecycleEvents();
            lifecycle.attachEventBroker(broker);

            final VerifiedMemberResolver resolver = TestVerifiedResolvers.create(
                    "5.3.05",
                    "fixture",
                    Set.of("cubism.editor-model.objects.read"),
                    Map.of("cubism.editor-model.objects.read", List.of("cubism.editor-model.objects.read.dummy")),
                    List.of(EditorTestFixtures.method(
                            "cubism.editor-model.objects.read.dummy",
                            Object.class,
                            "toString",
                            "()Ljava/lang/String;")),
                    NativeAutoFaceBridgeTest.class.getClassLoader());
            final EditorDocumentReadAccess access = new EditorDocumentReadAccess(resolver, (id, m) -> {}, null, null);
            access.bindModelExtensionLifecycleEvents(lifecycle);
            final AutoFace autoFace = access.autoFace("model-1", new Object(), new Object());

            final UnsupportedOperationException deformerError = assertThrows(
                    UnsupportedOperationException.class,
                    () -> autoFace.generateDeformers(
                            new AutoFaceDeformerRequest(Map.of(AutoFacePartSlot.FACE, new PartId("PartFace")))));
            assertTrue(deformerError.getMessage().contains("Auto Facial Motion authoring"));

            final UnsupportedOperationException motionError = assertThrows(
                    UnsupportedOperationException.class,
                    () -> autoFace.generateMotion(new AutoFaceMotionRequest(
                            Map.of(AutoFacePartSlot.FACE, new DeformerId("WarpFace")),
                            new ParameterId("ParamAngleX"),
                            new ParameterId("ParamAngleY"),
                            false)));
            assertTrue(motionError.getMessage().contains("Auto Facial Motion authoring"));

            final UnsupportedOperationException sliderError = assertThrows(
                    UnsupportedOperationException.class,
                    () -> autoFace.adjustMotionSliders(new AutoFace.MotionSliderAdjustmentRequest(
                            Map.of(AutoFace.MotionRegion.FACE, 15), Map.of())));
            assertTrue(sliderError.getMessage().contains("Auto Facial Motion slider adjustment"));

            assertEquals(
                    0, interceptCalls.get(), "Unauthorized AutoFace writes must not invoke BeforeVeto subscribers");
        } finally {
            scheduler.shutdown();
            if (previous == null) {
                System.clearProperty(NativeAutoFaceBridge.DATA_DIR_PROPERTY);
            } else {
                System.setProperty(NativeAutoFaceBridge.DATA_DIR_PROPERTY, previous);
            }
        }
    }

    @Test
    void generateDeformersAppliesAllSlotsInOrderIntoOuterEditAndAttachesUndoListener() {
        final FakeHostUndoState state = new FakeHostUndoState(true);
        final VerifiedMemberResolver resolver = buildAutoFaceUndoResolver(state, true);
        final FakeEditObject edit = new FakeEditObject(state);
        final FakeModelDoc doc = new FakeModelDoc(edit);
        final FakeModelSource source = new FakeModelSource();
        final FakeModel model = new FakeModel();
        final PhysicsAuthoringRuntime runtime = new PhysicsAuthoringRuntime(
                write -> {
                    final var contribution = write.contribution(() -> false);
                    state.lastRefreshRequirements = contribution.refreshRequirements();
                    final Object activeEdit = doc.editBegin(contribution.standaloneLabel());
                    try {
                        contribution.undoAdmission().admit(activeEdit, contribution.standaloneLabel());
                        contribution.mutation().run();
                        assertTrue(contribution.applied().getAsBoolean());
                        contribution.afterCommit().run();
                    } finally {
                        doc.editEnd(activeEdit);
                    }
                },
                resolver,
                (subject, label) -> {});

        NativeAutoFaceBridge.generateDeformers(
                resolver,
                (id, m) -> {},
                runtime,
                "model-1",
                source,
                model,
                new AutoFaceDeformerRequest(Map.of(AutoFacePartSlot.FACE, new PartId("PartFace"))));

        assertEquals(List.of(FakeSlot.values()), state.appliedSlots, "must invoke apply-slot for every slot in order");
        assertEquals(FakeSlot.values().length, state.applySlotEditObjects.size());
        assertTrue(
                state.applySlotEditObjects.stream().allMatch(e -> e == edit),
                "every slot application must target the outer coordinator edit object");
        assertEquals(1, state.editBeginCount, "must open exactly one outer edit without nested beginEdit");
        assertEquals(1, state.editEndCount, "must close exactly one outer edit without nested endEdit");
        assertEquals(1, state.functionListenerCount, "must attach autoface undo function listener to outer edit");
        assertEquals(1, edit.functionListeners.size());
        assertTrue(
                edit.functionListeners.get(0) instanceof FakeDeformerUndoListener,
                "registered function listener must be the native deformer undo listener");
        assertEquals(1, source.updateInstancesCount, "must refresh model instances after applying slots");
        assertEquals(1, state.generateDeformersCount, "only assigned slots should create deformers");
        assertEquals(1, state.postCommitCallbackCount, "5.2.03+ post-commit callback must run in afterCommit");
        assertTrue(
                state.lastRefreshRequirements.containsAll(Set.of(
                        EditorRefreshRequirement.MODEL_INSTANCES,
                        EditorRefreshRequirement.DEFORMER_PALETTE,
                        EditorRefreshRequirement.PART_PALETTE,
                        EditorRefreshRequirement.CANVAS,
                        EditorRefreshRequirement.MARK_DIRTY)),
                "refresh requirements must include DEFORMER_PALETTE and PART_PALETTE");
    }

    @Test
    void generateDeformersSkipsPostCommitCallbackWhenOptionalSelectorsAbsent() {
        final FakeHostUndoState state = new FakeHostUndoState(true);
        final VerifiedMemberResolver resolver = buildAutoFaceUndoResolver(state, false);
        final FakeEditObject edit = new FakeEditObject(state);
        final FakeModelDoc doc = new FakeModelDoc(edit);
        final FakeModelSource source = new FakeModelSource();
        final FakeModel model = new FakeModel();
        final PhysicsAuthoringRuntime runtime = immediateRuntime(doc, resolver);

        NativeAutoFaceBridge.generateDeformers(
                resolver,
                (id, m) -> {},
                runtime,
                "model-1",
                source,
                model,
                new AutoFaceDeformerRequest(Map.of(AutoFacePartSlot.FACE, new PartId("PartFace"))));

        assertEquals(List.of(FakeSlot.values()), state.appliedSlots);
        assertEquals(1, state.functionListenerCount);
        assertEquals(0, state.postCommitCallbackCount, "5.0.00-5.2.02 must skip optional post-commit callback");
        assertEquals(1, state.editBeginCount);
        assertEquals(1, state.editEndCount);
    }

    @Test
    void generateDeformersRollsBackViaCoordinatorWhenHostSilentlyDropsCreation() {
        dev.turboism.adapter.cubism.editor.host.EditorHostThread.dispatch("auto-face rollback test", () -> {
            final FakeHostUndoState state = new FakeHostUndoState(true);
            state.dropDeformerCreation = true;
            final VerifiedMemberResolver resolver = buildAutoFaceUndoResolver(state);
            final FakeEditObject edit = new FakeEditObject(state);
            final FakeModelSource source = new FakeModelSource();
            final FakeModel model = new FakeModel();
            final java.util.List<String> events = new java.util.ArrayList<>();
            final EditorAuthoringTransactionCoordinator.Binding binding =
                    new EditorAuthoringTransactionCoordinator.Binding(
                            "test", "doc", 1, "model-1", 1, Thread.currentThread());
            final EditorAuthoringTransactionCoordinator coordinator =
                    new EditorAuthoringTransactionCoordinator(new EditorAuthoringTransactionCoordinator.Host() {
                        @Override
                        public boolean isCurrent(final EditorAuthoringTransactionCoordinator.Binding b) {
                            return true;
                        }

                        @Override
                        public HistorySnapshot history(final EditorAuthoringTransactionCoordinator.Binding b) {
                            return new HistorySnapshot(
                                    HistorySnapshot.Availability.AVAILABLE,
                                    1,
                                    0,
                                    0,
                                    List.of(),
                                    false,
                                    false,
                                    "doc",
                                    "manager");
                        }

                        @Override
                        public Object beginEdit(
                                final EditorAuthoringTransactionCoordinator.Binding b, final String label) {
                            events.add("begin");
                            return edit;
                        }

                        @Override
                        public void undoEditGroup(
                                final EditorAuthoringTransactionCoordinator.Binding b, final Object activeEdit) {
                            events.add("rollback");
                        }

                        @Override
                        public void endEdit(
                                final EditorAuthoringTransactionCoordinator.Binding b,
                                final Object activeEdit,
                                final boolean aborted) {
                            events.add("end:" + aborted);
                        }

                        @Override
                        public void refresh(
                                final EditorAuthoringTransactionCoordinator.Binding b,
                                final java.util.Set<
                                                dev.turboism.adapter.cubism.editor.transaction.EditorRefreshRequirement>
                                        requirements) {
                            events.add("refresh");
                        }

                        @Override
                        public java.util.Optional<String> prepareHistoryMetadata(
                                final EditorAuthoringTransactionCoordinator.Binding b,
                                final Object activeEdit,
                                final String id,
                                final dev.turboism.sdk.cubism.history.HistoryEntryDetail detail,
                                final java.util.Optional<dev.turboism.sdk.cubism.history.HistoryAction> action) {
                            return java.util.Optional.empty();
                        }

                        @Override
                        public java.util.Optional<String> committedHistoryEntryId(
                                final EditorAuthoringTransactionCoordinator.Binding b,
                                final HistorySnapshot before,
                                final HistorySnapshot after,
                                final String id,
                                final String label) {
                            return java.util.Optional.of("entry-1");
                        }

                        @Override
                        public String diagnosticId(final String code, final Throwable failure) {
                            return code;
                        }
                    });
            final PhysicsAuthoringRuntime runtime = new PhysicsAuthoringRuntime(
                    write -> coordinator.mutateEnvelopeOrStandalone(
                            binding,
                            write.contribution(() -> model.allDeformers().isEmpty())),
                    resolver,
                    (subject, label) -> {});

            final IllegalStateException failure = assertThrows(
                    IllegalStateException.class,
                    () -> NativeAutoFaceBridge.generateDeformers(
                            resolver,
                            (id, m) -> {},
                            runtime,
                            "model-1",
                            source,
                            model,
                            new AutoFaceDeformerRequest(Map.of(AutoFacePartSlot.FACE, new PartId("PartFace")))));
            assertTrue(
                    failure.getMessage().contains("ROLLED_BACK"), "Expected ROLLED_BACK, got: " + failure.getMessage());
            assertEquals(List.of("begin", "rollback", "end:true"), events);
            return null;
        });
    }

    @Test
    void generateDeformersPassesPerPartDefaultDivisionsAndAppliesOverrides() {
        final FakeHostUndoState state = new FakeHostUndoState(true);
        final VerifiedMemberResolver resolver = buildAutoFaceUndoResolver(state);
        final FakeEditObject edit = new FakeEditObject(state);
        final FakeModelDoc doc = new FakeModelDoc(edit);
        final FakeModelSource source = new FakeModelSource();
        final FakeModel model = new FakeModel();
        final PhysicsAuthoringRuntime runtime = immediateRuntime(doc, resolver);

        final Map<AutoFacePartSlot, PartId> parts = new LinkedHashMap<>();
        parts.put(AutoFacePartSlot.FACE, new PartId("PartFace"));
        parts.put(AutoFacePartSlot.LEFT_EYE, new PartId("PartEyeL"));
        parts.put(AutoFacePartSlot.MOUTH, new PartId("PartMouth"));
        parts.put(AutoFacePartSlot.LEFT_EYE_BALL, new PartId("PartEyeBallL"));

        // 1. Without overrides: native per-part conversion defaults must be preserved (never empty map).
        NativeAutoFaceBridge.generateDeformers(
                resolver, (id, m) -> {}, runtime, "model-1", source, model, new AutoFaceDeformerRequest(parts));

        assertEquals(4, state.lastDivisionsMap.size(), "must pass a populated divisions holder per requested slot");
        assertDivisions(state.lastDivisionsMap.get(FakeSlot.FACE), 2, 2, 2, 3);
        assertDivisions(state.lastDivisionsMap.get(FakeSlot.LEFT_EYE), 2, 2, 3, 3);
        assertDivisions(state.lastDivisionsMap.get(FakeSlot.MOUTH), 2, 2, 3, 2);
        assertDivisions(state.lastDivisionsMap.get(FakeSlot.LEFT_EYE_BALL), 2, 2, 2, 2);

        // 2. With partial divisionOverrides: overridden slots apply custom values, others keep per-part defaults.
        final Map<AutoFacePartSlot, AutoFaceDeformerRequest.Divisions> overrides = Map.of(
                AutoFacePartSlot.FACE, new AutoFaceDeformerRequest.Divisions(4, 5, 6, 7),
                AutoFacePartSlot.MOUTH, new AutoFaceDeformerRequest.Divisions(2, 3, 1, 100));
        NativeAutoFaceBridge.generateDeformers(
                resolver,
                (id, m) -> {},
                runtime,
                "model-1",
                source,
                model,
                new AutoFaceDeformerRequest(parts, overrides));

        assertDivisions(state.lastDivisionsMap.get(FakeSlot.FACE), 4, 5, 6, 7);
        assertDivisions(state.lastDivisionsMap.get(FakeSlot.LEFT_EYE), 2, 2, 3, 3);
        assertDivisions(state.lastDivisionsMap.get(FakeSlot.MOUTH), 2, 3, 1, 100);
        assertDivisions(state.lastDivisionsMap.get(FakeSlot.LEFT_EYE_BALL), 2, 2, 2, 2);
    }

    @Test
    void validationRejectsOutOfRangeDivisionsAndSliderRequests() {
        assertThrows(IllegalArgumentException.class, () -> new AutoFaceDeformerRequest.Divisions(1, 2, 2, 2));
        assertThrows(IllegalArgumentException.class, () -> new AutoFaceDeformerRequest.Divisions(2, 101, 2, 2));
        assertThrows(IllegalArgumentException.class, () -> new AutoFaceDeformerRequest.Divisions(2, 2, 0, 2));
        assertThrows(IllegalArgumentException.class, () -> new AutoFaceDeformerRequest.Divisions(2, 2, 2, 101));

        // Division override for unassigned slot must be rejected
        assertThrows(
                IllegalArgumentException.class,
                () -> new AutoFaceDeformerRequest(
                        Map.of(AutoFacePartSlot.FACE, new PartId("PartFace")),
                        Map.of(AutoFacePartSlot.MOUTH, new AutoFaceDeformerRequest.Divisions(2, 2, 3, 2))));

        // Slider adjustment requires at least one entry and values in 0..25
        assertThrows(
                IllegalArgumentException.class, () -> new AutoFace.MotionSliderAdjustmentRequest(Map.of(), Map.of()));
        assertThrows(
                IllegalArgumentException.class,
                () -> new AutoFace.MotionSliderAdjustmentRequest(Map.of(AutoFace.MotionRegion.FACE, -1), Map.of()));
        assertThrows(
                IllegalArgumentException.class,
                () -> new AutoFace.MotionSliderAdjustmentRequest(
                        Map.of(), Map.of(AutoFace.MotionRegion.NOSE_PLUS, 26)));
    }

    @Test
    void generateMotionAndAdjustMotionSlidersEmitsNativeUndoDecodableByDecoderAndSupportsUndoRedo(
            @TempDir final Path tempDir) throws Exception {
        final String previous = System.getProperty(NativeAutoFaceBridge.DATA_DIR_PROPERTY);
        try {
            System.setProperty(NativeAutoFaceBridge.DATA_DIR_PROPERTY, tempDir.toString());
            final Path aiDir = tempDir.resolve("data/AI");
            Files.createDirectories(aiDir);
            Files.writeString(aiDir.resolve("face_deformer_xy.onnx"), "stub-xy");
            Files.writeString(aiDir.resolve("face_deformer_4corner.onnx"), "stub-4corner");

            final FakeHostUndoState state = new FakeHostUndoState(true);
            final VerifiedMemberResolver resolver = buildAutoFaceUndoResolver(state);
            final FakeEditObject edit = new FakeEditObject(state);
            final FakeModelDoc doc = new FakeModelDoc(edit);
            final FakeModelSource source = new FakeModelSource();
            final FakeModel model = new FakeModel();
            model.deformers.add(new FakeDeformer("guid-face", "WarpFace"));
            model.parameters.add(new FakeParameter("ParamAngleX"));
            model.parameters.add(new FakeParameter("ParamAngleY"));
            final PhysicsAuthoringRuntime runtime = immediateRuntime(doc, resolver);

            // Before generateMotion: sessionActive == false, adjustMotionSliders fails closed
            final AutoFace.MotionSliderState initial =
                    NativeAutoFaceBridge.motionSliders(resolver, (id, m) -> {}, "model-1", model);
            assertFalse(initial.sessionActive());
            assertEquals(0, initial.range().min());
            assertEquals(25, initial.range().max());
            assertEquals(10, initial.xIntensities().get(AutoFace.MotionRegion.FACE));
            assertThrows(
                    IllegalStateException.class,
                    () -> NativeAutoFaceBridge.adjustMotionSliders(
                            resolver,
                            (id, m) -> {},
                            runtime,
                            "model-1",
                            source,
                            model,
                            new AutoFace.MotionSliderAdjustmentRequest(
                                    Map.of(AutoFace.MotionRegion.FACE, 15), Map.of())));

            // Run generateMotion -> initializes sliders & evaluators once, activates session
            NativeAutoFaceBridge.generateMotion(
                    resolver,
                    (id, m) -> {},
                    runtime,
                    "model-1",
                    source,
                    model,
                    new AutoFaceMotionRequest(
                            Map.of(AutoFacePartSlot.FACE, new DeformerId("WarpFace")),
                            new ParameterId("ParamAngleX"),
                            new ParameterId("ParamAngleY"),
                            false));
            assertEquals(1, state.evaluatorFactoryCreateCount, "ONNX evaluators must be built once");
            assertEquals(1, state.motionApplyCount, "generateMotion must apply initial motion");

            final AutoFace.MotionSliderState active =
                    NativeAutoFaceBridge.motionSliders(resolver, (id, m) -> {}, "model-1", model);
            assertTrue(active.sessionActive());
            assertEquals(10, active.xIntensities().get(AutoFace.MotionRegion.FACE));
            assertEquals(10, active.yIntensities().get(AutoFace.MotionRegion.EYE));

            // Adjust sliders -> must NOT re-run ONNX, must emit native AutoFaceDeformerSliderUndo
            final AutoFace.MotionSliderState adjusted = NativeAutoFaceBridge.adjustMotionSliders(
                    resolver,
                    (id, m) -> {},
                    runtime,
                    "model-1",
                    source,
                    model,
                    new AutoFace.MotionSliderAdjustmentRequest(
                            Map.of(AutoFace.MotionRegion.FACE, 18), Map.of(AutoFace.MotionRegion.EYE, 5)));
            assertTrue(adjusted.sessionActive());
            assertEquals(18, adjusted.xIntensities().get(AutoFace.MotionRegion.FACE));
            assertEquals(5, adjusted.yIntensities().get(AutoFace.MotionRegion.EYE));
            assertEquals(1, state.evaluatorFactoryCreateCount, "slider adjustment must NOT re-run ONNX inference");
            assertEquals(3, state.motionApplyCount, "each slider adjustment reapplies affected slots");
            assertEquals(2, state.admittedSliderUndos.size(), "must admit one AutoFaceDeformerSliderUndo per slider");

            final FakeAutoFaceDeformerSliderUndo faceXUndo = state.admittedSliderUndos.get(0);
            assertEquals(10, faceXUndo.beforeValue);
            assertEquals(18, faceXUndo.afterValue);
            assertTrue(faceXUndo.sliderObj.updatingSuppressedDuringSet, "must suppress debounce timer during setValue");
            assertEquals(1, faceXUndo.sliderObj.commitCount, "must commit slider state after apply");

            // Verify DeformerToolUndoDecoder decodes the emitted native AutoFaceDeformerSliderUndo
            final NativeHistoryDecoderRegistry registry = new NativeHistoryDecoderRegistry();
            final NativeHistoryDecodeResult decoded = registry.decode(resolver, faceXUndo, "AutoFaceSlider", true);
            assertEquals(NativeHistoryDecodeResult.Outcome.DECODED, decoded.outcome(), decoded.diagnosticId());
            final var change = decoded.detail().orElseThrow().changes().get(0);
            assertEquals("10", change.before().orElseThrow());
            assertEquals("18", change.after().orElseThrow());

            // Simulate native Undo and Redo on the emitted slider undo objects
            faceXUndo.undo();
            assertEquals(
                    10,
                    NativeAutoFaceBridge.motionSliders(resolver, (id, m) -> {}, "model-1", model)
                            .xIntensities()
                            .get(AutoFace.MotionRegion.FACE));
            faceXUndo.redo();
            assertEquals(
                    18,
                    NativeAutoFaceBridge.motionSliders(resolver, (id, m) -> {}, "model-1", model)
                            .xIntensities()
                            .get(AutoFace.MotionRegion.FACE));
        } finally {
            NativeAutoFaceBridge.clearSessions();
            if (previous == null) {
                System.clearProperty(NativeAutoFaceBridge.DATA_DIR_PROPERTY);
            } else {
                System.setProperty(NativeAutoFaceBridge.DATA_DIR_PROPERTY, previous);
            }
        }
    }

    @Test
    void motionSliderSessionInvalidatedOnUndoModelSwitchAndDocumentClose(@TempDir final Path tempDir) throws Exception {
        final String previous = System.getProperty(NativeAutoFaceBridge.DATA_DIR_PROPERTY);
        try {
            System.setProperty(NativeAutoFaceBridge.DATA_DIR_PROPERTY, tempDir.toString());
            final Path aiDir = tempDir.resolve("data/AI");
            Files.createDirectories(aiDir);
            Files.writeString(aiDir.resolve("face_deformer_xy.onnx"), "stub-xy");

            final FakeHostUndoState state = new FakeHostUndoState(true);
            final VerifiedMemberResolver resolver = buildAutoFaceUndoResolver(state);
            final FakeEditObject edit = new FakeEditObject(state);
            final FakeModelDoc doc = new FakeModelDoc(edit);
            final FakeModelSource source = new FakeModelSource();
            final FakeModel model1 = new FakeModel();
            model1.deformers.add(new FakeDeformer("guid-face", "WarpFace"));
            model1.parameters.add(new FakeParameter("ParamAngleX"));
            model1.parameters.add(new FakeParameter("ParamAngleY"));
            final PhysicsAuthoringRuntime runtime = immediateRuntime(doc, resolver);

            final AutoFaceMotionRequest req = new AutoFaceMotionRequest(
                    Map.of(AutoFacePartSlot.FACE, new DeformerId("WarpFace")),
                    new ParameterId("ParamAngleX"),
                    new ParameterId("ParamAngleY"),
                    false);

            // 1. Invalidation on generateMotion undo
            NativeAutoFaceBridge.generateMotion(resolver, (id, m) -> {}, runtime, "model-1", source, model1, req);
            assertTrue(NativeAutoFaceBridge.motionSliders(resolver, (id, m) -> {}, "model-1", model1)
                    .sessionActive());
            assertFalse(edit.listeners.isEmpty(), "must register undo listener on generateMotion edit");
            edit.fireUndo();
            assertFalse(
                    NativeAutoFaceBridge.motionSliders(resolver, (id, m) -> {}, "model-1", model1)
                            .sessionActive(),
                    "undoing generateMotion must invalidate the slider session");

            // 2. Different model has no active session
            NativeAutoFaceBridge.generateMotion(resolver, (id, m) -> {}, runtime, "model-1", source, model1, req);
            final FakeModel model2 = new FakeModel();
            assertFalse(
                    NativeAutoFaceBridge.motionSliders(resolver, (id, m) -> {}, "model-2", model2)
                            .sessionActive(),
                    "switching to another model must not reuse model-1 slider session");

            // 3. Invalidation on EditorDocumentReadAccess.close()
            try (EditorDocumentReadAccess access = new EditorDocumentReadAccess(resolver, (id, m) -> {}, null, null)) {
                assertTrue(NativeAutoFaceBridge.motionSliders(resolver, (id, m) -> {}, "model-1", model1)
                        .sessionActive());
            }
            assertFalse(
                    NativeAutoFaceBridge.motionSliders(resolver, (id, m) -> {}, "model-1", model1)
                            .sessionActive(),
                    "closing EditorDocumentReadAccess must clear active slider sessions");
        } finally {
            NativeAutoFaceBridge.clearSessions();
            if (previous == null) {
                System.clearProperty(NativeAutoFaceBridge.DATA_DIR_PROPERTY);
            } else {
                System.setProperty(NativeAutoFaceBridge.DATA_DIR_PROPERTY, previous);
            }
        }
    }

    @Test
    void generateMotionPrebindsUnboundDeformerAndRefreshesBeforeApply(@TempDir final Path tempDir) throws Exception {
        final String previous = System.getProperty(NativeAutoFaceBridge.DATA_DIR_PROPERTY);
        try {
            setupOnnxFiles(tempDir);
            final FakeHostUndoState state = new FakeHostUndoState(true);
            final VerifiedMemberResolver resolver = buildAutoFaceUndoResolver(state);
            final FakeEditObject edit = new FakeEditObject(state);
            final FakeModelDoc doc = new FakeModelDoc(edit);
            final FakeModelSource source = new FakeModelSource(state);
            final FakeModel model = new FakeModel();
            final FakeDeformer faceDeformer = new FakeDeformer("guid-face", "WarpFace");
            model.deformers.add(faceDeformer);
            model.parameters.add(new FakeParameter("ParamAngleX"));
            model.parameters.add(new FakeParameter("ParamAngleY"));
            final PhysicsAuthoringRuntime runtime = immediateRuntime(doc, resolver);

            assertTrue(((FakeDeformerSource) faceDeformer.source()).keyformGrid.bindings.isEmpty());

            NativeAutoFaceBridge.generateMotion(
                    resolver,
                    (id, m) -> {},
                    runtime,
                    "model-1",
                    source,
                    model,
                    new AutoFaceMotionRequest(
                            Map.of(AutoFacePartSlot.FACE, new DeformerId("WarpFace")),
                            new ParameterId("ParamAngleX"),
                            new ParameterId("ParamAngleY"),
                            false));

            final FakeKeyformGrid grid = ((FakeDeformerSource) faceDeformer.source()).keyformGrid;
            assertEquals(2, grid.bindings.size());
            assertEquals(List.of(-30f, 0f, 30f), grid.bindingFor("ParamAngleX").keys());
            assertEquals(List.of(-30f, 0f, 30f), grid.bindingFor("ParamAngleY").keys());
            assertEquals(0, grid.removeAllKeyCount, "unbound deformer does not need removeAllKey");
            assertEquals(6, grid.addKeyCount, "must add -30, 0, 30 for both X and Y");
            assertEquals(1, state.allEditUndoCount, "must admit one createUndo_forAllEdit into GroupUndo");
            assertTrue(
                    state.modelRefreshCountAtApply >= 1,
                    "CModelSource.updateModelInstances must run after pre-bind and before apply");
            assertEquals(1, state.motionApplyCount);
            assertTrue(state.lastApplySucceeded, "native apply must see pre-bound [-30, 0, 30] keys");
        } finally {
            NativeAutoFaceBridge.clearSessions();
            restoreDataDirProperty(previous);
        }
    }

    @Test
    void generateMotionResetsNonStandardKeysAndReusesStandardKeys(@TempDir final Path tempDir) throws Exception {
        final String previous = System.getProperty(NativeAutoFaceBridge.DATA_DIR_PROPERTY);
        try {
            setupOnnxFiles(tempDir);
            final FakeHostUndoState state = new FakeHostUndoState(true);
            final VerifiedMemberResolver resolver = buildAutoFaceUndoResolver(state);
            final FakeEditObject edit = new FakeEditObject(state);
            final FakeModelDoc doc = new FakeModelDoc(edit);
            final FakeModelSource source = new FakeModelSource(state);
            final FakeModel model = new FakeModel();

            final FakeDeformer nonStandard = new FakeDeformer("guid-face", "WarpFace");
            final FakeKeyformGrid nonStandardGrid = ((FakeDeformerSource) nonStandard.source()).keyformGrid;
            nonStandardGrid.bindings.add(new FakeKeyformBinding(new FakeId("ParamAngleX"), List.of(-10f, 10f)));
            nonStandardGrid.bindings.add(new FakeKeyformBinding(new FakeId("ParamAngleY"), List.of(-30f, 0f, 30f)));

            final FakeDeformer alreadyStandard = new FakeDeformer("guid-mouth", "WarpMouth");
            final FakeKeyformGrid standardGrid = ((FakeDeformerSource) alreadyStandard.source()).keyformGrid;
            standardGrid.bindings.add(new FakeKeyformBinding(new FakeId("ParamAngleX"), List.of(-30f, 0f, 30f)));
            standardGrid.bindings.add(new FakeKeyformBinding(new FakeId("ParamAngleY"), List.of(-30f, 0f, 30f)));

            model.deformers.add(nonStandard);
            model.deformers.add(alreadyStandard);
            model.parameters.add(new FakeParameter("ParamAngleX"));
            model.parameters.add(new FakeParameter("ParamAngleY"));
            final PhysicsAuthoringRuntime runtime = immediateRuntime(doc, resolver);

            final Map<AutoFacePartSlot, DeformerId> assignments = new LinkedHashMap<>();
            assignments.put(AutoFacePartSlot.FACE, new DeformerId("WarpFace"));
            assignments.put(AutoFacePartSlot.MOUTH, new DeformerId("WarpMouth"));

            NativeAutoFaceBridge.generateMotion(
                    resolver,
                    (id, m) -> {},
                    runtime,
                    "model-1",
                    source,
                    model,
                    new AutoFaceMotionRequest(
                            assignments, new ParameterId("ParamAngleX"), new ParameterId("ParamAngleY"), false));

            assertEquals(
                    List.of(-30f, 0f, 30f),
                    nonStandardGrid.bindingFor("ParamAngleX").keys());
            assertEquals(
                    List.of(-30f, 0f, 30f),
                    nonStandardGrid.bindingFor("ParamAngleY").keys());
            assertEquals(1, nonStandardGrid.removeAllKeyCount, "only non-standard X binding should be cleared");
            assertEquals(3, nonStandardGrid.addKeyCount, "only non-standard X binding should re-add 3 keys");

            assertEquals(0, standardGrid.removeAllKeyCount, "standard [-30, 0, 30] deformer must be reused untouched");
            assertEquals(0, standardGrid.addKeyCount, "standard [-30, 0, 30] deformer must not re-add keys");
            assertEquals(1, state.allEditUndoCount, "only the modified deformer should emit createUndo_forAllEdit");
        } finally {
            NativeAutoFaceBridge.clearSessions();
            restoreDataDirProperty(previous);
        }
    }

    @Test
    void generateMotionRejectsThirdParameterConflictWithoutMutatingOrPollutingUndo(@TempDir final Path tempDir)
            throws Exception {
        final String previous = System.getProperty(NativeAutoFaceBridge.DATA_DIR_PROPERTY);
        try {
            setupOnnxFiles(tempDir);
            final FakeHostUndoState state = new FakeHostUndoState(true);
            final VerifiedMemberResolver resolver = buildAutoFaceUndoResolver(state);
            final FakeEditObject edit = new FakeEditObject(state);
            final FakeModelDoc doc = new FakeModelDoc(edit);
            final FakeModelSource source = new FakeModelSource(state);
            final FakeModel model = new FakeModel();

            final FakeDeformer unboundFace = new FakeDeformer("guid-face", "WarpFace");
            final FakeDeformer conflictingMouth = new FakeDeformer("guid-mouth", "WarpMouth");
            ((FakeDeformerSource) conflictingMouth.source())
                    .keyformGrid.bindings.add(new FakeKeyformBinding(new FakeId("ParamMouthOpenY"), List.of(0f, 1f)));

            model.deformers.add(unboundFace);
            model.deformers.add(conflictingMouth);
            model.parameters.add(new FakeParameter("ParamAngleX"));
            model.parameters.add(new FakeParameter("ParamAngleY"));
            model.parameters.add(new FakeParameter("ParamMouthOpenY"));
            final PhysicsAuthoringRuntime runtime = immediateRuntime(doc, resolver);

            final Map<AutoFacePartSlot, DeformerId> assignments = new LinkedHashMap<>();
            assignments.put(AutoFacePartSlot.FACE, new DeformerId("WarpFace"));
            assignments.put(AutoFacePartSlot.MOUTH, new DeformerId("WarpMouth"));

            final IllegalStateException ex = assertThrows(
                    IllegalStateException.class,
                    () -> NativeAutoFaceBridge.generateMotion(
                            resolver,
                            (id, m) -> {},
                            runtime,
                            "model-1",
                            source,
                            model,
                            new AutoFaceMotionRequest(
                                    assignments,
                                    new ParameterId("ParamAngleX"),
                                    new ParameterId("ParamAngleY"),
                                    false)));
            assertTrue(ex.getMessage().contains("ParamMouthOpenY"), "Expected conflicting param in message: " + ex);
            assertTrue(
                    ((FakeDeformerSource) unboundFace.source()).keyformGrid.bindings.isEmpty(),
                    "must fail before mutating earlier deformers");
            assertEquals(0, state.allEditUndoCount, "must not admit any undo on conflict");
            assertEquals(0, state.undoAddCount, "must not pollute GroupUndo on conflict");
            assertEquals(0, state.motionApplyCount, "must not invoke motion apply on conflict");
        } finally {
            NativeAutoFaceBridge.clearSessions();
            restoreDataDirProperty(previous);
        }
    }

    @Test
    void singleUndoRollsBackPreboundKeyframesAndInvalidatesSliderSession(@TempDir final Path tempDir) throws Exception {
        final String previous = System.getProperty(NativeAutoFaceBridge.DATA_DIR_PROPERTY);
        try {
            setupOnnxFiles(tempDir);
            final FakeHostUndoState state = new FakeHostUndoState(true);
            final VerifiedMemberResolver resolver = buildAutoFaceUndoResolver(state);
            final FakeEditObject edit = new FakeEditObject(state);
            final FakeModelDoc doc = new FakeModelDoc(edit);
            final FakeModelSource source = new FakeModelSource(state);
            final FakeModel model = new FakeModel();
            final FakeDeformer faceDeformer = new FakeDeformer("guid-face", "WarpFace");
            model.deformers.add(faceDeformer);
            model.parameters.add(new FakeParameter("ParamAngleX"));
            model.parameters.add(new FakeParameter("ParamAngleY"));
            final PhysicsAuthoringRuntime runtime = immediateRuntime(doc, resolver);

            NativeAutoFaceBridge.generateMotion(
                    resolver,
                    (id, m) -> {},
                    runtime,
                    "model-1",
                    source,
                    model,
                    new AutoFaceMotionRequest(
                            Map.of(AutoFacePartSlot.FACE, new DeformerId("WarpFace")),
                            new ParameterId("ParamAngleX"),
                            new ParameterId("ParamAngleY"),
                            false));

            final FakeKeyformGrid grid = ((FakeDeformerSource) faceDeformer.source()).keyformGrid;
            assertEquals(2, grid.bindings.size());
            assertTrue(NativeAutoFaceBridge.motionSliders(resolver, (id, m) -> {}, "model-1", model)
                    .sessionActive());

            // Single GroupUndo rollback restores pre-bind keyframes AND invalidates active slider session
            edit.undoAll();
            assertTrue(grid.bindings.isEmpty(), "single Undo must roll back pre-bound keyframes");
            assertFalse(
                    NativeAutoFaceBridge.motionSliders(resolver, (id, m) -> {}, "model-1", model)
                            .sessionActive(),
                    "single Undo must invalidate active slider session");
        } finally {
            NativeAutoFaceBridge.clearSessions();
            restoreDataDirProperty(previous);
        }
    }

    @Test
    void generateMotionRetargetsEarEvaluatorsToFaceBeforeAdjustMotionSliders(@TempDir final Path tempDir)
            throws Exception {
        final String previous = System.getProperty(NativeAutoFaceBridge.DATA_DIR_PROPERTY);
        try {
            setupOnnxFiles(tempDir);
            final FakeHostUndoState state = new FakeHostUndoState(true);
            final VerifiedMemberResolver resolver = buildAutoFaceUndoResolver(state);
            final FakeEditObject edit = new FakeEditObject(state);
            final FakeModelDoc doc = new FakeModelDoc(edit);
            final FakeModelSource source = new FakeModelSource(state);
            final FakeModel model = new FakeModel();
            model.deformers.add(new FakeDeformer("guid-face", "WarpFace"));
            model.deformers.add(new FakeDeformer("guid-ear-l", "WarpEarL"));
            model.deformers.add(new FakeDeformer("guid-ear-r", "WarpEarR"));
            model.parameters.add(new FakeParameter("ParamAngleX"));
            model.parameters.add(new FakeParameter("ParamAngleY"));
            final PhysicsAuthoringRuntime runtime = immediateRuntime(doc, resolver);

            final Map<AutoFacePartSlot, DeformerId> assignments = new LinkedHashMap<>();
            assignments.put(AutoFacePartSlot.FACE, new DeformerId("WarpFace"));
            assignments.put(AutoFacePartSlot.LEFT_EAR, new DeformerId("WarpEarL"));
            assignments.put(AutoFacePartSlot.RIGHT_EAR, new DeformerId("WarpEarR"));

            NativeAutoFaceBridge.generateMotion(
                    resolver,
                    (id, m) -> {},
                    runtime,
                    "model-1",
                    source,
                    model,
                    new AutoFaceMotionRequest(
                            assignments, new ParameterId("ParamAngleX"), new ParameterId("ParamAngleY"), false));

            assertEquals(4, state.lastEvaluators.size());
            final FakeEvaluator faceEval = state.lastEvaluators.get(0);
            final FakeEvaluator leftEarEval = state.lastEvaluators.get(1);
            final FakeEvaluator rightEarEval = state.lastEvaluators.get(2);
            final FakeEvaluator mouthEval = state.lastEvaluators.get(3);

            assertEquals(List.of(), faceEval.retargetHistory, "FACE evaluator must not be retargeted");
            assertEquals(List.of(FakeMotionSlot.FACE), leftEarEval.retargetHistory, "LEFT_EAR must retarget to FACE");
            assertEquals(List.of(FakeMotionSlot.FACE), rightEarEval.retargetHistory, "RIGHT_EAR must retarget to FACE");
            assertEquals(List.of(), mouthEval.retargetHistory, "non-ear evaluator must not be retargeted");

            final AutoFace.MotionSliderState adjusted = NativeAutoFaceBridge.adjustMotionSliders(
                    resolver,
                    (id, m) -> {},
                    runtime,
                    "model-1",
                    source,
                    model,
                    new AutoFace.MotionSliderAdjustmentRequest(Map.of(AutoFace.MotionRegion.EAR, 20), Map.of()));
            assertEquals(20, adjusted.xIntensities().get(AutoFace.MotionRegion.EAR));
            assertEquals(FakeMotionSlot.FACE, leftEarEval.retargetedSlot);
            assertEquals(FakeMotionSlot.FACE, rightEarEval.retargetedSlot);
        } finally {
            NativeAutoFaceBridge.clearSessions();
            restoreDataDirProperty(previous);
        }
    }

    private static void setupOnnxFiles(final Path tempDir) throws Exception {
        System.setProperty(NativeAutoFaceBridge.DATA_DIR_PROPERTY, tempDir.toString());
        final Path aiDir = tempDir.resolve("data/AI");
        Files.createDirectories(aiDir);
        Files.writeString(aiDir.resolve("face_deformer_xy.onnx"), "stub-xy");
        Files.writeString(aiDir.resolve("face_deformer_4corner.onnx"), "stub-4corner");
    }

    private static void restoreDataDirProperty(final String previous) {
        if (previous == null) {
            System.clearProperty(NativeAutoFaceBridge.DATA_DIR_PROPERTY);
        } else {
            System.setProperty(NativeAutoFaceBridge.DATA_DIR_PROPERTY, previous);
        }
    }

    private static void assertDivisions(final Object holder, final int bx, final int by, final int cx, final int cy) {
        assertTrue(holder instanceof FakeDeformerDivisions, "expected FakeDeformerDivisions holder");
        final FakeDeformerDivisions div = (FakeDeformerDivisions) holder;
        assertEquals(bx, div.bezierX.value, "bezierX");
        assertEquals(by, div.bezierY.value, "bezierY");
        assertEquals(cx, div.conversionX.value, "conversionX");
        assertEquals(cy, div.conversionY.value, "conversionY");
    }

    private static PhysicsAuthoringRuntime immediateRuntime(
            final FakeModelDoc doc, final VerifiedMemberResolver resolver) {
        return new PhysicsAuthoringRuntime(
                write -> {
                    final var contribution = write.contribution(() -> false);
                    final Object editObj = doc.editBegin(contribution.standaloneLabel());
                    try {
                        contribution.undoAdmission().admit(editObj, contribution.standaloneLabel());
                        contribution.mutation().run();
                        assertTrue(contribution.applied().getAsBoolean());
                        contribution.afterCommit().run();
                    } finally {
                        doc.editEnd(editObj);
                    }
                },
                resolver,
                (subject, label) -> {});
    }

    private static VerifiedMemberResolver buildAutoFaceUndoResolver(final FakeHostUndoState state) {
        return buildAutoFaceUndoResolver(state, true);
    }

    private static VerifiedMemberResolver buildAutoFaceUndoResolver(
            final FakeHostUndoState state, final boolean includePostCommitCallback) {
        final String cap = "cubism.editor-model.auto-face.write";
        final String histCap = "cubism.editor-history.semantic-read";
        final FakeEditObject edit = new FakeEditObject(state);
        final FakeModelDoc doc = new FakeModelDoc(edit);
        FakeAppController.activeInstance = new FakeAppController(doc);
        FakeDeformerCreator.activeState = state;
        FakeDeformerPostCommitCallback.activeState = state;
        FakeMotionGenerator.activeState = state;
        FakeSliderFactory.activeState = state;
        FakeEvaluatorFactory.activeState = state;
        FakeMotionGenerator.resetStaticMaps();

        final List<StaticSelector> writeMembers = new ArrayList<>(List.of(
                StaticSelector.staticMethod(
                        "cubism.editor-model.app-controller.instance",
                        EditorTestFixtures.internal(FakeAppController.class),
                        "getInstance",
                        "()" + EditorTestFixtures.type(FakeAppController.class),
                        StaticSelector.ACCESS_PUBLIC),
                EditorTestFixtures.method(
                        "cubism.editor-model.app-controller.current-document",
                        FakeAppController.class,
                        "getCurrentDocument",
                        "()Ljava/lang/Object;"),
                StaticSelector.classSelector(
                        "cubism.editor-model.modeling-document.class", EditorTestFixtures.internal(FakeModelDoc.class)),
                EditorTestFixtures.method(
                        "cubism.editor-model.modeling-document.edit-mode",
                        FakeModelDoc.class,
                        "getEditMode",
                        "()Ljava/lang/Object;"),
                EditorTestFixtures.method(
                        "cubism.editor-model.modeling-document.last-active-view",
                        FakeModelDoc.class,
                        "getLastActiveView",
                        "()Ljava/lang/Object;"),
                EditorTestFixtures.method(
                        "cubism.editor-model.view.complete-pack",
                        FakeView.class,
                        "getCompletePack",
                        "()Ljava/lang/Object;"),
                EditorTestFixtures.method(
                        "cubism.editor-model.model-source.parts",
                        FakeModelSource.class,
                        "getParts",
                        "()Ljava/util/List;"),
                StaticSelector.classSelector(
                        "cubism.editor-model.part-source.class", EditorTestFixtures.internal(FakePart.class)),
                EditorTestFixtures.method(
                        "cubism.editor-model.part-source.id", FakePart.class, "getId", "()Ljava/lang/Object;"),
                EditorTestFixtures.method(
                        "cubism.editor-model.id.value", FakeId.class, "getValue", "()Ljava/lang/String;"),
                StaticSelector.classSelector(
                        "cubism.editor-model.auto-face-deformer-slot.class",
                        EditorTestFixtures.internal(FakeSlot.class)),
                StaticSelector.staticMethod(
                        "cubism.editor-model.auto-face-deformer-slot.value-of",
                        EditorTestFixtures.internal(FakeSlot.class),
                        "valueOf",
                        "(Ljava/lang/String;)" + EditorTestFixtures.type(FakeSlot.class),
                        StaticSelector.ACCESS_PUBLIC),
                StaticSelector.constructor(
                        "cubism.editor-model.auto-face-deformer-divisions.create",
                        EditorTestFixtures.internal(FakeDeformerDivisions.class),
                        "(" + EditorTestFixtures.type(FakeSlot.class) + ")V",
                        StaticSelector.ACCESS_PUBLIC),
                EditorTestFixtures.method(
                        "cubism.editor-model.auto-face-deformer-divisions.bezier-x",
                        FakeDeformerDivisions.class,
                        "getBezierX",
                        "()" + EditorTestFixtures.type(FakeSlidableInt.class)),
                EditorTestFixtures.method(
                        "cubism.editor-model.auto-face-deformer-divisions.bezier-y",
                        FakeDeformerDivisions.class,
                        "getBezierY",
                        "()" + EditorTestFixtures.type(FakeSlidableInt.class)),
                EditorTestFixtures.method(
                        "cubism.editor-model.auto-face-deformer-divisions.conversion-x",
                        FakeDeformerDivisions.class,
                        "getConversionX",
                        "()" + EditorTestFixtures.type(FakeSlidableInt.class)),
                EditorTestFixtures.method(
                        "cubism.editor-model.auto-face-deformer-divisions.conversion-y",
                        FakeDeformerDivisions.class,
                        "getConversionY",
                        "()" + EditorTestFixtures.type(FakeSlidableInt.class)),
                EditorTestFixtures.method(
                        "cubism.editor-model.slidable-int.set-value", FakeSlidableInt.class, "setValue", "(I)V"),
                StaticSelector.staticMethod(
                        "cubism.editor-model.auto-face-deformer-slot.values",
                        EditorTestFixtures.internal(FakeSlot.class),
                        "values",
                        "()[" + EditorTestFixtures.type(FakeSlot.class),
                        StaticSelector.ACCESS_PUBLIC),
                StaticSelector.constructor(
                        "cubism.editor-model.auto-face-deformer-creator.create",
                        EditorTestFixtures.internal(FakeDeformerCreator.class),
                        "(Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;Ljava/util/Map;Ljava/util/Map;)V",
                        StaticSelector.ACCESS_PUBLIC),
                StaticSelector.method(
                        "cubism.editor-model.auto-face-deformer-creator.apply-slot",
                        EditorTestFixtures.internal(FakeDeformerCreator.class),
                        "applySlot",
                        "(" + EditorTestFixtures.type(FakeSlot.class) + "Ljava/lang/Object;)V",
                        StaticSelector.ACCESS_PRIVATE),
                StaticSelector.constructor(
                        "cubism.editor-model.auto-face-deformer-undo-listener.create",
                        EditorTestFixtures.internal(FakeDeformerUndoListener.class),
                        "(" + EditorTestFixtures.type(FakeDeformerCreator.class) + ")V",
                        0),
                EditorTestFixtures.method(
                        "cubism.editor-model.undo.add-function-listener",
                        FakeEditObject.class,
                        "addFunctionListener",
                        "(Ljava/lang/Object;)Ljava/lang/Object;"),
                StaticSelector.constructor(
                        "cubism.editor-model.simple-undo.create",
                        EditorTestFixtures.internal(FakeSimpleUndo.class),
                        "(Ljava/lang/String;Ljava/lang/Object;Ljava/lang/Object;)V",
                        StaticSelector.ACCESS_PUBLIC),
                EditorTestFixtures.method(
                        "cubism.editor-model.undo.add", FakeEditObject.class, "addUndo", "(Ljava/lang/Object;Z)Z"),
                StaticSelector.classSelector(
                        "cubism.editor-model.undo-listener.class", EditorTestFixtures.internal(FakeUndoListener.class)),
                EditorTestFixtures.method(
                        "cubism.editor-model.undo.add-listener",
                        FakeSimpleUndo.class,
                        "addListener",
                        "(" + EditorTestFixtures.type(FakeUndoListener.class) + ")V"),
                EditorTestFixtures.method(
                        "cubism.editor-model.model-source.update-instances",
                        FakeModelSource.class,
                        "updateInstances",
                        "()V"),
                EditorTestFixtures.method(
                        "cubism.editor-model.model.all-deformers",
                        FakeModel.class,
                        "allDeformers",
                        "()Ljava/util/List;"),
                EditorTestFixtures.method(
                        "cubism.editor-model.model.parameter-set",
                        FakeModel.class,
                        "parameterSet",
                        "()Ljava/lang/Object;"),
                EditorTestFixtures.method(
                        "cubism.editor-model.parameter-set.parameters",
                        FakeParameterSet.class,
                        "parameters",
                        "()Ljava/util/List;"),
                StaticSelector.classSelector(
                        "cubism.editor-model.parameter.class", EditorTestFixtures.internal(FakeParameter.class)),
                EditorTestFixtures.method(
                        "cubism.editor-model.parameter.source", FakeParameter.class, "source", "()Ljava/lang/Object;"),
                EditorTestFixtures.method(
                        "cubism.editor-model.parameter-source.guid",
                        FakeParameterSource.class,
                        "guid",
                        "()Ljava/lang/Object;"),
                EditorTestFixtures.method(
                        "cubism.editor-model.parameter.id", FakeParameter.class, "getId", "()Ljava/lang/Object;"),
                EditorTestFixtures.method(
                        "cubism.editor-model.deformer.source", FakeDeformer.class, "source", "()Ljava/lang/Object;"),
                StaticSelector.classSelector(
                        "cubism.editor-model.warp-source.class", EditorTestFixtures.internal(FakeDeformerSource.class)),
                EditorTestFixtures.method(
                        "cubism.editor-model.parameter-controllable-source.id",
                        FakeDeformerSource.class,
                        "id",
                        "()Ljava/lang/Object;"),
                EditorTestFixtures.method(
                        "cubism.editor-model.parameter-controllable-source.handler",
                        FakeDeformerSource.class,
                        "handler",
                        "()Ljava/lang/Object;"),
                EditorTestFixtures.method(
                        "cubism.editor-model.parameter-controllable-handler.create-undo-for-all-edit",
                        FakeDeformerHandler.class,
                        "createUndoForAllEdit",
                        "(Ljava/lang/String;)Ljava/lang/Object;"),
                EditorTestFixtures.method(
                        "cubism.editor-model.deformer-source.guid",
                        FakeDeformerSource.class,
                        "guid",
                        "()Ljava/lang/Object;"),
                EditorTestFixtures.method(
                        "cubism.editor-model.parameter-controllable.keyform-grid",
                        FakeDeformerSource.class,
                        "keyformGrid",
                        "()Ljava/lang/Object;"),
                EditorTestFixtures.method(
                        "cubism.editor-model.keyform-grid.bindings",
                        FakeKeyformGrid.class,
                        "bindings",
                        "()Ljava/util/List;"),
                EditorTestFixtures.method(
                        "cubism.editor-model.keyform-grid.add-key",
                        FakeKeyformGrid.class,
                        "addKey",
                        "(FLjava/lang/Object;)V"),
                EditorTestFixtures.method(
                        "cubism.editor-model.keyform-grid.remove-all-key",
                        FakeKeyformGrid.class,
                        "removeAllKey",
                        "(Ljava/lang/Object;Ljava/lang/Object;)V"),
                EditorTestFixtures.method(
                        "cubism.editor-model.keyform-binding.parameter-id",
                        FakeKeyformBinding.class,
                        "parameterId",
                        "()Ljava/lang/Object;"),
                EditorTestFixtures.method(
                        "cubism.editor-model.keyform-binding.keys",
                        FakeKeyformBinding.class,
                        "keys",
                        "()Ljava/util/List;"),
                StaticSelector.classSelector(
                        "cubism.editor-model.auto-face-motion-slot.class",
                        EditorTestFixtures.internal(FakeMotionSlot.class)),
                StaticSelector.staticMethod(
                        "cubism.editor-model.auto-face-motion-slot.value-of",
                        EditorTestFixtures.internal(FakeMotionSlot.class),
                        "valueOf",
                        "(Ljava/lang/String;)" + EditorTestFixtures.type(FakeMotionSlot.class),
                        StaticSelector.ACCESS_PUBLIC),
                StaticSelector.constructor(
                        "cubism.editor-model.auto-face-motion-context.create",
                        EditorTestFixtures.internal(FakeMotionContext.class),
                        "(Ljava/lang/Object;Ljava/util/Map;Ljava/lang/Object;Ljava/lang/Object;)V",
                        StaticSelector.ACCESS_PUBLIC),
                StaticSelector.constructor(
                        "cubism.editor-model.auto-face-motion-generator.create",
                        EditorTestFixtures.internal(FakeMotionGenerator.class),
                        "(Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;Z)V",
                        StaticSelector.ACCESS_PUBLIC),
                EditorTestFixtures.method(
                        "cubism.editor-model.auto-face-motion-generator.apply",
                        FakeMotionGenerator.class,
                        "apply",
                        "([" + EditorTestFixtures.type(FakeMotionSlot.class) + "Ljava/lang/Object;)V"),
                new StaticSelector(
                        "cubism.editor-model.auto-face-motion-generator.sliders-field",
                        "cubism.editor-model.auto-face-motion-generator.sliders-field",
                        StaticSelector.Kind.FIELD,
                        EditorTestFixtures.internal(FakeMotionGenerator.class),
                        "sliders",
                        "Ljava/util/Map;",
                        StaticSelector.ACCESS_PUBLIC,
                        StaticSelector.ACCESS_STATIC | java.lang.reflect.Modifier.FINAL),
                new StaticSelector(
                        "cubism.editor-model.auto-face-motion-generator.evaluators-field",
                        "cubism.editor-model.auto-face-motion-generator.evaluators-field",
                        StaticSelector.Kind.FIELD,
                        EditorTestFixtures.internal(FakeMotionGenerator.class),
                        "evaluators",
                        "Ljava/util/List;",
                        StaticSelector.ACCESS_PUBLIC,
                        StaticSelector.ACCESS_STATIC | java.lang.reflect.Modifier.FINAL),
                StaticSelector.field(
                        "cubism.editor-model.auto-face-motion-generator.x-intensities-xy",
                        EditorTestFixtures.internal(FakeMotionGenerator.class),
                        "xIntensitiesXy",
                        "Ljava/util/Map;",
                        StaticSelector.ACCESS_PUBLIC | StaticSelector.ACCESS_STATIC),
                StaticSelector.field(
                        "cubism.editor-model.auto-face-motion-generator.y-intensities-xy",
                        EditorTestFixtures.internal(FakeMotionGenerator.class),
                        "yIntensitiesXy",
                        "Ljava/util/Map;",
                        StaticSelector.ACCESS_PUBLIC | StaticSelector.ACCESS_STATIC),
                StaticSelector.field(
                        "cubism.editor-model.auto-face-motion-generator.x-intensities-corners",
                        EditorTestFixtures.internal(FakeMotionGenerator.class),
                        "xIntensitiesCorners",
                        "Ljava/util/Map;",
                        StaticSelector.ACCESS_PUBLIC | StaticSelector.ACCESS_STATIC),
                StaticSelector.field(
                        "cubism.editor-model.auto-face-motion-generator.y-intensities-corners",
                        EditorTestFixtures.internal(FakeMotionGenerator.class),
                        "yIntensitiesCorners",
                        "Ljava/util/Map;",
                        StaticSelector.ACCESS_PUBLIC | StaticSelector.ACCESS_STATIC),
                StaticSelector.classSelector(
                        "cubism.editor-model.auto-face-motion-region.class",
                        EditorTestFixtures.internal(FakeMotionRegion.class)),
                StaticSelector.staticMethod(
                        "cubism.editor-model.auto-face-motion-region.value-of",
                        EditorTestFixtures.internal(FakeMotionRegion.class),
                        "valueOf",
                        "(Ljava/lang/String;)" + EditorTestFixtures.type(FakeMotionRegion.class),
                        StaticSelector.ACCESS_PUBLIC),
                StaticSelector.field(
                        "cubism.editor-model.auto-face-motion-slider-factory.instance",
                        EditorTestFixtures.internal(FakeSliderFactory.class),
                        "INSTANCE",
                        EditorTestFixtures.type(FakeSliderFactory.class),
                        StaticSelector.ACCESS_PUBLIC | StaticSelector.ACCESS_STATIC),
                EditorTestFixtures.method(
                        "cubism.editor-model.auto-face-motion-slider-factory.create",
                        FakeSliderFactory.class,
                        "create",
                        "(Ljava/lang/Object;Ljava/lang/Object;Ljava/util/Map;Ljava/util/Map;)Ljava/util/Map;"),
                StaticSelector.field(
                        "cubism.editor-model.auto-face-motion-evaluator-factory.instance",
                        EditorTestFixtures.internal(FakeEvaluatorFactory.class),
                        "INSTANCE",
                        EditorTestFixtures.type(FakeEvaluatorFactory.class),
                        StaticSelector.ACCESS_PUBLIC | StaticSelector.ACCESS_STATIC),
                EditorTestFixtures.method(
                        "cubism.editor-model.auto-face-motion-evaluator-factory.create",
                        FakeEvaluatorFactory.class,
                        "create",
                        "(Ljava/util/Map;Ljava/lang/Object;Z)Ljava/util/List;"),
                EditorTestFixtures.method(
                        "cubism.editor-model.auto-face-motion-evaluator.target-slot",
                        FakeEvaluator.class,
                        "targetSlot",
                        "()" + EditorTestFixtures.type(FakeMotionSlot.class)),
                EditorTestFixtures.method(
                        "cubism.editor-model.auto-face-motion-evaluator.retarget-slot",
                        FakeEvaluator.class,
                        "retargetSlot",
                        "(" + EditorTestFixtures.type(FakeMotionSlot.class) + ")V"),
                EditorTestFixtures.method(
                        "cubism.editor-model.auto-face-motion-slider-pair.x-slider",
                        FakeSliderPair.class,
                        "getXSlider",
                        "()" + EditorTestFixtures.type(FakeMotionSlider.class)),
                EditorTestFixtures.method(
                        "cubism.editor-model.auto-face-motion-slider-pair.y-slider",
                        FakeSliderPair.class,
                        "getYSlider",
                        "()" + EditorTestFixtures.type(FakeMotionSlider.class)),
                EditorTestFixtures.method(
                        "cubism.editor-model.auto-face-motion-slider.control",
                        FakeMotionSlider.class,
                        "getControl",
                        "()" + EditorTestFixtures.type(FakeSliderControl.class)),
                EditorTestFixtures.method(
                        "cubism.editor-model.auto-face-motion-slider.set-updating",
                        FakeMotionSlider.class,
                        "setUpdating",
                        "(Z)V"),
                EditorTestFixtures.method(
                        "cubism.editor-model.auto-face-motion-slider.commit-state",
                        FakeMotionSlider.class,
                        "commitState",
                        "()V"),
                StaticSelector.staticMethod(
                        "cubism.editor-model.auto-face-motion-slider.affected-slots",
                        EditorTestFixtures.internal(FakeMotionSlider.class),
                        "affectedSlots",
                        "(" + EditorTestFixtures.type(FakeMotionSlider.class)
                                + EditorTestFixtures.type(FakeMotionRegion.class) + ")["
                                + EditorTestFixtures.type(FakeMotionSlot.class),
                        StaticSelector.ACCESS_PUBLIC),
                EditorTestFixtures.method(
                        "cubism.editor-model.slider.get-value", FakeSliderControl.class, "getValue", "()I"),
                EditorTestFixtures.method(
                        "cubism.editor-model.slider.set-value", FakeSliderControl.class, "setValue", "(I)V"),
                EditorTestFixtures.method(
                        "cubism.editor-model.slider.get-min", FakeSliderControl.class, "getMin", "()I"),
                EditorTestFixtures.method(
                        "cubism.editor-model.slider.get-max", FakeSliderControl.class, "getMax", "()I"),
                StaticSelector.constructor(
                        "cubism.editor-model.auto-face-slider-undo.create",
                        EditorTestFixtures.internal(FakeAutoFaceDeformerSliderUndo.class),
                        "(" + EditorTestFixtures.type(FakeMotionSlider.class) + ")V",
                        StaticSelector.ACCESS_PUBLIC)));

        if (includePostCommitCallback) {
            writeMembers.add(StaticSelector.field(
                    "cubism.editor-model.auto-face-deformer-post-commit.callback",
                    EditorTestFixtures.internal(FakeDeformerPostCommitCallback.class),
                    "INSTANCE",
                    EditorTestFixtures.type(FakeDeformerPostCommitCallback.class),
                    StaticSelector.ACCESS_PUBLIC | StaticSelector.ACCESS_STATIC));
            writeMembers.add(EditorTestFixtures.method(
                    "cubism.editor-model.auto-face-deformer-post-commit.invoke",
                    FakeDeformerPostCommitCallback.class,
                    "invoke",
                    "(Ljava/lang/Object;)Ljava/lang/Object;"));
        }

        final List<StaticSelector> histMembers = List.of(
                StaticSelector.classSelector(
                        "cubism.editor-history.semantic.auto-face-slider.class",
                        EditorTestFixtures.internal(FakeAutoFaceDeformerSliderUndo.class)),
                EditorTestFixtures.method(
                        "cubism.editor-history.semantic.auto-face-slider.before",
                        FakeAutoFaceDeformerSliderUndo.class,
                        "getBefore",
                        "()I"),
                EditorTestFixtures.method(
                        "cubism.editor-history.semantic.auto-face-slider.after",
                        FakeAutoFaceDeformerSliderUndo.class,
                        "getAfter",
                        "()Ljava/lang/Integer;"));

        final List<StaticSelector> allMembers = new ArrayList<>(writeMembers);
        allMembers.addAll(histMembers);

        return TestVerifiedResolvers.create(
                "5.3.05",
                "adapter.editor-model.readwrite",
                Set.of(cap, histCap),
                Map.of(
                        cap, writeMembers.stream().map(StaticSelector::alias).toList(),
                        histCap, histMembers.stream().map(StaticSelector::alias).toList()),
                allMembers,
                NativeAutoFaceBridgeTest.class.getClassLoader());
    }

    static final class FakeHostUndoState {
        final boolean acceptUndo;
        boolean dropDeformerCreation;
        int undoAddCount;
        int listenerCount;
        int functionListenerCount;
        int postCommitCallbackCount;
        int generateDeformersCount;
        int editBeginCount;
        int editEndCount;
        int evaluatorFactoryCreateCount;
        int motionApplyCount;
        int allEditUndoCount;
        int modelRefreshCount;
        int modelRefreshCountAtApply;
        boolean lastApplySucceeded;
        Map<?, ?> lastDivisionsMap = Map.of();
        List<FakeEvaluator> lastEvaluators = List.of();
        Set<EditorRefreshRequirement> lastRefreshRequirements = Set.of();
        final List<FakeSlot> appliedSlots = new ArrayList<>();
        final List<Object> applySlotEditObjects = new ArrayList<>();
        final List<FakeAutoFaceDeformerSliderUndo> admittedSliderUndos = new ArrayList<>();

        FakeHostUndoState(final boolean acceptUndo) {
            this.acceptUndo = acceptUndo;
        }
    }

    public static final class FakeAppController {
        static FakeAppController activeInstance;
        private final FakeModelDoc doc;

        public FakeAppController(final FakeModelDoc doc) {
            this.doc = doc;
        }

        public static FakeAppController getInstance() {
            return activeInstance;
        }

        public Object getCurrentDocument() {
            return doc;
        }
    }

    public static final class FakeView {
        public Object getCompletePack() {
            return new Object();
        }
    }

    public static final class FakeModelDoc {
        private final FakeEditObject edit;
        private final FakeView view = new FakeView();

        public FakeModelDoc(final FakeEditObject edit) {
            this.edit = edit;
        }

        public Object getEditMode() {
            return new Object();
        }

        public Object getLastActiveView() {
            return view;
        }

        public Object editBegin(final String label) {
            edit.state.editBeginCount++;
            return edit;
        }

        public void editEnd(final Object editObj) {
            edit.state.editEndCount++;
        }
    }

    public static class FakeSimpleUndo {
        final FakeHostUndoState state;
        final List<FakeUndoListener> listeners = new ArrayList<>();

        public FakeSimpleUndo(final String label, final Object source, final Object ignored) {
            this.state = FakeDeformerCreator.activeState;
        }

        FakeSimpleUndo(final FakeHostUndoState state) {
            this.state = state;
        }

        public void addListener(final FakeUndoListener listener) {
            listeners.add(listener);
            if (state != null) {
                state.listenerCount++;
            }
        }

        void fireUndo() {
            for (final FakeUndoListener listener : List.copyOf(listeners)) {
                listener.onUndo();
            }
        }
    }

    public static final class FakeEditObject extends FakeSimpleUndo {
        final List<Runnable> undoActions = new ArrayList<>();
        final List<Object> functionListeners = new ArrayList<>();

        public FakeEditObject(final FakeHostUndoState state) {
            super(state);
        }

        public boolean addUndo(final Object undo, final boolean merge) {
            state.undoAddCount++;
            if (undo instanceof FakeAutoFaceDeformerSliderUndo sliderUndo) {
                state.admittedSliderUndos.add(sliderUndo);
            } else if (undo instanceof FakeAllEditUndo allEditUndo) {
                state.allEditUndoCount++;
                undoActions.add(allEditUndo::undo);
            }
            return state.acceptUndo;
        }

        void undoAll() {
            for (int i = undoActions.size() - 1; i >= 0; i--) {
                undoActions.get(i).run();
            }
            undoActions.clear();
            fireUndo();
        }

        public Object addFunctionListener(final Object listener) {
            functionListeners.add(listener);
            state.functionListenerCount++;
            return new Object();
        }
    }

    public static final class FakeModelSource {
        private final FakeHostUndoState state;
        int updateInstancesCount;

        public FakeModelSource() {
            this(null);
        }

        public FakeModelSource(final FakeHostUndoState state) {
            this.state = state;
        }

        public List<FakePart> getParts() {
            return List.of(
                    new FakePart("PartFace"),
                    new FakePart("PartEyeL"),
                    new FakePart("PartMouth"),
                    new FakePart("PartEyeBallL"));
        }

        public void updateInstances() {
            updateInstancesCount++;
            if (state != null) {
                state.modelRefreshCount++;
            }
        }
    }

    public static final class FakeId {
        private final String value;

        public FakeId(final String value) {
            this.value = value;
        }

        public String getValue() {
            return value;
        }
    }

    public static final class FakePart {
        private final FakeId id;

        public FakePart(final String id) {
            this.id = new FakeId(id);
        }

        public Object getId() {
            return id;
        }
    }

    public enum FakeSlot {
        FACE,
        LEFT_EYE,
        RIGHT_EYE,
        LEFT_EYE_BALL,
        RIGHT_EYE_BALL,
        LEFT_BROW,
        RIGHT_BROW,
        LEFT_EAR,
        RIGHT_EAR,
        NOSE,
        MOUTH
    }

    public enum FakeMotionSlot {
        FACE,
        LEFT_EYE,
        RIGHT_EYE,
        LEFT_BROW,
        RIGHT_BROW,
        LEFT_EAR,
        RIGHT_EAR,
        NOSE,
        MOUTH
    }

    public enum FakeMotionRegion {
        FACE,
        EYE,
        BROW,
        EAR,
        MOUTH,
        NOSE_MINUS,
        NOSE_PLUS
    }

    public static final class FakeSlidableInt {
        int value;

        public FakeSlidableInt(final int initial) {
            this.value = initial;
        }

        public void setValue(final int value) {
            this.value = value;
        }
    }

    public static final class FakeDeformerDivisions {
        final FakeSlidableInt bezierX = new FakeSlidableInt(2);
        final FakeSlidableInt bezierY = new FakeSlidableInt(2);
        final FakeSlidableInt conversionX;
        final FakeSlidableInt conversionY;

        public FakeDeformerDivisions(final FakeSlot slot) {
            this.conversionX = new FakeSlidableInt(
                    switch (slot) {
                        case FACE, LEFT_EYE_BALL, RIGHT_EYE_BALL -> 2;
                        case LEFT_EYE, RIGHT_EYE, LEFT_BROW, RIGHT_BROW, LEFT_EAR, RIGHT_EAR, NOSE, MOUTH -> 3;
                    });
            this.conversionY = new FakeSlidableInt(
                    switch (slot) {
                        case FACE, LEFT_EYE, RIGHT_EYE, LEFT_BROW, RIGHT_BROW, LEFT_EAR, RIGHT_EAR, NOSE -> 3;
                        case MOUTH, LEFT_EYE_BALL, RIGHT_EYE_BALL -> 2;
                    });
        }

        public FakeSlidableInt getBezierX() {
            return bezierX;
        }

        public FakeSlidableInt getBezierY() {
            return bezierY;
        }

        public FakeSlidableInt getConversionX() {
            return conversionX;
        }

        public FakeSlidableInt getConversionY() {
            return conversionY;
        }
    }

    public static final class FakeModel {
        final List<FakeDeformer> deformers = new ArrayList<>();
        final List<FakeParameter> parameters = new ArrayList<>();
        private final FakeParameterSet parameterSet = new FakeParameterSet(parameters);

        public List<FakeDeformer> allDeformers() {
            return deformers;
        }

        public Object parameterSet() {
            return parameterSet;
        }
    }

    public static final class FakeParameterSet {
        private final List<FakeParameter> parameters;

        public FakeParameterSet(final List<FakeParameter> parameters) {
            this.parameters = parameters;
        }

        public List<FakeParameter> parameters() {
            return parameters;
        }
    }

    public static final class FakeParameterSource {
        private final String guid;

        public FakeParameterSource(final String guid) {
            this.guid = guid;
        }

        public Object guid() {
            return guid;
        }
    }

    public static final class FakeParameter {
        private final FakeId id;
        private final FakeParameterSource source;

        public FakeParameter(final String id) {
            this.id = new FakeId(id);
            this.source = new FakeParameterSource(id);
        }

        public Object getId() {
            return id;
        }

        public Object source() {
            return source;
        }
    }

    public static final class FakeKeyformBinding {
        private final FakeId parameterId;
        private final List<Float> keys;

        public FakeKeyformBinding(final FakeId parameterId) {
            this(parameterId, List.of(-30f, 0f, 30f));
        }

        public FakeKeyformBinding(final FakeId parameterId, final List<Float> keys) {
            this.parameterId = parameterId;
            this.keys = new ArrayList<>(keys);
        }

        public Object parameterId() {
            return parameterId;
        }

        public List<Float> keys() {
            return keys;
        }
    }

    public static final class FakeKeyformGrid {
        final List<FakeKeyformBinding> bindings = new ArrayList<>();
        int addKeyCount;
        int removeAllKeyCount;

        public List<FakeKeyformBinding> bindings() {
            return bindings;
        }

        public void addKey(final float key, final Object paramGuid) {
            addKeyCount++;
            final String id = String.valueOf(paramGuid);
            FakeKeyformBinding binding = bindingFor(id);
            if (binding == null) {
                binding = new FakeKeyformBinding(new FakeId(id), List.of());
                bindings.add(binding);
            }
            if (!binding.keys.contains(key)) {
                binding.keys.add(key);
                binding.keys.sort(Float::compare);
            }
        }

        public void removeAllKey(final Object parameterSet, final Object paramGuid) {
            removeAllKeyCount++;
            final String id = String.valueOf(paramGuid);
            bindings.removeIf(b -> id.equals(b.parameterId.getValue()));
        }

        FakeKeyformBinding bindingFor(final String paramId) {
            for (final FakeKeyformBinding b : bindings) {
                if (paramId.equals(b.parameterId.getValue())) {
                    return b;
                }
            }
            return null;
        }

        List<FakeKeyformBinding> snapshot() {
            final List<FakeKeyformBinding> copy = new ArrayList<>();
            for (final FakeKeyformBinding b : bindings) {
                copy.add(new FakeKeyformBinding(b.parameterId, b.keys));
            }
            return copy;
        }

        void restore(final List<FakeKeyformBinding> snapshot) {
            bindings.clear();
            for (final FakeKeyformBinding b : snapshot) {
                bindings.add(new FakeKeyformBinding(b.parameterId, b.keys));
            }
        }
    }

    public static final class FakeAllEditUndo {
        private final FakeKeyformGrid grid;
        private final List<FakeKeyformBinding> snapshot;

        public FakeAllEditUndo(final FakeKeyformGrid grid) {
            this.grid = grid;
            this.snapshot = grid.snapshot();
        }

        public void undo() {
            grid.restore(snapshot);
        }
    }

    public static final class FakeDeformerHandler {
        private final FakeKeyformGrid grid;

        public FakeDeformerHandler(final FakeKeyformGrid grid) {
            this.grid = grid;
        }

        public Object createUndoForAllEdit(final String label) {
            return new FakeAllEditUndo(grid);
        }
    }

    public static final class FakeDeformer {
        private final FakeDeformerSource source;

        public FakeDeformer(final String guid) {
            this(guid, guid);
        }

        public FakeDeformer(final String guid, final String id) {
            this.source = new FakeDeformerSource(guid, id);
        }

        public Object source() {
            return source;
        }
    }

    public static final class FakeDeformerSource {
        private final String guid;
        private final FakeId id;
        final FakeKeyformGrid keyformGrid = new FakeKeyformGrid();
        private final FakeDeformerHandler handler = new FakeDeformerHandler(keyformGrid);

        public FakeDeformerSource(final String guid, final String id) {
            this.guid = guid;
            this.id = new FakeId(id);
        }

        public Object guid() {
            return guid;
        }

        public Object id() {
            return id;
        }

        public Object keyformGrid() {
            return keyformGrid;
        }

        public Object handler() {
            return handler;
        }
    }

    public static final class FakeDeformerCreator {
        static FakeHostUndoState activeState;
        private final Object model;
        private final Map<?, ?> parts;
        private final Map<?, ?> divisions;

        public FakeDeformerCreator(
                final Object pack,
                final Object model,
                final Object editMode,
                final Map<?, ?> parts,
                final Map<?, ?> divisions) {
            this.model = model;
            this.parts = new LinkedHashMap<>(parts);
            this.divisions = new LinkedHashMap<>(divisions);
        }

        @SuppressWarnings("unused")
        private void applySlot(final FakeSlot slot, final Object edit) {
            if (activeState != null) {
                activeState.appliedSlots.add(slot);
                activeState.applySlotEditObjects.add(edit);
                activeState.lastDivisionsMap = divisions;
                if (parts.containsKey(slot)) {
                    activeState.generateDeformersCount++;
                    if (!activeState.dropDeformerCreation && model instanceof FakeModel fakeModel) {
                        fakeModel.deformers.add(new FakeDeformer(
                                "auto-face-deformer-" + slot.name() + "-" + activeState.generateDeformersCount));
                    }
                }
            }
        }
    }

    public static final class FakeDeformerUndoListener {
        final FakeDeformerCreator creator;

        FakeDeformerUndoListener(final FakeDeformerCreator creator) {
            this.creator = creator;
        }
    }

    public static final class FakeDeformerPostCommitCallback {
        public static final FakeDeformerPostCommitCallback INSTANCE = new FakeDeformerPostCommitCallback();
        static FakeHostUndoState activeState;

        public Object invoke(final Object ignored) {
            if (activeState != null) {
                activeState.postCommitCallbackCount++;
            }
            return null;
        }
    }

    public static final class FakeMotionContext {
        final FakeModel model;
        final FakeParameter xParam;
        final FakeParameter yParam;

        public FakeMotionContext(final Object model, final Map<?, ?> guids, final Object xParam, final Object yParam) {
            this.model = (FakeModel) model;
            this.xParam = (FakeParameter) xParam;
            this.yParam = (FakeParameter) yParam;
        }
    }

    public static final class FakeMotionGenerator {
        static FakeHostUndoState activeState;
        public static Map<FakeMotionRegion, Integer> xIntensitiesXy = new EnumMap<>(FakeMotionRegion.class);
        public static Map<FakeMotionRegion, Integer> yIntensitiesXy = new EnumMap<>(FakeMotionRegion.class);
        public static Map<FakeMotionRegion, Integer> xIntensitiesCorners = new EnumMap<>(FakeMotionRegion.class);
        public static Map<FakeMotionRegion, Integer> yIntensitiesCorners = new EnumMap<>(FakeMotionRegion.class);

        public Map<FakeMotionRegion, FakeSliderPair> sliders;
        public List<Object> evaluators;
        private final FakeMotionContext context;

        public FakeMotionGenerator(
                final Object model, final Object editMode, final Object context, final boolean fourCorners) {
            this.context = (FakeMotionContext) context;
        }

        static void resetStaticMaps() {
            xIntensitiesXy = new EnumMap<>(FakeMotionRegion.class);
            yIntensitiesXy = new EnumMap<>(FakeMotionRegion.class);
            xIntensitiesCorners = new EnumMap<>(FakeMotionRegion.class);
            yIntensitiesCorners = new EnumMap<>(FakeMotionRegion.class);
            for (final FakeMotionRegion r : FakeMotionRegion.values()) {
                xIntensitiesXy.put(r, 10);
                yIntensitiesXy.put(r, 10);
                xIntensitiesCorners.put(r, 10);
                yIntensitiesCorners.put(r, 10);
            }
        }

        public void apply(final FakeMotionSlot[] slots, final Object edit) {
            if (activeState != null) {
                activeState.motionApplyCount++;
                activeState.modelRefreshCountAtApply = activeState.modelRefreshCount;
            }
            // Mirror native Cubism: silently return if any assigned deformer lacks [-30, 0, 30] bindings.
            final String xId = ((FakeId) context.xParam.getId()).getValue();
            final String yId = ((FakeId) context.yParam.getId()).getValue();
            boolean allReady = true;
            for (final FakeDeformer deformer : context.model.deformers) {
                final FakeDeformerSource src = (FakeDeformerSource) deformer.source();
                final FakeKeyformBinding xb = src.keyformGrid.bindingFor(xId);
                final FakeKeyformBinding yb = src.keyformGrid.bindingFor(yId);
                if (xb == null
                        || yb == null
                        || !List.of(-30f, 0f, 30f).equals(xb.keys())
                        || !List.of(-30f, 0f, 30f).equals(yb.keys())) {
                    allReady = false;
                    break;
                }
            }
            if (activeState != null) {
                activeState.lastApplySucceeded = allReady;
            }
        }
    }

    public static final class FakeEvaluator {
        private final FakeMotionSlot targetSlot;
        FakeMotionSlot retargetedSlot;
        final List<FakeMotionSlot> retargetHistory = new ArrayList<>();

        public FakeEvaluator(final FakeMotionSlot targetSlot) {
            this.targetSlot = targetSlot;
            this.retargetedSlot = targetSlot;
        }

        public FakeMotionSlot targetSlot() {
            return targetSlot;
        }

        public void retargetSlot(final FakeMotionSlot newSlot) {
            this.retargetedSlot = newSlot;
            this.retargetHistory.add(newSlot);
        }
    }

    public static final class FakeSliderFactory {
        static FakeHostUndoState activeState;
        public static final FakeSliderFactory INSTANCE = new FakeSliderFactory();

        public Map<FakeMotionRegion, FakeSliderPair> create(
                final Object generator, final Object editMode, final Map<?, ?> xMap, final Map<?, ?> yMap) {
            final EnumMap<FakeMotionRegion, FakeSliderPair> out = new EnumMap<>(FakeMotionRegion.class);
            for (final FakeMotionRegion region : FakeMotionRegion.values()) {
                final int xInit = xMap.get(region) instanceof Integer i ? i : 10;
                final int yInit = yMap.get(region) instanceof Integer i ? i : 10;
                out.put(region, new FakeSliderPair(new FakeMotionSlider(xInit), new FakeMotionSlider(yInit)));
            }
            return out;
        }
    }

    public static final class FakeEvaluatorFactory {
        static FakeHostUndoState activeState;
        public static final FakeEvaluatorFactory INSTANCE = new FakeEvaluatorFactory();

        public List<Object> create(final Map<?, ?> sliders, final Object context, final boolean fourCorners) {
            final List<FakeEvaluator> created = List.of(
                    new FakeEvaluator(FakeMotionSlot.FACE),
                    new FakeEvaluator(FakeMotionSlot.LEFT_EAR),
                    new FakeEvaluator(FakeMotionSlot.RIGHT_EAR),
                    new FakeEvaluator(FakeMotionSlot.MOUTH));
            if (activeState != null) {
                activeState.evaluatorFactoryCreateCount++;
                activeState.lastEvaluators = created;
            }
            return new ArrayList<>(created);
        }
    }

    public static final class FakeSliderPair {
        private final FakeMotionSlider xSlider;
        private final FakeMotionSlider ySlider;

        public FakeSliderPair(final FakeMotionSlider xSlider, final FakeMotionSlider ySlider) {
            this.xSlider = xSlider;
            this.ySlider = ySlider;
        }

        public FakeMotionSlider getXSlider() {
            return xSlider;
        }

        public FakeMotionSlider getYSlider() {
            return ySlider;
        }
    }

    public static final class FakeSliderControl {
        private int value;

        public FakeSliderControl(final int initial) {
            this.value = initial;
        }

        public int getValue() {
            return value;
        }

        public void setValue(final int value) {
            this.value = value;
        }

        public int getMin() {
            return 0;
        }

        public int getMax() {
            return 25;
        }
    }

    public static final class FakeMotionSlider {
        private final FakeSliderControl control;
        int committedValue;
        boolean updating;
        boolean updatingSuppressedDuringSet;
        int commitCount;

        public FakeMotionSlider(final int initial) {
            this.control = new FakeSliderControl(initial);
            this.committedValue = initial;
        }

        public FakeSliderControl getControl() {
            return control;
        }

        public void setUpdating(final boolean updating) {
            if (this.updating && !updating) {
                this.updatingSuppressedDuringSet = true;
            }
            this.updating = updating;
        }

        public void commitState() {
            this.committedValue = control.getValue();
            this.commitCount++;
        }

        public static FakeMotionSlot[] affectedSlots(final FakeMotionSlider slider, final FakeMotionRegion region) {
            return switch (region) {
                case FACE -> new FakeMotionSlot[] {FakeMotionSlot.FACE};
                case EYE -> new FakeMotionSlot[] {FakeMotionSlot.LEFT_EYE, FakeMotionSlot.RIGHT_EYE};
                case BROW -> new FakeMotionSlot[] {FakeMotionSlot.LEFT_BROW, FakeMotionSlot.RIGHT_BROW};
                case EAR -> new FakeMotionSlot[] {FakeMotionSlot.LEFT_EAR, FakeMotionSlot.RIGHT_EAR};
                case MOUTH -> new FakeMotionSlot[] {FakeMotionSlot.MOUTH};
                case NOSE_MINUS, NOSE_PLUS -> new FakeMotionSlot[] {FakeMotionSlot.NOSE};
            };
        }
    }

    public static final class FakeAutoFaceDeformerSliderUndo {
        final FakeMotionSlider sliderObj;
        final int beforeValue;
        final int afterValue;

        public FakeAutoFaceDeformerSliderUndo(final FakeMotionSlider sliderObj) {
            this.sliderObj = sliderObj;
            this.beforeValue = sliderObj.committedValue;
            this.afterValue = sliderObj.control.getValue();
        }

        public int getBefore() {
            return beforeValue;
        }

        public Integer getAfter() {
            return afterValue;
        }

        public void undo() {
            sliderObj.control.setValue(beforeValue);
            sliderObj.committedValue = beforeValue;
        }

        public void redo() {
            sliderObj.control.setValue(afterValue);
            sliderObj.committedValue = afterValue;
        }
    }

    public interface FakeUndoListener {
        void onUndo();
    }
}
