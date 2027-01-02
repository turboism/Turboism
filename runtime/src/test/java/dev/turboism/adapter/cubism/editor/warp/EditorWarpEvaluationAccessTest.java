package dev.turboism.adapter.cubism.editor.warp;

import static dev.turboism.adapter.cubism.editor.EditorArtMeshAuthoringReadAccessTest.method;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.editor.object.EditorObjectReadCore;
import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.contract.StaticSelector;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorDefaultKeyformLockReadSelectorContract;
import dev.turboism.mapping.verification.selector.EditorWarpAuthoringSelectorContract;
import dev.turboism.mapping.verification.selector.EditorWarpMirrorSelectorContract;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.model.Point2;
import dev.turboism.sdk.cubism.model.WarpEvaluationSnapshot;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;

final class EditorWarpEvaluationAccessTest {

    private static final DeformerId WARP_ID = new DeformerId("D_WARP_CHILD");
    private static final String SOURCE_GUID = "warp-source-guid-1";
    private static final String FORM_GUID = "warp-form-guid-default";

    @Test
    void readsEvaluatedCanvasAndLocalPointsEvenWithMorphTargets() throws Exception {
        final Fixture fixture = new Fixture(true, true, false);
        final WarpEvaluationSnapshot snapshot = onEdt(() -> new EditorWarpEvaluationAccess(fixture.resolver())
                .read(WARP_ID, fixture.warpSource, fixture.warpInstance, fixture.modelSource));

        assertEquals(WARP_ID, snapshot.deformerId());
        assertEquals(SOURCE_GUID, snapshot.sourceGuid());
        assertEquals(1, snapshot.rows());
        assertEquals(1, snapshot.columns());
        assertTrue(snapshot.quadTransform());
        assertEquals(Optional.of(FORM_GUID), snapshot.currentKeyformGuid());
        assertTrue(snapshot.currentKeyformStored());
        assertTrue(snapshot.currentKeyformIsDefault());
        assertFalse(snapshot.defaultKeyformLocked());
        assertTrue(snapshot.hasMorphTargets());
        assertEquals(new Point2(100f, 200f), snapshot.canvasControlPoints().get(0));
        assertEquals(new Point2(0f, 0f), snapshot.localControlPoints().get(0));
    }

    @Test
    void writesCanvasPointsThroughParentInverseAndPreservesBlendShapeDelta() throws Exception {
        final Fixture fixture = new Fixture(true, true, false);
        fixture.interpolatedForm.positions = new float[] {0.1f, -0.1f, 1.1f, -0.1f, 0.1f, 0.9f, 1.1f, 0.9f};
        final EditorWarpEvaluationAccess access = new EditorWarpEvaluationAccess(fixture.resolver());
        final WarpEvaluationSnapshot expected =
                onEdt(() -> access.read(WARP_ID, fixture.warpSource, fixture.warpInstance, fixture.modelSource));

        final List<Point2> targetCanvas =
                List.of(new Point2(120f, 240f), new Point2(320f, 240f), new Point2(120f, 440f), new Point2(320f, 440f));

        final AtomicBoolean committed = new AtomicBoolean(false);
        access.writeCanvasPositions(
                WARP_ID,
                () -> new EditorObjectReadCore.DeformerRef(
                        WARP_ID.value(), fixture.warpSource, fixture.warpInstance, EditorObjectReadCore.Kind.WARP),
                fixture.modelSource,
                fixture.model,
                expected,
                targetCanvas,
                () -> {},
                (label, mutation, applied, compensation, restored) -> {
                    mutation.run();
                    assertTrue(applied.getAsBoolean());
                    committed.set(true);
                });

        assertTrue(committed.get());
        assertTrue(fixture.storedForm.updated);
        assertTrue(fixture.warpSource.updatedFlag);
        assertArrayEquals(
                new float[] {0.0f, 0.3f, 1.0f, 0.3f, 0.0f, 1.3f, 1.0f, 1.3f}, fixture.storedForm.positions, 1.0E-4f);
    }

