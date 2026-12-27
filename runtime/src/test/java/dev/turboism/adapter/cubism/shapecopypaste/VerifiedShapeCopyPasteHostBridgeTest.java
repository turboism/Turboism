package dev.turboism.adapter.cubism.shapecopypaste;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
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
import dev.turboism.sdk.cubism.shapecopypaste.ShapeCopyPasteService.Status;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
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
        host.objects.put("meshA", new FakeArtMesh(List.of("v1", "v2", "v3", "v4"), new float[] {1f, 0.5f, 0.25f}));
        host.objects.put("meshB", new FakeArtMesh(List.of("v1", "v2"), new float[] {1f}));
        final VerifiedShapeCopyPasteService service = host.service("5.3.05");

        final ShapeCopySnapshot snapshot = service.copyShapes(List.of("meshA"));

        assertEquals(1, snapshot.entries().size());
        assertEquals(4, snapshot.entries().get(0).vertexCount());
        assertEquals(3, snapshot.entries().get(0).pointWeightCount());

        final ShapeCopyPasteResult mismatched = service.blendPaste(
                new ShapeBlendPasteRequest(snapshot.sessionId(), List.of("meshB"), 0.5f, false));
        assertEquals(Status.TYPE_MISMATCH, mismatched.status());
        assertEquals(0, host.undoGroupCount);
    }

    @Test
    void constraintPasteFailsClosedWhenSourceConstraintsIsNullBeforeClearingTarget() {
        final FakeHost host = new FakeHost();
        final FakeArtMesh src = new FakeArtMesh(List.of("v1"), new float[] {1f});
        final FakeArtMesh dst = new FakeArtMesh(List.of("v1"), new float[] {1f});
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
        final FakeArtMesh src = new FakeArtMesh(List.of("v1"), new float[] {1f});
        final FakeArtMesh dst = new FakeArtMesh(List.of("v1"), new float[] {1f});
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
    void constraintPasteThrowsAndRollsBackWhenTryAddReturnsFalse() {
        final FakeHost host = new FakeHost();
        final FakeArtMesh src = new FakeArtMesh(List.of("v1"), new float[] {1f});
        final FakeArtMesh dst = new FakeArtMesh(List.of("v1"), new float[] {1f});
        final FakeConstraintSet srcSet = new FakeConstraintSet(List.of(new FakeConstraint("c1")));
        final FakeConstraintSet dstSet = new FakeConstraintSet(new ArrayList<>(List.of(new FakeConstraint("old"))));
        dstSet.rejectAdd = true;
        host.objects.put("src", src);
        host.objects.put("dst", dst);
        host.constraintSets.put(src, srcSet);
        host.constraintSets.put(dst, dstSet);
        final VerifiedShapeCopyPasteService service = host.service("5.3.05");

        assertThrows(
                IllegalStateException.class,
                () -> service.constraintPaste(new ShapeConstraintPasteRequest("src", List.of("dst"), true)));
        assertTrue(host.rolledBack);
    }

    @Test
    void constraintPasteSucceedsWhenTryAddReturnsTrue() {
        final FakeHost host = new FakeHost();
        final FakeArtMesh src = new FakeArtMesh(List.of("v1"), new float[] {1f});
        final FakeArtMesh dst = new FakeArtMesh(List.of("v1"), new float[] {1f});
        final FakeConstraintSet srcSet = new FakeConstraintSet(List.of(new FakeConstraint("c1")));
        final FakeConstraintSet dstSet = new FakeConstraintSet(new ArrayList<>());
        host.objects.put("src", src);
        host.objects.put("dst", dst);
        host.constraintSets.put(src, srcSet);
        host.constraintSets.put(dst, dstSet);
        final VerifiedShapeCopyPasteService service = host.service("5.3.05");

        final ShapeCopyPasteResult result =
                service.constraintPaste(new ShapeConstraintPasteRequest("src", List.of("dst"), true));

        assertEquals(Status.EXECUTED, result.status());
        assertEquals(List.of("dst"), result.affectedObjectIds());
        assertEquals(1, dstSet.clearCount);
        assertEquals(1, dstSet.addedCount);
        assertFalse(host.rolledBack);
    }

    static final class FakeHost {
        final Map<String, Object> objects = new LinkedHashMap<>();
        final Map<Object, Object> constraintSets = new LinkedHashMap<>();
        int undoGroupCount;
        boolean rolledBack;

        FakeHost() {
            FakeCopyUtil.instance = new FakeCopyUtil();
        }

        VerifiedShapeCopyPasteHostBridge bridge(final String cubismVersion) {
            return new VerifiedShapeCopyPasteHostBridge(resolver(cubismVersion), modelingSession(cubismVersion));
        }

        VerifiedShapeCopyPasteService service(final String cubismVersion) {
            return new VerifiedShapeCopyPasteService(bridge(cubismVersion), DIRECT_RUNNER);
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
                public void runInUndoGroup(final String undoLabel, final Function<Object, Void> body) {
                    undoGroupCount++;
                    try {
                        body.apply(new Object());
                    } catch (RuntimeException failure) {
                        rolledBack = true;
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

        private VerifiedMemberResolver resolver(final String cubismVersion) {
            final String util = internal(FakeCopyUtil.class);
            final String controllable = internal(FakeControllable.class);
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
            final List<StaticSelector> selectors = List.of(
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
                            VerifiedShapeCopyPasteHostBridge.ALIAS_TYPE_ROTATION_DEFORMER, rotation),
                    StaticSelector.method(
                            VerifiedShapeCopyPasteHostBridge.ALIAS_V52_APPLY_MAP,
                            util,
                            "applyMap",
                            "(Ljava/util/Map;Ljava/lang/Object;ZFLjava/lang/Object;)V",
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
                            VerifiedShapeCopyPasteHostBridge.ALIAS_V53_CONSTRAINT_CLEAR, cset, "clear", "()V", PUBLIC),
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
                            "(Ljava/lang/String;)Ljava/lang/Object;",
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
                            PUBLIC));
            return TestVerifiedResolvers.create(
                    cubismVersion,
                    ShapeCopyPasteVerificationManifest.ADAPTER_SLICE_ID_V5_3,
                    Set.of("cubism.shape.copy-paste"),
                    selectors,
                    FakeHost.class.getClassLoader());
        }

        private static String internal(final Class<?> type) {
            return type.getName().replace('.', '/');
        }
    }

    public static class FakeControllable {
        final FakeForm form;
        final float[] weights;

        FakeControllable(final List<String> points, final float[] weights) {
            this.form = new FakeForm(points);
            this.weights = weights;
        }

        public FakeForm getCalculatedForm() {
            return form;
        }
    }

    public static final class FakeArtMesh extends FakeControllable {
        FakeArtMesh(final List<String> points, final float[] weights) {
            super(points, weights);
        }
    }

    public static final class FakeArtPath extends FakeControllable {
        FakeArtPath(final List<String> points, final float[] weights) {
            super(points, weights);
        }
    }

    public static final class FakeWarpDeformer extends FakeControllable {
        FakeWarpDeformer(final List<String> points, final float[] weights) {
            super(points, weights);
        }
    }

    public static final class FakeRotationDeformer extends FakeControllable {
        FakeRotationDeformer(final List<String> points, final float[] weights) {
            super(points, weights);
        }
    }

    public static final class FakePart extends FakeControllable {
        FakePart(final List<String> points, final float[] weights) {
            super(points, weights);
        }
    }

    public static final class FakeAlias extends FakeControllable {
        FakeAlias(final List<String> points, final float[] weights) {
            super(points, weights);
        }
    }

    public static final class FakeForm {
        private final List<String> points;

        FakeForm(final List<String> points) {
            this.points = points;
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

        public FakeCopyData copyOne(final FakeControllable target) {
            return new FakeCopyData(target.weights);
        }

        public void applyMap(
                final Map<?, ?> map,
                final Object undoGroup,
                final boolean overwrite,
                final float weight,
                final Object extra) {}
    }

    public static final class FakeConstraintSet {
        final List<FakeConstraint> constraints;
        int clearCount;
        int addedCount;
        boolean rejectAdd;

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

        public boolean tryAdd(
                final Object morphParam,
                final Object constraintParam,
                final float constraintValue,
                final float blendWeight) {
            if (rejectAdd) {
                return false;
            }
            addedCount++;
            return true;
        }

        public Object createUndo(final String label) {
            return new Object();
        }
    }

    public static final class FakeConstraint {
        private final String name;

        FakeConstraint(final String name) {
            this.name = name;
        }

        public Object morphParam() {
            return "morph:" + name;
        }

        public Object constraintParam() {
            return "constraint:" + name;
        }

        public float constraintValue() {
            return 1.0f;
        }

        public float blendWeight() {
            return 0.5f;
        }
    }
}
