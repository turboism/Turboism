package dev.turboism.adapter.cubism.temporarydeform;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.id.ModelObjectId;
import dev.turboism.sdk.cubism.model.Point2;
import dev.turboism.sdk.cubism.temporarydeform.TemporaryDeformContext;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

class NativeTemporaryDeformMultiTargetTest {

    @Test
    void rotationDeformerTargetReadsAndAppliesDeltasRelativeToStrokeBaseline() throws Exception {
        final FakeSource source = new FakeSource("Rot_Head");
        final FakeRotationForm form = new FakeRotationForm(10.0F, 20.0F, 15.0F, 2.0F);
        final FakeRotationDeformer deformer = new FakeRotationDeformer(source, form);
        final FakeModel model = new FakeModel();

        final NativeRotationDeformerTargetAdapter adapter = new NativeRotationDeformerTargetAdapter(
                deformer, model, 2, NativeTemporaryDeformMultiTargetTest.class.getClassLoader());

        assertEquals(new DeformerId("Rot_Head"), adapter.id());
        assertEquals(new ModelObjectId("Rot_Head"), adapter.targetId());
        assertEquals(TemporaryDeformContext.TargetKind.ROTATION_DEFORMER, adapter.kind());
        assertEquals(2, adapter.editLevel());
        assertEquals(new Point2(10.0F, 20.0F), adapter.origin());
        assertEquals(15.0F, adapter.angleDegrees(), 1e-5F);
        assertEquals(2.0F, adapter.scale(), 1e-5F);

        adapter.snapshotStrokeBaseline();
        adapter.applyTransformDelta(new Point2(5.0F, -3.0F), 30.0F, 1.5F);
        assertEquals(new Point2(15.0F, 17.0F), adapter.origin());
        assertEquals(45.0F, adapter.angleDegrees(), 1e-5F);
        assertEquals(3.0F, adapter.scale(), 1e-5F);
        assertEquals(1, model.updates.get());
        assertEquals(1, source.updatedFlags.get());

        // Second delta in same stroke is relative to the snapshotted baseline, not cumulative.
        adapter.applyTransformDelta(new Point2(-2.0F, 4.0F), -5.0F, 0.5F);
        assertEquals(new Point2(8.0F, 24.0F), adapter.origin());
        assertEquals(10.0F, adapter.angleDegrees(), 1e-5F);
        assertEquals(1.0F, adapter.scale(), 1e-5F);

        adapter.clearStrokeBaseline();

        assertThrows(
                IllegalArgumentException.class, () -> adapter.applyTransformDelta(new Point2(Float.NaN, 0F), 0F, 1F));
        assertThrows(
                IllegalArgumentException.class,
                () -> adapter.applyTransformDelta(new Point2(0F, 0F), Float.POSITIVE_INFINITY, 1F));
        assertThrows(IllegalArgumentException.class, () -> adapter.applyTransformDelta(new Point2(0F, 0F), 0F, 0.0F));
        assertThrows(IllegalArgumentException.class, () -> adapter.applyTransformDelta(new Point2(0F, 0F), 0F, -1.0F));
    }

    @Test
    void artMeshTargetReadsVerticesAndHandlesEmptyDeltaNoOp() throws Exception {
        final FakeSource source = new FakeSource("ArtMesh_Eye");
        final List<FakePointRef> refs = List.of(new FakePointRef(1.0F, 2.0F), new FakePointRef(3.5F, -4.5F));
        final FakeArtMesh mesh = new FakeArtMesh(source, refs);
        final FakeModel model = new FakeModel();

        final NativeArtMeshTargetAdapter adapter = new NativeArtMeshTargetAdapter(
                mesh, model, 3, NativeTemporaryDeformMultiTargetTest.class.getClassLoader());

        assertEquals(new ArtMeshId("ArtMesh_Eye"), adapter.id());
        assertEquals(new ModelObjectId("ArtMesh_Eye"), adapter.targetId());
        assertEquals(TemporaryDeformContext.TargetKind.ART_MESH, adapter.kind());
        assertEquals(3, adapter.editLevel());
        assertEquals(List.of(new Point2(1.0F, 2.0F), new Point2(3.5F, -4.5F)), adapter.vertices());

        adapter.snapshotStrokeBaseline();
        adapter.applyVertexDeltas(Map.of());
        assertEquals(0, model.updates.get());
        adapter.clearStrokeBaseline();
    }

