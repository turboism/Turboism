package dev.turboism.adapter.cubism.editor.warp;

import static dev.turboism.adapter.cubism.editor.EditorArtMeshAuthoringReadAccessTest.method;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.editor.host.EditorHostThread;
import dev.turboism.adapter.cubism.editor.object.EditorObjectReadCore;
import dev.turboism.adapter.cubism.editor.object.EditorWarpAuthoringReadAccess;
import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.contract.StaticSelector;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorDefaultKeyformLockReadSelectorContract;
import dev.turboism.mapping.verification.selector.EditorWarpAuthoringSelectorContract;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.model.Point2;
import dev.turboism.sdk.cubism.model.WarpAuthoringSnapshot;
import dev.turboism.sdk.cubism.model.WarpAuthoringSnapshot.Coordinate;
import dev.turboism.sdk.cubism.model.WarpKeyformPositions;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

final class EditorWarpBatchCanvasKeyformTest {

    private static final DeformerId WARP_ID = new DeformerId("D_WARP_CHILD");
    private static final double MAX_RESIDUAL = 0.01;

    @Test
    void writesCanvasKeyformsThroughStaticParentChainWithRoundTripWithinTolerance() {
        final Fixture f = new Fixture(true, false, false);
        final WarpAuthoringSnapshot before = f.read();

        final List<Point2> targetCanvasMin =
                List.of(new Point2(120f, 210f), new Point2(280f, 220f), new Point2(130f, 390f), new Point2(290f, 400f));
        final List<Point2> targetCanvasMax =
                List.of(new Point2(150f, 250f), new Point2(350f, 260f), new Point2(160f, 430f), new Point2(360f, 440f));

        f.writeCanvasBatch(
                before,
                List.of(
                        new WarpKeyformPositions(List.of(new Coordinate("param-x", -1f)), "f-min", targetCanvasMin),
                        new WarpKeyformPositions(List.of(new Coordinate("param-x", 1f)), "f-max", targetCanvasMax)));

        assertEquals(1, f.writes);
        final WarpAuthoringSnapshot after = f.read();
        // Default keyform was not edited and remains untouched.
        assertEquals(before.forms().get(1).controlPoints(), after.forms().get(1).controlPoints());

        // Verify stored local positions round-trip through parent forward transform within 0.01.
        assertRoundTripWithinTolerance(f.parentInstance, after.forms().get(0).controlPoints(), targetCanvasMin);
        assertRoundTripWithinTolerance(f.parentInstance, after.forms().get(2).controlPoints(), targetCanvasMax);
        // Stored local coordinates differ from canvas coordinates (not written raw).
        assertNotEquals(targetCanvasMin, after.forms().get(0).controlPoints());
    }

    @Test
    void allowsStaticAncestorBoundToDisjointParameterAxis() {
        final Fixture f = new Fixture(true, false, false);
        // Bind parent to an unrelated parameter ("param-other").
        f.parentSource.grid.bindings.add(
                new FakeBinding("param-other", "ParamOther", -1f, 0f, 1f, List.of(-1f, 0f, 1f)));
        final WarpAuthoringSnapshot before = f.read();

        final List<Point2> targetCanvas =
                List.of(new Point2(140f, 230f), new Point2(340f, 230f), new Point2(140f, 430f), new Point2(340f, 430f));
        f.writeCanvasBatch(
                before,
                List.of(new WarpKeyformPositions(List.of(new Coordinate("param-x", 1f)), "f-max", targetCanvas)));

        assertEquals(1, f.writes);
        assertRoundTripWithinTolerance(f.parentInstance, f.read().forms().get(2).controlPoints(), targetCanvas);
    }