    @Test
    void rejectsWriteWhenDefaultKeyformIsLocked() throws Exception {
        final Fixture fixture = new Fixture(false, false, true);
        final EditorWarpEvaluationAccess access = new EditorWarpEvaluationAccess(fixture.resolver());
        final WarpEvaluationSnapshot expected =
                onEdt(() -> access.read(WARP_ID, fixture.warpSource, fixture.warpInstance, fixture.modelSource));

        final List<Point2> targetCanvas =
                List.of(new Point2(10f, 10f), new Point2(210f, 10f), new Point2(10f, 210f), new Point2(210f, 210f));

        final IllegalStateException error = assertThrows(
                IllegalStateException.class,
                () -> access.writeCanvasPositions(
                        WARP_ID,
                        () -> new EditorObjectReadCore.DeformerRef(
                                WARP_ID.value(),
                                fixture.warpSource,
                                fixture.warpInstance,
                                EditorObjectReadCore.Kind.WARP),
                        fixture.modelSource,
                        fixture.model,
                        expected,
                        targetCanvas,
                        () -> {},
                        (label, mutation, applied, compensation, restored) -> mutation.run()));
        assertTrue(error.getMessage().contains("locked"));
    }

    @Test
    void readFailsOpenWhileWriteFailsClosedWhenDefaultKeyformLockContractUnauthorized() throws Exception {
        final Fixture fixture = new Fixture(false, false, false);
        final VerifiedMemberResolver withoutLockAuth = fixture.resolverWithoutDefaultKeyformLock();
        final EditorWarpEvaluationAccess access = new EditorWarpEvaluationAccess(withoutLockAuth);

        final WarpEvaluationSnapshot expected =
                onEdt(() -> access.read(WARP_ID, fixture.warpSource, fixture.warpInstance, fixture.modelSource));
        assertFalse(expected.defaultKeyformLocked());

        final List<Point2> targetCanvas =
                List.of(new Point2(10f, 10f), new Point2(210f, 10f), new Point2(10f, 210f), new Point2(210f, 210f));

        final IllegalStateException error = assertThrows(
                IllegalStateException.class,
                () -> access.writeCanvasPositions(
                        WARP_ID,
                        () -> new EditorObjectReadCore.DeformerRef(
                                WARP_ID.value(),
                                fixture.warpSource,
                                fixture.warpInstance,
                                EditorObjectReadCore.Kind.WARP),
                        fixture.modelSource,
                        fixture.model,
                        expected,
                        targetCanvas,
                        () -> {},
                        (label, mutation, applied, compensation, restored) -> mutation.run()));
        assertEquals("Default keyform is locked", error.getMessage());
    }

    @Test
    void rejectsOffEdtAndFormatsUnauthorizedReadDiagnostics() throws Exception {
        final Fixture fixture = new Fixture(false, false, false);
        final EditorWarpEvaluationAccess access = new EditorWarpEvaluationAccess(fixture.resolver());

        final IllegalStateException offEdt = assertThrows(
                IllegalStateException.class,
                () -> access.read(WARP_ID, fixture.warpSource, fixture.warpInstance, fixture.modelSource));
        assertEquals("Evaluated Warp reads require the Editor thread", offEdt.getMessage());

        final VerifiedMemberResolver unauthorized = TestVerifiedResolvers.create(
                "5.3.04",
                EditorWarpMirrorSelectorContract.ADAPTER_SLICE_ID,
                Set.of("cubism.editor-model.unrelated"),
                List.of(StaticSelector.classSelector(
                        "cubism.editor-model.unrelated",
                        FakeWarpInstance.class.getName().replace('.', '/'))),
                FakeWarpInstance.class.getClassLoader());
        final EditorWarpEvaluationAccess unauthorizedAccess = new EditorWarpEvaluationAccess(unauthorized);
        final UnsupportedOperationException denied = assertThrows(
                UnsupportedOperationException.class,
                () -> onEdt(() -> unauthorizedAccess.read(
                        WARP_ID, fixture.warpSource, fixture.warpInstance, fixture.modelSource)));
        assertTrue(denied.getMessage().startsWith("Verified evaluated Warp reads are unavailable (admitted="));
        assertTrue(denied.getMessage().contains("missing=["));
        assertTrue(denied.getMessage().contains(EditorDeformerEvaluationSupport.CALCULATED_FORM));
    }

