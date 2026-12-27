package dev.turboism.adapter.cubism.editor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.editor.bridge.*;
import dev.turboism.adapter.cubism.editor.bridge.NativeAutoFaceBridge;
import dev.turboism.adapter.cubism.editor.physics.PhysicsAuthoringRuntime;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringTransactionCoordinator;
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
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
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
    void generateDeformersAdmitsNativeUndoAndFailsClosedWhenUndoRejected() throws Exception {
        final FakeHostUndoState acceptState = new FakeHostUndoState(true);
        final VerifiedMemberResolver acceptingResolver = buildAutoFaceUndoResolver(acceptState);
        final FakeEditObject acceptEdit = new FakeEditObject(acceptState);
        final FakeModelDoc acceptDoc = new FakeModelDoc(acceptEdit);
        final FakeModelSource acceptSource = new FakeModelSource();
        final FakeModel acceptModel = new FakeModel();
        final PhysicsAuthoringRuntime acceptRuntime = new PhysicsAuthoringRuntime(
                write -> {
                    final var contribution = write.contribution(() -> false);
                    final Object edit = acceptDoc.editBegin(contribution.standaloneLabel());
                    try {
                        contribution.undoAdmission().admit(edit, contribution.standaloneLabel());
                        contribution.mutation().run();
                        assertTrue(contribution.applied().getAsBoolean());
                        contribution.afterCommit().run();
                    } finally {
                        acceptDoc.editEnd(edit);
                    }
                },
                acceptingResolver,
                (subject, label) -> {});

        NativeAutoFaceBridge.generateDeformers(
                acceptingResolver,
                (id, m) -> {},
                acceptRuntime,
                "model-1",
                acceptSource,
                acceptModel,
                new AutoFaceDeformerRequest(Map.of(AutoFacePartSlot.FACE, new PartId("PartFace"))));

        assertEquals(1, acceptState.undoAddCount, "generateDeformers must admit SimpleUndo into edit object");
        assertEquals(1, acceptState.listenerCount, "generateDeformers must register undo replay listener");
        assertEquals(1, acceptState.generateDeformersCount, "native deformer generator must run once");
        assertEquals(1, acceptState.editEndCount, "edit envelope must close cleanly");

        // Now verify fail-closed when host Undo admission rejects the undo (returns false)
        final FakeHostUndoState rejectState = new FakeHostUndoState(false);
        final VerifiedMemberResolver rejectingResolver = buildAutoFaceUndoResolver(rejectState);
        final FakeEditObject rejectEdit = new FakeEditObject(rejectState);
        final FakeModelDoc rejectDoc = new FakeModelDoc(rejectEdit);
        final FakeModelSource rejectSource = new FakeModelSource();
        final FakeModel rejectModel = new FakeModel();
        final PhysicsAuthoringRuntime rejectRuntime = new PhysicsAuthoringRuntime(
                write -> {
                    final var contribution = write.contribution(() -> false);
                    final Object edit = rejectDoc.editBegin(contribution.standaloneLabel());
                    try {
                        contribution.undoAdmission().admit(edit, contribution.standaloneLabel());
                        contribution.mutation().run();
                    } finally {
                        rejectDoc.editEnd(edit);
                    }
                },
                rejectingResolver,
                (subject, label) -> {});

        assertThrows(
                IllegalStateException.class,
                () -> NativeAutoFaceBridge.generateDeformers(
                        rejectingResolver,
                        (id, m) -> {},
                        rejectRuntime,
                        "model-1",
                        rejectSource,
                        rejectModel,
                        new AutoFaceDeformerRequest(Map.of(AutoFacePartSlot.FACE, new PartId("PartFace")))));
        assertEquals(1, rejectState.undoAddCount, "undo admission must be attempted");
        assertEquals(0, rejectState.listenerCount, "listener must not register when undo admission fails");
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

    private static VerifiedMemberResolver buildAutoFaceUndoResolver(final FakeHostUndoState state) {
        final String cap = "cubism.editor-model.auto-face.write";
        final FakeEditObject edit = new FakeEditObject(state);
        final FakeModelDoc doc = new FakeModelDoc(edit);
        FakeAppController.activeInstance = new FakeAppController(doc);
        FakeDeformerCreator.activeState = state;
        final List<dev.turboism.mapping.verification.StaticSelector> members = List.of(
                dev.turboism.mapping.verification.StaticSelector.staticMethod(
                        "cubism.editor-model.app-controller.instance",
                        EditorTestFixtures.internal(FakeAppController.class),
                        "getInstance",
                        "()" + EditorTestFixtures.type(FakeAppController.class),
                        dev.turboism.mapping.verification.StaticSelector.ACCESS_PUBLIC),
                EditorTestFixtures.method(
                        "cubism.editor-model.app-controller.current-document",
                        FakeAppController.class,
                        "getCurrentDocument",
                        "()Ljava/lang/Object;"),
                dev.turboism.mapping.verification.StaticSelector.classSelector(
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
                dev.turboism.mapping.verification.StaticSelector.classSelector(
                        "cubism.editor-model.part-source.class", EditorTestFixtures.internal(FakePart.class)),
                EditorTestFixtures.method(
                        "cubism.editor-model.part-source.id", FakePart.class, "getId", "()Ljava/lang/Object;"),
                EditorTestFixtures.method(
                        "cubism.editor-model.id.value", FakeId.class, "getValue", "()Ljava/lang/String;"),
                dev.turboism.mapping.verification.StaticSelector.classSelector(
                        "cubism.editor-model.auto-face-deformer-slot.class",
                        EditorTestFixtures.internal(FakeSlot.class)),
                dev.turboism.mapping.verification.StaticSelector.staticMethod(
                        "cubism.editor-model.auto-face-deformer-slot.value-of",
                        EditorTestFixtures.internal(FakeSlot.class),
                        "valueOf",
                        "(Ljava/lang/String;)" + EditorTestFixtures.type(FakeSlot.class),
                        dev.turboism.mapping.verification.StaticSelector.ACCESS_PUBLIC),
                dev.turboism.mapping.verification.StaticSelector.constructor(
                        "cubism.editor-model.auto-face-deformer-creator.create",
                        EditorTestFixtures.internal(FakeDeformerCreator.class),
                        "(Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;Ljava/util/Map;Ljava/util/Map;)V",
                        dev.turboism.mapping.verification.StaticSelector.ACCESS_PUBLIC),
                EditorTestFixtures.method(
                        "cubism.editor-model.auto-face-deformer-creator.run", FakeDeformerCreator.class, "run", "()V"),
                dev.turboism.mapping.verification.StaticSelector.constructor(
                        "cubism.editor-model.simple-undo.create",
                        EditorTestFixtures.internal(FakeSimpleUndo.class),
                        "(Ljava/lang/String;Ljava/lang/Object;Ljava/lang/Object;)V",
                        dev.turboism.mapping.verification.StaticSelector.ACCESS_PUBLIC),
                EditorTestFixtures.method(
                        "cubism.editor-model.undo.add", FakeEditObject.class, "addUndo", "(Ljava/lang/Object;Z)Z"),
                dev.turboism.mapping.verification.StaticSelector.classSelector(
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
                        "cubism.editor-model.deformer.source", FakeDeformer.class, "source", "()Ljava/lang/Object;"),
                EditorTestFixtures.method(
                        "cubism.editor-model.deformer-source.guid",
                        FakeDeformerSource.class,
                        "guid",
                        "()Ljava/lang/Object;"));
        final List<String> aliases = members.stream()
                .map(dev.turboism.mapping.verification.StaticSelector::alias)
                .toList();
        return TestVerifiedResolvers.create(
                "5.3.05",
                "fixture",
                Set.of(cap),
                Map.of(cap, aliases),
                members,
                NativeAutoFaceBridgeTest.class.getClassLoader());
    }

    static final class FakeHostUndoState {
        final boolean acceptUndo;
        boolean dropDeformerCreation;
        int undoAddCount;
        int listenerCount;
        int generateDeformersCount;
        int editEndCount;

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
            return edit;
        }

        public void editEnd(final Object editObj) {
            edit.state.editEndCount++;
        }
    }

    public static final class FakeEditObject {
        final FakeHostUndoState state;

        public FakeEditObject(final FakeHostUndoState state) {
            this.state = state;
        }

        public boolean addUndo(final Object undo, final boolean merge) {
            state.undoAddCount++;
            return state.acceptUndo;
        }
    }

    public static final class FakeModelSource {
        public List<FakePart> getParts() {
            return List.of(new FakePart("PartFace"));
        }

        public void updateInstances() {}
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
        FACE
    }

    public static final class FakeModel {
        final java.util.List<FakeDeformer> deformers = new java.util.ArrayList<>();

        public List<FakeDeformer> allDeformers() {
            return deformers;
        }
    }

    public static final class FakeDeformer {
        private final FakeDeformerSource source;

        public FakeDeformer(final String guid) {
            this.source = new FakeDeformerSource(guid);
        }

        public Object source() {
            return source;
        }
    }

    public static final class FakeDeformerSource {
        private final String guid;

        public FakeDeformerSource(final String guid) {
            this.guid = guid;
        }

        public Object guid() {
            return guid;
        }
    }

    public static final class FakeDeformerCreator {
        static FakeHostUndoState activeState;
        private final Object model;

        public FakeDeformerCreator(
                final Object pack,
                final Object model,
                final Object editMode,
                final Map<?, ?> parts,
                final Map<?, ?> extras) {
            this.model = model;
        }

        public void run() {
            if (activeState != null) {
                activeState.generateDeformersCount++;
                if (!activeState.dropDeformerCreation && model instanceof FakeModel fakeModel) {
                    fakeModel.deformers.add(
                            new FakeDeformer("auto-face-deformer-" + activeState.generateDeformersCount));
                }
            }
        }
    }

    public interface FakeUndoListener {
        void onUndo();
    }

    public static final class FakeSimpleUndo {
        private final FakeHostUndoState state;

        public FakeSimpleUndo(final String label, final Object source, final Object ignored) {
            this.state = FakeDeformerCreator.activeState;
        }

        public void addListener(final FakeUndoListener listener) {
            if (state != null) {
                state.listenerCount++;
            }
        }
    }
}