    @Test
    void rejectsDirectParentAndGrandparentSharingBoundParameterAxis() {
        final Fixture directShared = new Fixture(true, false, false);
        directShared.parentSource.grid.bindings.add(
                new FakeBinding("param-x", "ParamX", -1f, 0f, 1f, List.of(-1f, 0f, 1f)));
        final WarpAuthoringSnapshot beforeDirect = directShared.read();
        final List<Point2> targetCanvas =
                List.of(new Point2(140f, 230f), new Point2(340f, 230f), new Point2(140f, 430f), new Point2(340f, 430f));

        final IllegalStateException directError = assertThrows(
                IllegalStateException.class,
                () -> directShared.writeCanvasBatch(
                        beforeDirect,
                        List.of(new WarpKeyformPositions(
                                List.of(new Coordinate("param-x", 1f)), "f-max", targetCanvas))));
        assertTrue(directError.getMessage().contains("ParamX"));
        assertEquals(0, directShared.writes);

        final Fixture grandShared = new Fixture(true, true, false);
        grandShared.grandparentSource.grid.bindings.add(
                new FakeBinding("param-x", "ParamX", -1f, 0f, 1f, List.of(-1f, 0f, 1f)));
        final WarpAuthoringSnapshot beforeGrand = grandShared.read();

        final IllegalStateException grandError = assertThrows(
                IllegalStateException.class,
                () -> grandShared.writeCanvasBatch(
                        beforeGrand,
                        List.of(new WarpKeyformPositions(
                                List.of(new Coordinate("param-x", 1f)), "f-max", targetCanvas))));
        assertTrue(grandError.getMessage().contains("ParamX"));
        assertEquals(0, grandShared.writes);
    }

    @Test
    void respectsDefaultKeyformLockAndAllowsNonDefaultBatch() {
        final Fixture f = new Fixture(true, false, true);
        final WarpAuthoringSnapshot before = f.read();
        final List<Point2> targetCanvas =
                List.of(new Point2(150f, 250f), new Point2(350f, 250f), new Point2(150f, 450f), new Point2(350f, 450f));

        final IllegalStateException lockedErr = assertThrows(
                IllegalStateException.class,
                () -> f.writeCanvasBatch(
                        before,
                        List.of(new WarpKeyformPositions(
                                List.of(new Coordinate("param-x", 0f)), "f-def", targetCanvas))));
        assertEquals("Default keyform is locked", lockedErr.getMessage());
        assertEquals(0, f.writes);

        // Omitting default keyform succeeds even while default keyform is locked.
        f.writeCanvasBatch(
                before,
                List.of(new WarpKeyformPositions(List.of(new Coordinate("param-x", 1f)), "f-max", targetCanvas)));
        assertEquals(1, f.writes);
        final WarpAuthoringSnapshot after = f.read();
        assertEquals(before.forms().get(1).controlPoints(), after.forms().get(1).controlPoints());
        assertRoundTripWithinTolerance(f.parentInstance, after.forms().get(2).controlPoints(), targetCanvas);
    }

    @Test
    void writesCanvasPositionsDirectlyWhenNoParentDeformerExists() {
        final Fixture f = new Fixture(false, false, false);
        final WarpAuthoringSnapshot before = f.read();
        final List<Point2> targetCanvas =
                List.of(new Point2(10f, 20f), new Point2(30f, 20f), new Point2(10f, 40f), new Point2(30f, 40f));

        f.writeCanvasBatch(
                before,
                List.of(new WarpKeyformPositions(List.of(new Coordinate("param-x", 1f)), "f-max", targetCanvas)));
        assertEquals(1, f.writes);
        assertEquals(targetCanvas, f.read().forms().get(2).controlPoints());
    }

    @Test
    void rejectsExcessiveRoundTripResidualStaleSnapshotAndRollsBackOnSetterFailure() {
        final Fixture badInverse = new Fixture(true, false, false);
        badInverse.parentInstance.corruptForwardResidual = 0.05f;
        final WarpAuthoringSnapshot beforeBad = badInverse.read();
        final List<Point2> targetCanvas =
                List.of(new Point2(150f, 250f), new Point2(350f, 250f), new Point2(150f, 450f), new Point2(350f, 450f));
        final IllegalStateException residualErr = assertThrows(
                IllegalStateException.class,
                () -> badInverse.writeCanvasBatch(
                        beforeBad,
                        List.of(new WarpKeyformPositions(
                                List.of(new Coordinate("param-x", 1f)), "f-max", targetCanvas))));
        assertTrue(residualErr.getMessage().contains("round-trip tolerance"));
        assertEquals(0, badInverse.writes);

        final Fixture stale = new Fixture(true, false, false);
        final WarpAuthoringSnapshot oldSnapshot = stale.read();
        stale.childSource.forms.get(0).positions[0] = 99f;
        assertThrows(
                IllegalStateException.class,
                () -> stale.writeCanvasBatch(
                        oldSnapshot,
                        List.of(new WarpKeyformPositions(
                                List.of(new Coordinate("param-x", 1f)), "f-max", targetCanvas))));
        assertEquals(0, stale.writes);

        final Fixture rollback = new Fixture(true, false, false);
        final WarpAuthoringSnapshot preFail = rollback.read();
        rollback.childSource.forms.get(2).afterSetPositions = () -> {
            throw new IllegalStateException("injected mid-batch failure");
        };
        assertThrows(
                RuntimeException.class,
                () -> rollback.writeCanvasBatch(
                        preFail,
                        List.of(
                                new WarpKeyformPositions(
                                        List.of(new Coordinate("param-x", -1f)), "f-min", targetCanvas),
                                new WarpKeyformPositions(
                                        List.of(new Coordinate("param-x", 1f)), "f-max", targetCanvas))));
        assertEquals(preFail, rollback.read());
    }