    private static <T> T onEdt(final CheckedSupplier<T> action) throws Exception {
        final AtomicReference<T> value = new AtomicReference<>();
        final AtomicReference<Throwable> failure = new AtomicReference<>();
        SwingUtilities.invokeAndWait(() -> {
            try {
                value.set(action.get());
            } catch (Throwable throwable) {
                failure.set(throwable);
            }
        });
        if (failure.get() != null) {
            if (failure.get() instanceof Exception exception) {
                throw exception;
            }
            throw new AssertionError(failure.get());
        }
        return value.get();
    }

    @FunctionalInterface
    private interface CheckedSupplier<T> {
        T get() throws Exception;
    }

    public record Guid(String text) {
        public String value() {
            return text;
        }
    }

    public static final class FakeMorphSet {
        final List<Object> targets;

        FakeMorphSet(final boolean hasMorphs) {
            this.targets = hasMorphs ? List.of(new Object()) : List.of();
        }

        public List<Object> morphTargets() {
            return targets;
        }
    }

    public static final class FakeForm {
        final Guid guid;
        float[] positions;
        boolean updated;

        FakeForm(final String guid, final float[] positions) {
            this.guid = new Guid(guid);
            this.positions = positions;
        }

        public Guid guid() {
            return guid;
        }

        public float[] positions() {
            return positions;
        }

        public void setPositions(final float[] next) {
            this.positions = next.clone();
        }

        public void setUpdated() {
            this.updated = true;
        }
    }

    public static final class FakeWarpSource {
        final Guid guid = new Guid(SOURCE_GUID);
        final FakeForm defaultForm;
        final FakeWarpSource parent;
        final FakeMorphSet morphSet;
        boolean updatedFlag;

        FakeWarpSource(final FakeForm defaultForm, final FakeWarpSource parent, final boolean hasMorphs) {
            this.defaultForm = defaultForm;
            this.parent = parent;
            this.morphSet = hasMorphs ? new FakeMorphSet(true) : null;
        }

        public Guid guid() {
            return guid;
        }

        public int row() {
            return 1;
        }

        public int col() {
            return 1;
        }

        public boolean quadTransform() {
            return true;
        }

        public List<FakeForm> keyforms() {
            return List.of(defaultForm);
        }

        public FakeForm defaultKeyForm() {
            return defaultForm;
        }

        public FakeWarpSource targetDeformerSource() {
            return parent;
        }

        public boolean locked() {
            return false;
        }

        public boolean lockedInHierarchy() {
            return false;
        }

        public FakeMorphSet morphTargetSet() {
            return morphSet;
        }

        public void setUpdatedFlag() {
            this.updatedFlag = true;
        }

        public Object handler() {
            return new Object();
        }
    }

    public static final class FakeWarpInstance {
        final FakeWarpSource source;
        final FakeForm currentForm;
        final FakeForm calculatedForm;
        final FakeForm interpolatedForm;

        FakeWarpInstance(
                final FakeWarpSource source,
                final FakeForm currentForm,
                final FakeForm calculatedForm,
                final FakeForm interpolatedForm) {
            this.source = source;
            this.currentForm = currentForm;
            this.calculatedForm = calculatedForm;
            this.interpolatedForm = interpolatedForm;
        }

        public FakeWarpSource source() {
            return source;
        }

        public FakeForm currentKeyform() {
            return currentForm;
        }

        public FakeForm calculatedForm() {
            return calculatedForm;
        }

        public FakeForm interpolatedForm() {
            return interpolatedForm;
        }

        public void transformCanvasToLocal(
                final float[] in, final float[] out, final int count, final int offset, final int stride) {
            for (int i = 0; i < count; i++) {
                final int idx = offset + i * stride;
                out[idx] = (in[idx] - 100f) / 200f;
                out[idx + 1] = (in[idx + 1] - 200f) / 200f;
            }
        }

