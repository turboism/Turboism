package dev.turboism.adapter.cubism.temporarydeform;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.core.reflect.HostClassCache;
import dev.turboism.core.reflect.HostHandleBinder;
import dev.turboism.mapping.verification.ReviewedResourceTable;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.id.ModelObjectId;
import dev.turboism.sdk.cubism.model.Point2;
import dev.turboism.sdk.cubism.temporarydeform.TemporaryDeformContext;
import java.lang.invoke.MethodHandle;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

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

    @Test
    void rotationDeformerFallbackOriginAndMissingOptionalHostMethodsResolveOnce() throws Exception {
        final MinimalSource source = new MinimalSource("Rot_Fallback");
        final FallbackOriginRotationForm form = new FallbackOriginRotationForm(4.0F, 6.0F, 10.0F, 1.0F);
        final FallbackRotationDeformer deformer = new FallbackRotationDeformer(source, form);
        final ModelWithoutUpdate model = new ModelWithoutUpdate();

        final NativeRotationDeformerTargetAdapter adapter = new NativeRotationDeformerTargetAdapter(
                deformer, model, 1, NativeTemporaryDeformMultiTargetTest.class.getClassLoader());

        assertEquals(new Point2(4.0F, 6.0F), adapter.origin());
        adapter.snapshotStrokeBaseline();
        adapter.applyTransformDelta(new Point2(2.0F, -1.0F), 5.0F, 2.0F);
        assertEquals(new Point2(6.0F, 5.0F), adapter.origin());
        assertEquals(15.0F, adapter.angleDegrees(), 1e-5F);
        assertEquals(2.0F, adapter.scale(), 1e-5F);

        // Subsequent drag frames reuse cached Optional.empty() for missing setOriginX/update/setUpdatedFlag.
        adapter.applyTransformDelta(new Point2(-3.0F, 4.0F), -2.0F, 0.5F);
        assertEquals(new Point2(1.0F, 10.0F), adapter.origin());
        assertEquals(8.0F, adapter.angleDegrees(), 1e-5F);
        assertEquals(0.5F, adapter.scale(), 1e-5F);
        assertTrue(HostHandleBinder.optionalMethod(form.getClass(), "setOriginX", float.class)
                .isEmpty());
        assertTrue(HostHandleBinder.optionalMethod(model.getClass(), "update").isEmpty());
        assertTrue(HostHandleBinder.optionalMethod(source.getClass(), "setUpdatedFlag")
                .isEmpty());
    }

    @Test
    void artMeshApplyVertexDeltasCachesGVector2AndMissingOptionalMethodsAcrossFrames() throws Exception {
        final CountingGVectorLoader loader = new CountingGVectorLoader();
        final Class<?> vecClass = loader.loadClass("com.live2d.graphics3d.type.GVector2");
        final Class<?> refClass = loader.loadClass("fixture.StubArtMeshPointRef");
        final MethodHandle refCtor = HostHandleBinder.constructor(refClass, float.class, float.class);
        final Object ref0 = HostHandleBinder.invokeFloat2(refCtor, 1.0F, 2.0F);
        final Object ref1 = HostHandleBinder.invokeFloat2(refCtor, 3.0F, 4.0F);

        final MinimalSource source = new MinimalSource("ArtMesh_Cached");
        final GenericArtMesh mesh = new GenericArtMesh(source, List.of(ref0, ref1));
        final ModelWithoutUpdate model = new ModelWithoutUpdate();

        final NativeArtMeshTargetAdapter adapter = new NativeArtMeshTargetAdapter(mesh, model, 2, loader);
        assertEquals(List.of(new Point2(1.0F, 2.0F), new Point2(3.0F, 4.0F)), adapter.vertices());

        adapter.snapshotStrokeBaseline();
        adapter.applyVertexDeltas(Map.of(0, new Point2(2.0F, -1.0F), 1, new Point2(0.5F, 1.5F)));
        assertEquals(List.of(new Point2(3.0F, 1.0F), new Point2(3.5F, 5.5F)), adapter.vertices());

        // Second drag frame must not re-query the class loader for GVector2.
        final int gvecLookupsAfterFirstFrame = loader.gvecFindCalls.get();
        adapter.applyVertexDeltas(Map.of(0, new Point2(-1.0F, 3.0F)));
        assertEquals(List.of(new Point2(0.0F, 5.0F), new Point2(3.5F, 5.5F)), adapter.vertices());
        assertEquals(gvecLookupsAfterFirstFrame, loader.gvecFindCalls.get());
        assertTrue(HostHandleBinder.optionalMethod(model.getClass(), "update").isEmpty());
        assertTrue(HostHandleBinder.optionalMethod(source.getClass(), "setUpdatedFlag")
                .isEmpty());
    }

    @Test
    void coordinatorRepaintCanvasNegativeCachesMissingActionBaseClassAcrossFrames() throws Exception {
        final CountingMissingClassLoader loader = new CountingMissingClassLoader();
        final TemporaryDeformCoordinator coordinator = new TemporaryDeformCoordinator();
        final MethodHandle setHostClasses =
                HostHandleBinder.declaredFieldSetter(TemporaryDeformCoordinator.class, "hostClasses");
        HostHandleBinder.invoke2(setHostClasses, coordinator, new HostClassCache(loader));
        final MethodHandle repaintCanvas = HostHandleBinder.declaredMethod(
                TemporaryDeformCoordinator.class, "repaintCanvas", Object.class, Object.class);

        final FakeCompletePack pack = new FakeCompletePack();
        final FakeModelingView view = new FakeModelingView(pack);
        final Object dummyContext = new Object();

        HostHandleBinder.invoke3(repaintCanvas, coordinator, view, dummyContext);
        HostHandleBinder.invoke3(repaintCanvas, coordinator, view, dummyContext);
        HostHandleBinder.invoke3(repaintCanvas, coordinator, view, dummyContext);

        assertEquals(3, pack.updateProjectCalls.get());
        assertEquals(1, loader.findCalls.get(), "Missing ACTION_BASE_CLASS must be negative-cached after first frame");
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

    public static final class MinimalSource {
        private final String id;

        MinimalSource(final String id) {
            this.id = id;
        }

        public String getId() {
            return id;
        }
    }

    public static final class ModelWithoutUpdate {}

    public static final class MutableVec2 {
        private float x;
        private float y;

        MutableVec2(final float x, final float y) {
            this.x = x;
            this.y = y;
        }

        public float getX() {
            return x;
        }

        public float getY() {
            return y;
        }

        public void setX(final float value) {
            this.x = value;
        }

        public void setY(final float value) {
            this.y = value;
        }
    }

    public static final class FallbackOriginRotationForm {
        private final MutableVec2 origin;
        private float angle;
        private float scale;

        FallbackOriginRotationForm(final float x, final float y, final float angle, final float scale) {
            this.origin = new MutableVec2(x, y);
            this.angle = angle;
            this.scale = scale;
        }

        public MutableVec2 getOrigin() {
            return origin;
        }

        public float getAngle() {
            return angle;
        }

        public void setAngle(final float value) {
            this.angle = value;
        }

        public float getScale() {
            return scale;
        }

        public void setScale(final float value) {
            this.scale = value;
        }
    }

    public static final class FallbackRotationDeformer {
        private final MinimalSource source;
        private final FallbackOriginRotationForm form;

        FallbackRotationDeformer(final MinimalSource source, final FallbackOriginRotationForm form) {
            this.source = source;
            this.form = form;
        }

        public MinimalSource getSource() {
            return source;
        }

        public FallbackOriginRotationForm getInterpolatedForm() {
            return form;
        }
    }

    public static final class GenericArtMesh {
        private final MinimalSource source;
        private final List<Object> refs;

        GenericArtMesh(final MinimalSource source, final List<Object> refs) {
            this.source = source;
            this.refs = refs;
        }

        public MinimalSource getSource() {
            return source;
        }

        public List<Object> getAllPointRefEx() {
            return refs;
        }
    }

    public static final class FakeCompletePack {
        final AtomicInteger updateProjectCalls = new AtomicInteger();

        public void updateProject() {
            updateProjectCalls.incrementAndGet();
        }
    }

    public static final class FakeModelingView {
        private final FakeCompletePack pack;

        FakeModelingView(final FakeCompletePack pack) {
            this.pack = pack;
        }

        public FakeCompletePack getCompletePack() {
            return pack;
        }
    }

    private static final class CountingMissingClassLoader extends ClassLoader {
        final AtomicInteger findCalls = new AtomicInteger();

        CountingMissingClassLoader() {
            super(NativeTemporaryDeformMultiTargetTest.class.getClassLoader());
        }

        @Override
        protected Class<?> findClass(final String name) throws ClassNotFoundException {
            findCalls.incrementAndGet();
            throw new ClassNotFoundException(name);
        }
    }

    private static final class CountingGVectorLoader extends ClassLoader {
        final AtomicInteger gvecFindCalls = new AtomicInteger();
        private final byte[] gvecBytes = emitGVector2();
        private final byte[] refBytes = emitStubPointRef(
                ReviewedResourceTable.hostSymbol("canvasPosMethod"),
                ReviewedResourceTable.hostSymbol("moveCanvasMethod"));

        CountingGVectorLoader() {
            super(NativeTemporaryDeformMultiTargetTest.class.getClassLoader());
        }

        @Override
        protected Class<?> findClass(final String name) throws ClassNotFoundException {
            if ("com.live2d.graphics3d.type.GVector2".equals(name)) {
                gvecFindCalls.incrementAndGet();
                return defineClass(name, gvecBytes, 0, gvecBytes.length);
            }
            if ("fixture.StubArtMeshPointRef".equals(name)) {
                return defineClass(name, refBytes, 0, refBytes.length);
            }
            throw new ClassNotFoundException(name);
        }

        private static byte[] emitGVector2() {
            final ClassWriter w = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
            w.visit(
                    Opcodes.V17,
                    Opcodes.ACC_PUBLIC,
                    "com/live2d/graphics3d/type/GVector2",
                    null,
                    "java/lang/Object",
                    null);
            w.visitField(Opcodes.ACC_PRIVATE, "x", "F", null, null).visitEnd();
            w.visitField(Opcodes.ACC_PRIVATE, "y", "F", null, null).visitEnd();
            final MethodVisitor ctor = w.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "(FF)V", null, null);
            ctor.visitCode();
            ctor.visitVarInsn(Opcodes.ALOAD, 0);
            ctor.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
            ctor.visitVarInsn(Opcodes.ALOAD, 0);
            ctor.visitVarInsn(Opcodes.FLOAD, 1);
            ctor.visitFieldInsn(Opcodes.PUTFIELD, "com/live2d/graphics3d/type/GVector2", "x", "F");
            ctor.visitVarInsn(Opcodes.ALOAD, 0);
            ctor.visitVarInsn(Opcodes.FLOAD, 2);
            ctor.visitFieldInsn(Opcodes.PUTFIELD, "com/live2d/graphics3d/type/GVector2", "y", "F");
            ctor.visitInsn(Opcodes.RETURN);
            ctor.visitMaxs(0, 0);
            ctor.visitEnd();
            for (final String[] getter : new String[][] {{"getX", "x"}, {"getY", "y"}}) {
                final MethodVisitor mv = w.visitMethod(Opcodes.ACC_PUBLIC, getter[0], "()F", null, null);
                mv.visitCode();
                mv.visitVarInsn(Opcodes.ALOAD, 0);
                mv.visitFieldInsn(Opcodes.GETFIELD, "com/live2d/graphics3d/type/GVector2", getter[1], "F");
                mv.visitInsn(Opcodes.FRETURN);
                mv.visitMaxs(0, 0);
                mv.visitEnd();
            }
            w.visitEnd();
            return w.toByteArray();
        }

        private static byte[] emitStubPointRef(final String canvasPosMethod, final String moveCanvasMethod) {
            final ClassWriter w = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
            w.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, "fixture/StubArtMeshPointRef", null, "java/lang/Object", null);
            w.visitField(Opcodes.ACC_PRIVATE, "pos", "Lcom/live2d/graphics3d/type/GVector2;", null, null)
                    .visitEnd();
            final MethodVisitor ctor = w.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "(FF)V", null, null);
            ctor.visitCode();
            ctor.visitVarInsn(Opcodes.ALOAD, 0);
            ctor.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
            ctor.visitVarInsn(Opcodes.ALOAD, 0);
            ctor.visitTypeInsn(Opcodes.NEW, "com/live2d/graphics3d/type/GVector2");
            ctor.visitInsn(Opcodes.DUP);
            ctor.visitVarInsn(Opcodes.FLOAD, 1);
            ctor.visitVarInsn(Opcodes.FLOAD, 2);
            ctor.visitMethodInsn(
                    Opcodes.INVOKESPECIAL, "com/live2d/graphics3d/type/GVector2", "<init>", "(FF)V", false);
            ctor.visitFieldInsn(
                    Opcodes.PUTFIELD, "fixture/StubArtMeshPointRef", "pos", "Lcom/live2d/graphics3d/type/GVector2;");
            ctor.visitInsn(Opcodes.RETURN);
            ctor.visitMaxs(0, 0);
            ctor.visitEnd();

            final MethodVisitor getPos = w.visitMethod(
                    Opcodes.ACC_PUBLIC, canvasPosMethod, "()Lcom/live2d/graphics3d/type/GVector2;", null, null);
            getPos.visitCode();
            getPos.visitVarInsn(Opcodes.ALOAD, 0);
            getPos.visitFieldInsn(
                    Opcodes.GETFIELD, "fixture/StubArtMeshPointRef", "pos", "Lcom/live2d/graphics3d/type/GVector2;");
            getPos.visitInsn(Opcodes.ARETURN);
            getPos.visitMaxs(0, 0);
            getPos.visitEnd();

            final MethodVisitor move = w.visitMethod(
                    Opcodes.ACC_PUBLIC, moveCanvasMethod, "(Lcom/live2d/graphics3d/type/GVector2;F)V", null, null);
            move.visitCode();
            move.visitVarInsn(Opcodes.ALOAD, 0);
            move.visitVarInsn(Opcodes.ALOAD, 1);
            move.visitFieldInsn(
                    Opcodes.PUTFIELD, "fixture/StubArtMeshPointRef", "pos", "Lcom/live2d/graphics3d/type/GVector2;");
            move.visitInsn(Opcodes.RETURN);
            move.visitMaxs(0, 0);
            move.visitEnd();

            w.visitEnd();
            return w.toByteArray();
        }
    }
}