    private static void assertRoundTripWithinTolerance(
            final FakeDeformerInstance parentInstance,
            final List<Point2> storedLocal,
            final List<Point2> expectedCanvas) {
        assertEquals(expectedCanvas.size(), storedLocal.size());
        final float[] localArr = new float[storedLocal.size() * 2];
        for (int i = 0; i < storedLocal.size(); i++) {
            localArr[2 * i] = storedLocal.get(i).x();
            localArr[2 * i + 1] = storedLocal.get(i).y();
        }
        final float[] canvasArr = new float[localArr.length];
        parentInstance.transformLocalToCanvas(localArr, canvasArr, storedLocal.size(), 0, 2);
        for (int i = 0; i < expectedCanvas.size(); i++) {
            final double residual = Math.hypot(
                    canvasArr[2 * i] - expectedCanvas.get(i).x(),
                    canvasArr[2 * i + 1] - expectedCanvas.get(i).y());
            assertTrue(residual <= MAX_RESIDUAL, "Residual " + residual + " exceeded " + MAX_RESIDUAL);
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

        FakeId(final String value) {
            this.value = value;
        }

        public String value() {
            return value;
        }
    }

    public static final class FakeParam {
        final float min;
        final float def;
        final float max;

        FakeParam(final float min, final float def, final float max) {
            this.min = min;
            this.def = def;
            this.max = max;
        }

        public float minimum() {
            return min;
        }

        public float defaultValue() {
            return def;
        }

        public float maximum() {
            return max;
        }
    }

    public static final class FakeBinding {
        final FakeGuid paramGuid;
        final FakeId paramId;
        final FakeParam param;
        final List<Float> keys;

        FakeBinding(
                final String guid,
                final String id,
                final float min,
                final float def,
                final float max,
                final List<Float> keys) {
            this.paramGuid = new FakeGuid(guid);
            this.paramId = new FakeId(id);
            this.param = new FakeParam(min, def, max);
            this.keys = new ArrayList<>(keys);
        }

        public List<Float> keys() {
            return keys;
        }

        public FakeGuid parameterGuid() {
            return paramGuid;
        }

        public FakeId parameterId() {
            return paramId;
        }

        public FakeParam parameter() {
            return param;
        }
    }

    public static final class FakeKeyOnParam {
        final FakeBinding binding;
        final float value;

        FakeKeyOnParam(final FakeBinding binding, final float value) {
            this.binding = binding;
            this.value = value;
        }

        public FakeBinding binding() {
            return binding;
        }

        public float value() {
            return value;
        }
    }

    public static final class FakeAccessKey {
        final List<FakeKeyOnParam> coordinates;

        FakeAccessKey(final List<FakeKeyOnParam> coordinates) {
            this.coordinates = coordinates;
        }

        public List<FakeKeyOnParam> coordinates() {
            return coordinates;
        }
    }

    public static final class FakeGridForm {
        final FakeAccessKey key;

        FakeGridForm(final List<FakeKeyOnParam> coordinates) {
            this.key = new FakeAccessKey(coordinates);
        }

        public FakeAccessKey accessKey() {
            return key;
        }
    }

    public static final class FakeGrid {
        final List<FakeBinding> bindings = new ArrayList<>();
        final Map<String, List<FakeGridForm>> rows = new HashMap<>();

        public List<FakeBinding> bindings() {
            return bindings;
        }

        public List<FakeGridForm> formsForGuid(final FakeGuid guid) {
            return rows.getOrDefault(guid.value(), List.of());
        }
    }

    public static final class FakeMorphSet {
        public List<Object> targets() {
            return List.of();
        }
    }

    public static final class FakeStoredForm {
        final FakeGuid guid;
        float[] positions;
        Runnable afterSetPositions = () -> {};

        FakeStoredForm(final String guid, final float[] positions) {
            this.guid = new FakeGuid(guid);
            this.positions = positions.clone();
        }

        public FakeGuid guid() {
            return guid;
        }

        public float[] positions() {
            return positions;
        }

        public void setPositions(final float[] next) {
            this.positions = next.clone();
            afterSetPositions.run();
        }
    }

    public static final class FakeDeformerSource {
        final FakeGuid guid;
        final FakeGrid grid;
        final List<FakeStoredForm> forms;
        final FakeDeformerSource parent;
        boolean locked;

        FakeDeformerSource(
                final String guid,
                final FakeGrid grid,
                final List<FakeStoredForm> forms,
                final FakeDeformerSource parent) {
            this.guid = new FakeGuid(guid);
            this.grid = grid;
            this.forms = forms;
            this.parent = parent;
        }

        public FakeGuid guid() {
            return guid;
        }

        public int row() {
            return 1;
        }

        public int col() {
            return 1;
        }

        public boolean quadTransform() {
            return false;
        }

        public List<FakeStoredForm> keyforms() {
            return forms;
        }

        public FakeGrid keyformGrid() {
            return grid;
        }

        public FakeDeformerSource targetDeformerSource() {
            return parent;
        }

        public boolean locked() {
            return locked;
        }

        public boolean lockedInHierarchy() {
            return false;
        }

        public Object morphTargetSet() {
            return null;
        }
    }

    public static final class FakeDeformerInstance {
        final FakeDeformerSource source;
        // Simulated parent transform: 30-degree rotation + scale 2.0 + translation (100, 200).
        private static final double ANGLE_RAD = Math.toRadians(30.0);
        private static final double COS = Math.cos(ANGLE_RAD);
        private static final double SIN = Math.sin(ANGLE_RAD);
        private static final double SCALE = 2.0;
        private static final double TX = 100.0;
        private static final double TY = 200.0;
        float corruptForwardResidual;

        FakeDeformerInstance(final FakeDeformerSource source) {
            this.source = source;
        }

        public FakeDeformerSource source() {
            return source;
        }

        public void transformLocalToCanvas(
                final float[] in, final float[] out, final int count, final int offset, final int stride) {
            for (int i = 0; i < count; i++) {
                final int idx = offset + i * stride;
                final double lx = in[idx];
                final double ly = in[idx + 1];
                out[idx] = (float) (TX + SCALE * (COS * lx - SIN * ly)) + corruptForwardResidual;
                out[idx + 1] = (float) (TY + SCALE * (SIN * lx + COS * ly));
            }
        }

        public void transformCanvasToLocal(
                final float[] in, final float[] out, final int count, final int offset, final int stride) {
            for (int i = 0; i < count; i++) {
                final int idx = offset + i * stride;
                final double dx = (in[idx] - TX) / SCALE;
                final double dy = (in[idx + 1] - TY) / SCALE;
                out[idx] = (float) (COS * dx + SIN * dy);
                out[idx + 1] = (float) (-SIN * dx + COS * dy);
            }
        }
    }

    public static final class FakeModelSource {
        boolean defaultLocked;

        FakeModelSource(final boolean defaultLocked) {
            this.defaultLocked = defaultLocked;
        }

        public boolean defaultKeyformLocked() {
            return defaultLocked;
        }
    }

    public static final class FakeModel {
        final List<FakeDeformerInstance> deformers;

        FakeModel(final List<FakeDeformerInstance> deformers) {
            this.deformers = deformers;
        }

        public List<FakeDeformerInstance> allDeformers() {
            return deformers;
        }
    }

    private static final class Fixture {
        final FakeModelSource modelSource;
        final FakeDeformerSource grandparentSource;
        final FakeDeformerSource parentSource;
        final FakeDeformerInstance parentInstance;
        final FakeDeformerSource childSource;
        final FakeDeformerInstance childInstance;
        final FakeModel model;
        final VerifiedMemberResolver resolver;
        int writes;

        Fixture(final boolean hasParent, final boolean hasGrandparent, final boolean defaultLocked) {
            this.modelSource = new FakeModelSource(defaultLocked);
            this.grandparentSource =
                    hasGrandparent ? new FakeDeformerSource("grand-src", new FakeGrid(), List.of(), null) : null;
            this.parentSource = hasParent
                    ? new FakeDeformerSource("parent-src", new FakeGrid(), List.of(), grandparentSource)
                    : null;
            this.parentInstance = hasParent ? new FakeDeformerInstance(parentSource) : null;

            final var childGrid = new FakeGrid();
            final var binding = new FakeBinding("param-x", "ParamX", -1f, 0f, 1f, List.of(-1f, 0f, 1f));
            childGrid.bindings.add(binding);
            childGrid.rows.put(
                    "f-min", new ArrayList<>(List.of(new FakeGridForm(List.of(new FakeKeyOnParam(binding, -1f))))));
            childGrid.rows.put(
                    "f-def", new ArrayList<>(List.of(new FakeGridForm(List.of(new FakeKeyOnParam(binding, 0f))))));
            childGrid.rows.put(
                    "f-max", new ArrayList<>(List.of(new FakeGridForm(List.of(new FakeKeyOnParam(binding, 1f))))));

            final List<FakeStoredForm> forms = List.of(
                    new FakeStoredForm("f-min", new float[] {0f, 0f, 1f, 0f, 0f, 1f, 1f, 1f}),
                    new FakeStoredForm("f-def", new float[] {0f, 0f, 1f, 0f, 0f, 1f, 1f, 1f}),
                    new FakeStoredForm("f-max", new float[] {0f, 0f, 1f, 0f, 0f, 1f, 1f, 1f}));
            this.childSource = new FakeDeformerSource("child-src", childGrid, forms, parentSource);
            this.childInstance = new FakeDeformerInstance(childSource);
            this.model = new FakeModel(
                    parentInstance == null ? List.of(childInstance) : List.of(parentInstance, childInstance));
            this.resolver = buildResolver();
        }

        WarpAuthoringSnapshot read() {
            return EditorHostThread.dispatch(
                    "read", () -> new EditorWarpAuthoringReadAccess(resolver).read(WARP_ID, childSource));
        }

        void writeCanvasBatch(final WarpAuthoringSnapshot expected, final List<WarpKeyformPositions> edits) {
            new EditorWarpEvaluationAccess(resolver)
                    .writeOrdinaryCanvasPositions(
                            WARP_ID,
                            () -> new EditorObjectReadCore.DeformerRef(
                                    WARP_ID.value(), childSource, childInstance, EditorObjectReadCore.Kind.WARP),
                            modelSource,
                            model,
                            expected,
                            edits,
                            () -> {},
                            (form, property, label, mutation, applied, compensation, restored) -> {
                                writes++;
                                try {
                                    mutation.run();
                                    if (!applied.getAsBoolean()) {
                                        throw new IllegalStateException("postcondition failed");
                                    }
                                } catch (RuntimeException failure) {
                                    compensation.run();
                                    assertTrue(restored.getAsBoolean());
                                    throw failure;
                                }
                            });
        }

        private static VerifiedMemberResolver buildResolver() {
            final Set<String> capabilities = new HashSet<>(EditorWarpAuthoringSelectorContract.CAPABILITY_IDS);
            capabilities.add(EditorWarpAuthoringSelectorContract.WRITE_CAPABILITY_ID);
            capabilities.add(EditorDefaultKeyformLockReadSelectorContract.CAPABILITY_ID);

            final String m = "cubism.editor-model.";
            final String h = "cubism.editor-history.semantic.";
            final List<StaticSelector> selectors = new ArrayList<>();
            selectors.add(method(m + "deformer-source.guid", FakeDeformerSource.class, "guid"));
            selectors.add(method(m + "guid.value", FakeGuid.class, "value"));
            selectors.add(method(m + "id.value", FakeId.class, "value"));
            selectors.add(method(m + "form-guid.value", FakeGuid.class, "value"));
            selectors.add(method(m + "warp-source.row", FakeDeformerSource.class, "row"));
            selectors.add(method(m + "warp-source.col", FakeDeformerSource.class, "col"));
            selectors.add(method(m + "warp-source.quad-transform", FakeDeformerSource.class, "quadTransform"));
            selectors.add(method(m + "warp-source.keyforms", FakeDeformerSource.class, "keyforms"));
            selectors.add(method(m + "warp-form.positions", FakeStoredForm.class, "positions"));
            selectors.add(method(m + "warp-form.set-positions", FakeStoredForm.class, "setPositions", float[].class));
            selectors.add(method(m + "parameter-controllable.keyform-grid", FakeDeformerSource.class, "keyformGrid"));
            selectors.add(method(m + "keyform-grid.bindings", FakeGrid.class, "bindings"));
            selectors.add(method(m + "keyform-binding.keys", FakeBinding.class, "keys"));
            selectors.add(method(m + "keyform-binding.parameter-guid", FakeBinding.class, "parameterGuid"));
            selectors.add(method(m + "keyform-binding.parameter-id", FakeBinding.class, "parameterId"));
            selectors.add(method(m + "parameter-source.minimum", FakeParam.class, "minimum"));
            selectors.add(method(m + "parameter-source.default", FakeParam.class, "defaultValue"));
            selectors.add(method(m + "parameter-source.maximum", FakeParam.class, "maximum"));
            selectors.add(method(h + "keyform-binding.parameter", FakeBinding.class, "parameter"));
            selectors.add(method(h + "form.guid", FakeStoredForm.class, "guid"));
            selectors.add(method(h + "keyform-grid.forms-for-guid", FakeGrid.class, "formsForGuid", FakeGuid.class));
            selectors.add(method(h + "keyform-on-grid.access-key", FakeGridForm.class, "accessKey"));
            selectors.add(method(h + "keyform-access-key.coordinates", FakeAccessKey.class, "coordinates"));
            selectors.add(method(h + "key-on-parameter.binding", FakeKeyOnParam.class, "binding"));
            selectors.add(method(h + "key-on-parameter.value", FakeKeyOnParam.class, "value"));
            selectors.add(
                    method(m + "parameter-controllable.morph-target-set", FakeDeformerSource.class, "morphTargetSet"));
            selectors.add(method(m + "morph-target-set.morph-targets", FakeMorphSet.class, "targets"));
            selectors.add(method(
                    m + "parameter-controllable-source.target-deformer-source",
                    FakeDeformerSource.class,
                    "targetDeformerSource"));
            selectors.add(method(m + "parameter-controllable-source.locked", FakeDeformerSource.class, "locked"));
            selectors.add(method(
                    m + "parameter-controllable-source.locked-in-hierarchy",
                    FakeDeformerSource.class,
                    "lockedInHierarchy"));
            selectors.add(method(m + "model.all-deformers", FakeModel.class, "allDeformers"));
            selectors.add(method(m + "deformer.source", FakeDeformerInstance.class, "source"));
            selectors.add(method(
                    m + "deformer.transform-canvas-to-local",
                    FakeDeformerInstance.class,
                    "transformCanvasToLocal",
                    float[].class,
                    float[].class,
                    int.class,
                    int.class,
                    int.class));
            selectors.add(method(
                    m + "deformer.transform-local-to-canvas",
                    FakeDeformerInstance.class,
                    "transformLocalToCanvas",
                    float[].class,
                    float[].class,
                    int.class,
                    int.class,
                    int.class));
            selectors.add(
                    method(m + "model-source.default-keyform-locked", FakeModelSource.class, "defaultKeyformLocked"));
            for (final String alias : EditorWarpAuthoringSelectorContract.WRITE_ALIASES) {
                if (!alias.equals(m + "warp-form.set-positions")) {
                    selectors.add(StaticSelector.classSelector(
                            alias, FakeDeformerSource.class.getName().replace('.', '/')));
                }
            }
            return TestVerifiedResolvers.create(
                    "5.3.04",
                    EditorWarpAuthoringSelectorContract.ADAPTER_SLICE_ID,
                    capabilities,
                    selectors,
                    FakeDeformerSource.class.getClassLoader());
        }
    }
}