        public void transformLocalToCanvas(
                final float[] in, final float[] out, final int count, final int offset, final int stride) {
            for (int i = 0; i < count; i++) {
                final int idx = offset + i * stride;
                out[idx] = 100f + in[idx] * 200f;
                out[idx + 1] = 200f + in[idx + 1] * 200f;
            }
        }
    }

    public static final class FakeModelSource {
        final boolean defaultLocked;

        FakeModelSource(final boolean defaultLocked) {
            this.defaultLocked = defaultLocked;
        }

        public boolean defaultKeyformLocked() {
            return defaultLocked;
        }

        public void updateInstances() {}
    }

    public static final class FakeModel {
        final List<FakeWarpInstance> deformers;

        FakeModel(final List<FakeWarpInstance> deformers) {
            this.deformers = deformers;
        }

        public List<FakeWarpInstance> allDeformers() {
            return deformers;
        }
    }

    public static final class FakeApp {
        public static FakeApp instance() {
            return new FakeApp();
        }

        public FakeApp completePack() {
            return this;
        }

        public void updatePartPalette() {}

        public void updateDeformerPalette() {}

        public void repaintCanvas() {}
    }

    public interface FakeUndoListener {
        void run(Object event);
    }

    public static final class FakeHandler {
        public Object createUndo(final String label) {
            return new Object();
        }

        public boolean add(final Object edit, final Object undo, final boolean significant) {
            return true;
        }

        public void addListener(final FakeUndoListener listener) {}
    }

    private static final class Fixture {
        final FakeModelSource modelSource;
        final FakeForm storedForm = new FakeForm(FORM_GUID, new float[] {0f, 0f, 1f, 0f, 0f, 1f, 1f, 1f});
        final FakeForm interpolatedForm = new FakeForm(FORM_GUID, new float[] {0f, 0f, 1f, 0f, 0f, 1f, 1f, 1f});
        final FakeForm calculatedForm =
                new FakeForm(FORM_GUID, new float[] {100f, 200f, 300f, 200f, 100f, 400f, 300f, 400f});
        final FakeWarpSource parentSource;
        final FakeWarpInstance parentInstance;
        final FakeWarpSource warpSource;
        final FakeWarpInstance warpInstance;
        final FakeModel model;

        Fixture(final boolean hasParent, final boolean hasMorphs, final boolean defaultLocked) {
            this.modelSource = new FakeModelSource(defaultLocked);
            this.parentSource = hasParent ? new FakeWarpSource(storedForm, null, false) : null;
            this.parentInstance =
                    hasParent ? new FakeWarpInstance(parentSource, storedForm, calculatedForm, interpolatedForm) : null;
            this.warpSource = new FakeWarpSource(storedForm, parentSource, hasMorphs);
            this.warpInstance = new FakeWarpInstance(warpSource, storedForm, calculatedForm, interpolatedForm);
            this.model = new FakeModel(
                    parentInstance == null ? List.of(warpInstance) : List.of(parentInstance, warpInstance));
        }

        VerifiedMemberResolver resolver() {
            return TestVerifiedResolvers.create(
                    "5.3.04",
                    EditorWarpMirrorSelectorContract.ADAPTER_SLICE_ID,
                    Set.of(
                            EditorWarpMirrorSelectorContract.CAPABILITY_ID,
                            EditorWarpAuthoringSelectorContract.WRITE_CAPABILITY_ID,
                            EditorDefaultKeyformLockReadSelectorContract.CAPABILITY_ID,
                            "cubism.editor-model.objects.read",
                            "cubism.editor-history.semantic-read",
                            "cubism.editor-model.morph-target.read"),
                    selectors(),
                    FakeWarpInstance.class.getClassLoader());
        }

        VerifiedMemberResolver resolverWithoutDefaultKeyformLock() {
            return TestVerifiedResolvers.create(
                    "5.3.04",
                    EditorWarpMirrorSelectorContract.ADAPTER_SLICE_ID,
                    Set.of(
                            EditorWarpMirrorSelectorContract.CAPABILITY_ID,
                            EditorWarpAuthoringSelectorContract.WRITE_CAPABILITY_ID,
                            "cubism.editor-model.objects.read",
                            "cubism.editor-history.semantic-read",
                            "cubism.editor-model.morph-target.read"),
                    selectors(),
                    FakeWarpInstance.class.getClassLoader());
        }