    @Test
    void defaultSelectedTargetsFailsClosedAndWarpTargetImplementsDeformTarget() {
        final TemporaryDeformContext.WarpDeformerTarget warp = new FakeWarpTarget();
        final TemporaryDeformContext context = new TemporaryDeformContext() {
            @Override
            public List<WarpDeformerTarget> selectedWarpDeformers() {
                return List.of(warp);
            }

            @Override
            public void refreshToolDetails() {}

            @Override
            public void requestRepaint() {}

            @Override
            public void unbind() {}
        };

        assertThrows(UnsupportedOperationException.class, context::selectedTargets);
        assertTrue(warp instanceof TemporaryDeformContext.DeformTarget);
        assertEquals(TemporaryDeformContext.TargetKind.WARP_DEFORMER, warp.kind());
        assertEquals(new ModelObjectId("Warp_1"), warp.targetId());
    }

    public static final class FakeSource {
        private final String id;
        final AtomicInteger updatedFlags = new AtomicInteger();

        FakeSource(final String id) {
            this.id = id;
        }

        public String getId() {
            return id;
        }

        public void setUpdatedFlag() {
            updatedFlags.incrementAndGet();
        }
    }

    public static final class FakeModel {
        final AtomicInteger updates = new AtomicInteger();

        public void update() {
            updates.incrementAndGet();
        }
    }

    public static final class FakeRotationForm {
        private float originX;
        private float originY;
        private float angle;
        private float scale;

        FakeRotationForm(final float originX, final float originY, final float angle, final float scale) {
            this.originX = originX;
            this.originY = originY;
            this.angle = angle;
            this.scale = scale;
        }

        public float getOriginX() {
            return originX;
        }

        public float getOriginY() {
            return originY;
        }

        public void setOriginX(final float value) {
            originX = value;
        }

        public void setOriginY(final float value) {
            originY = value;
        }

        public float getAngle() {
            return angle;
        }

        public void setAngle(final float value) {
            angle = value;
        }

        public float getScale() {
            return scale;
        }

        public void setScale(final float value) {
            scale = value;
        }
    }

    public static final class FakeRotationDeformer {
        private final FakeSource source;
        private final FakeRotationForm form;

        FakeRotationDeformer(final FakeSource source, final FakeRotationForm form) {
            this.source = source;
            this.form = form;
        }

        public FakeSource getSource() {
            return source;
        }

        public FakeRotationForm getCurrentKeyform() {
            return form;
        }
    }

    public static final class FakeVec2 {
        private final float x;
        private final float y;

        FakeVec2(final float x, final float y) {
            this.x = x;
            this.y = y;
        }

        public float getX() {
            return x;
        }

        public float getY() {
            return y;
        }
    }

    public static final class FakePointRef {
        private final FakeVec2 pos;

        FakePointRef(final float x, final float y) {
            this.pos = new FakeVec2(x, y);
        }

        public FakeVec2 e() {
            return pos;
        }
    }

    public static final class FakeArtMesh {
        private final FakeSource source;
        private final List<FakePointRef> refs;

        FakeArtMesh(final FakeSource source, final List<FakePointRef> refs) {
            this.source = source;
            this.refs = refs;
        }

        public FakeSource getSource() {
            return source;
        }

        public List<FakePointRef> getAllPointRefEx() {
            return refs;
        }
    }

    private static final class FakeWarpTarget implements TemporaryDeformContext.WarpDeformerTarget {
        @Override
        public DeformerId id() {
            return new DeformerId("Warp_1");
        }

        @Override
        public int editLevel() {
            return 2;
        }

        @Override
        public TemporaryDeformContext.GridLayer conversionGrid() {
            return new TemporaryDeformContext.GridLayer(1, 1, List.of(new Point2(0F, 0F)));
        }

        @Override
        public Optional<TemporaryDeformContext.GridLayer> bezierGrid() {
            return Optional.empty();
        }

        @Override
        public void applyConversionDeltas(final Map<Integer, Point2> deltaByPointIndex) {}

        @Override
        public void applyBezierDeltas(final Map<Integer, Point2> deltaByAnchorIndex) {}
    }
}