        private static List<StaticSelector> selectors() {
            final String m = "cubism.editor-model.";
            return List.of(
                    method(m + "warp-source.row", FakeWarpSource.class, "row"),
                    method(m + "warp-source.col", FakeWarpSource.class, "col"),
                    method(m + "warp-source.quad-transform", FakeWarpSource.class, "quadTransform"),
                    method(m + "warp-source.keyforms", FakeWarpSource.class, "keyforms"),
                    method(m + "deformer-source.guid", FakeWarpSource.class, "guid"),
                    method(m + "guid.value", Guid.class, "value"),
                    method("cubism.editor-history.semantic.form.guid", FakeForm.class, "guid"),
                    method(m + "form-guid.value", Guid.class, "value"),
                    method(m + "warp-form.positions", FakeForm.class, "positions"),
                    method(m + "warp-form.set-positions", FakeForm.class, "setPositions", float[].class),
                    method(m + "form.set-updated", FakeForm.class, "setUpdated"),
                    method(m + "deformer-source.set-updated-flag", FakeWarpSource.class, "setUpdatedFlag"),
                    method(m + "deformer.current-keyform", FakeWarpInstance.class, "currentKeyform"),
                    method(m + "deformer.source", FakeWarpInstance.class, "source"),
                    method(m + "parameter-controllable.calculated-form", FakeWarpInstance.class, "calculatedForm"),
                    method(m + "parameter-controllable.interpolated-form", FakeWarpInstance.class, "interpolatedForm"),
                    method(
                            m + "parameter-controllable-source.default-key-form",
                            FakeWarpSource.class,
                            "defaultKeyForm"),
                    method(
                            m + "parameter-controllable-source.target-deformer-source",
                            FakeWarpSource.class,
                            "targetDeformerSource"),
                    method(m + "parameter-controllable-source.locked", FakeWarpSource.class, "locked"),
                    method(
                            m + "parameter-controllable-source.locked-in-hierarchy",
                            FakeWarpSource.class,
                            "lockedInHierarchy"),
                    method(m + "parameter-controllable.morph-target-set", FakeWarpSource.class, "morphTargetSet"),
                    method(m + "morph-target-set.morph-targets", FakeMorphSet.class, "morphTargets"),
                    method(m + "model-source.default-keyform-locked", FakeModelSource.class, "defaultKeyformLocked"),
                    method(m + "model.all-deformers", FakeModel.class, "allDeformers"),
                    method(
                            m + "deformer.transform-canvas-to-local",
                            FakeWarpInstance.class,
                            "transformCanvasToLocal",
                            float[].class,
                            float[].class,
                            int.class,
                            int.class,
                            int.class),
                    method(
                            m + "deformer.transform-local-to-canvas",
                            FakeWarpInstance.class,
                            "transformLocalToCanvas",
                            float[].class,
                            float[].class,
                            int.class,
                            int.class,
                            int.class),
                    method(m + "parameter-controllable-source.handler", FakeWarpSource.class, "handler"),
                    method(
                            m + "parameter-controllable-handler.create-undo-for-keyform-edit",
                            FakeHandler.class,
                            "createUndo",
                            String.class),
                    method(m + "undo.add", FakeHandler.class, "add", Object.class, Object.class, boolean.class),
                    method(m + "undo.add-listener", FakeHandler.class, "addListener", FakeUndoListener.class),
                    StaticSelector.classSelector(
                            m + "undo-listener.class",
                            FakeUndoListener.class.getName().replace('.', '/')),
                    method(m + "model-source.update-instances", FakeModelSource.class, "updateInstances"),
                    method(m + "app-controller.instance", FakeApp.class, "instance"),
                    method(m + "app-controller.complete-pack", FakeApp.class, "completePack"),
                    method(m + "complete-pack.update-part-palette", FakeApp.class, "updatePartPalette"),
                    method(m + "complete-pack.update-deformer-palette", FakeApp.class, "updateDeformerPalette"),
                    method(m + "complete-pack.repaint-canvas", FakeApp.class, "repaintCanvas"));
        }
    }
}
