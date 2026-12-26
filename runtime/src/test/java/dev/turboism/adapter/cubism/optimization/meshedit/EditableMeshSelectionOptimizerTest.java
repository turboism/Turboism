package dev.turboism.adapter.cubism.optimization.meshedit;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.optimization.OptimizationMeshHostNames;
import java.lang.management.ManagementFactory;
import java.lang.reflect.Constructor;
import java.util.Iterator;
import java.util.NoSuchElementException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/** Unit tests for {@link EditableMeshSelectionOptimizer}. */
final class EditableMeshSelectionOptimizerTest {

    private static final float FLOAT_TOL = 1.0e-6f;
    private static final int CHANNELS_RGBA = 4;

    private static final String IPOINT_REF_INTERNAL = "com/live2d/doc/selection/IPointRef";
    private static final String MESH_POINT_REF_INTERNAL = "com/live2d/cubism/doc/model/drawable/artMesh/MeshPointRef";
    private static final String POINT_SELECTOR_INTERNAL = "com/live2d/doc/selection/PointSelector";
    private static final String ARTMESH_SELECTION_INTERNAL =
            "com/live2d/cubism/doc/model/drawable/artMesh/ArtMeshSelection";

    @AfterEach
    void tearDown() {
        EditableMeshSelectionOptimizer.resetScratchForTest();
    }

    @Test
    void preservesFirstHitPrecedenceFiltersNonMeshRefsAndIgnoresOutOfBounds() throws Exception {
        final SyntheticSelectionHost host =
                new SyntheticSelectionHost(getClass().getClassLoader());
        final Object ref1First = host.newMeshPointRef(1, 0.75f);
        final Object ref1Dup = host.newMeshPointRef(1, 0.10f);
        final Object refNeg = host.newMeshPointRef(-1, 1.0f);
        final Object refOob = host.newMeshPointRef(4, 1.0f);
        final Object ref3 = host.newMeshPointRef(3, 0.25f);
        final Object nonMeshRef = "not-a-mesh-point-ref";

        final Object selector =
                host.newPointSelector(new Object[] {nonMeshRef, null, refNeg, ref1First, ref1Dup, refOob, ref3}, false);
        final Object artMeshSelection = host.newArtMeshSelection(selector);

        final float[] outColors = new float[4 * CHANNELS_RGBA];
        assertTrue(EditableMeshSelectionOptimizer.fillSoftSelectionColors(
                artMeshSelection, 4, 0.8f, 1.0f, 0.5f, 0.25f, outColors));

        // v0 = unselected (0), v1 = first hit (0.75 * 0.8 = 0.6), v2 = unselected (0), v3 = (0.25 * 0.8 = 0.2)
        assertArrayEquals(
                new float[] {
                    0.0f, 0.0f, 0.0f, 0.0f,
                    0.6f, 0.3f, 0.15f, 0.6f,
                    0.0f, 0.0f, 0.0f, 0.0f,
                    0.2f, 0.1f, 0.05f, 0.2f
                },
                outColors,
                FLOAT_TOL);
    }

    @Test
    void shrinkingVertexCountAcrossFramesLeavesNoStaleWeights() throws Exception {
        final SyntheticSelectionHost host =
                new SyntheticSelectionHost(getClass().getClassLoader());
        final Object ref0 = host.newMeshPointRef(0, 1.0f);
        final Object ref2 = host.newMeshPointRef(2, 0.5f);
        final Object ref4 = host.newMeshPointRef(4, 0.9f);

        final Object selector1 = host.newPointSelector(new Object[] {ref0, ref2, ref4}, false);
        final Object selection1 = host.newArtMeshSelection(selector1);
        final float[] frame1 = new float[5 * CHANNELS_RGBA];
        assertTrue(
                EditableMeshSelectionOptimizer.fillSoftSelectionColors(selection1, 5, 1.0f, 1.0f, 0.0f, 0.0f, frame1));
        assertEquals(1.0f, frame1[3], FLOAT_TOL);
        assertEquals(0.5f, frame1[2 * CHANNELS_RGBA + 3], FLOAT_TOL);
        assertEquals(0.9f, frame1[4 * CHANNELS_RGBA + 3], FLOAT_TOL);

        // Next frame has fewer vertices and only vertex 1 selected.
        final Object ref1 = host.newMeshPointRef(1, 0.4f);
        final Object selector2 = host.newPointSelector(new Object[] {ref1}, false);
        final Object selection2 = host.newArtMeshSelection(selector2);
        final float[] frame2 = new float[3 * CHANNELS_RGBA];
        assertTrue(EditableMeshSelectionOptimizer.fillSoftSelectionColors(
                selection2, 3, 1.0f, 0.5f, 0.25f, 0.75f, frame2));

        assertArrayEquals(
                new float[] {
                    0.0f, 0.0f, 0.0f, 0.0f,
                    0.2f, 0.1f, 0.3f, 0.4f,
                    0.0f, 0.0f, 0.0f, 0.0f
                },
                frame2,
                FLOAT_TOL);
    }

    @Test
    void handlesStampWraparoundAtIntegerMaxValueWithoutStaleData() throws Exception {
        final SyntheticSelectionHost host =
                new SyntheticSelectionHost(getClass().getClassLoader());
        final Object ref0 = host.newMeshPointRef(0, 1.0f);
        final Object ref1 = host.newMeshPointRef(1, 0.5f);

        // Pre-populate scratch at stamp = Integer.MAX_VALUE - 1, then advance to Integer.MAX_VALUE.
        final float[] out = new float[3 * CHANNELS_RGBA];
        EditableMeshSelectionOptimizer.setScratchStampForTest(Integer.MAX_VALUE - 1);
        final Object selectionBeforeWrap = host.newArtMeshSelection(host.newPointSelector(new Object[] {ref0}, false));
        assertTrue(EditableMeshSelectionOptimizer.fillSoftSelectionColors(
                selectionBeforeWrap, 3, 1.0f, 1.0f, 1.0f, 1.0f, out));
        assertEquals(1.0f, out[3], FLOAT_TOL);
        assertEquals(0.0f, out[CHANNELS_RGBA + 3], FLOAT_TOL);

        // This call observes stamp == Integer.MAX_VALUE, clears seenStamp, and resets stamp = 1.
        final Object selectionOnWrap = host.newArtMeshSelection(host.newPointSelector(new Object[] {ref1}, false));
        assertTrue(EditableMeshSelectionOptimizer.fillSoftSelectionColors(
                selectionOnWrap, 3, 1.0f, 1.0f, 1.0f, 1.0f, out));
        assertArrayEquals(
                new float[] {
                    0.0f, 0.0f, 0.0f, 0.0f,
                    0.5f, 0.5f, 0.5f, 0.5f,
                    0.0f, 0.0f, 0.0f, 0.0f
                },
                out,
                FLOAT_TOL);

        // Subsequent call must also see clean state.
        final Object selectionAfterWrap = host.newArtMeshSelection(host.newPointSelector(new Object[] {}, false));
        assertTrue(EditableMeshSelectionOptimizer.fillSoftSelectionColors(
                selectionAfterWrap, 3, 1.0f, 1.0f, 1.0f, 1.0f, out));
        assertArrayEquals(new float[3 * CHANNELS_RGBA], out, FLOAT_TOL);
    }

    @Test
    void recoversCleanlyAfterExceptionMidSelection() throws Exception {
        final SyntheticSelectionHost host =
                new SyntheticSelectionHost(getClass().getClassLoader());
        final Object ref0 = host.newMeshPointRef(0, 0.9f);
        final Object ref1Boom = host.newMeshPointRef(1, 0.5f);

        // First call throws inside getWeight on the second element after partially writing vertex 0.
        final Object throwingSelector = host.newPointSelector(new Object[] {ref0, ref1Boom}, true);
        final Object throwingSelection = host.newArtMeshSelection(throwingSelector);
        final float[] out = new float[2 * CHANNELS_RGBA];
        assertFalse(EditableMeshSelectionOptimizer.fillSoftSelectionColors(
                throwingSelection, 2, 1.0f, 1.0f, 1.0f, 1.0f, out));

        // Next call must ignore the aborted write to vertex 0 because stamp advanced.
        final Object cleanSelection = host.newArtMeshSelection(host.newPointSelector(new Object[] {ref1Boom}, false));
        assertTrue(EditableMeshSelectionOptimizer.fillSoftSelectionColors(
                cleanSelection, 2, 1.0f, 1.0f, 0.5f, 0.25f, out));
        assertArrayEquals(
                new float[] {
                    0.0f, 0.0f, 0.0f, 0.0f,
                    0.5f, 0.25f, 0.125f, 0.5f
                },
                out,
                FLOAT_TOL);
    }

    @Test
    void oversizedVertexCountUsesOneShotBufferWithoutRetainingHugeScratch() throws Exception {
        final SyntheticSelectionHost host =
                new SyntheticSelectionHost(getClass().getClassLoader());
        final int oversizedVertices = EditableMeshSelectionOptimizer.MAX_RETAINED_VERTICES + 17;
        final int lastIdx = oversizedVertices - 1;
        final Object refFirst = host.newMeshPointRef(0, 0.5f);
        final Object refLast = host.newMeshPointRef(lastIdx, 1.0f);

        // Warm up small scratch first.
        final float[] smallOut = new float[4 * CHANNELS_RGBA];
        final Object smallSel = host.newArtMeshSelection(host.newPointSelector(new Object[] {refFirst}, false));
        assertTrue(
                EditableMeshSelectionOptimizer.fillSoftSelectionColors(smallSel, 4, 1.0f, 1.0f, 1.0f, 1.0f, smallOut));
        final int capacityBefore = EditableMeshSelectionOptimizer.scratchCapacityForTest();

        final float[] bigOut = new float[oversizedVertices * CHANNELS_RGBA];
        final Object bigSel = host.newArtMeshSelection(host.newPointSelector(new Object[] {refFirst, refLast}, false));
        assertTrue(EditableMeshSelectionOptimizer.fillSoftSelectionColors(
                bigSel, oversizedVertices, 0.5f, 1.0f, 0.5f, 0.0f, bigOut));

        assertEquals(0.25f, bigOut[0], FLOAT_TOL);
        assertEquals(0.25f, bigOut[3], FLOAT_TOL);
        assertEquals(0.0f, bigOut[CHANNELS_RGBA + 3], FLOAT_TOL);
        final int lastBase = lastIdx * CHANNELS_RGBA;
        assertEquals(0.5f, bigOut[lastBase], FLOAT_TOL);
        assertEquals(0.25f, bigOut[lastBase + 1], FLOAT_TOL);
        assertEquals(0.0f, bigOut[lastBase + 2], FLOAT_TOL);
        assertEquals(0.5f, bigOut[lastBase + 3], FLOAT_TOL);

        assertEquals(
                capacityBefore,
                EditableMeshSelectionOptimizer.scratchCapacityForTest(),
                "Oversized mesh must not grow retained thread-local scratch capacity");
    }

    @Test
    void preservesIeee754EdgeCasesAndValidatesInputs() throws Exception {
        final SyntheticSelectionHost host =
                new SyntheticSelectionHost(getClass().getClassLoader());
        final Object emptySel = host.newArtMeshSelection(host.newPointSelector(new Object[] {}, false));

        // Invalid inputs
        assertFalse(
                EditableMeshSelectionOptimizer.fillSoftSelectionColors(null, 2, 1.0f, 1.0f, 1.0f, 1.0f, new float[8]));
        assertFalse(EditableMeshSelectionOptimizer.fillSoftSelectionColors(emptySel, 2, 1.0f, 1.0f, 1.0f, 1.0f, null));
        assertFalse(EditableMeshSelectionOptimizer.fillSoftSelectionColors(
                emptySel, -1, 1.0f, 1.0f, 1.0f, 1.0f, new float[8]));
        assertFalse(EditableMeshSelectionOptimizer.fillSoftSelectionColors(
                emptySel, 2, 1.0f, 1.0f, 1.0f, 1.0f, new float[7]));
        assertFalse(EditableMeshSelectionOptimizer.fillSoftSelectionColors(
                host.newArtMeshSelection(null), 2, 1.0f, 1.0f, 1.0f, 1.0f, new float[8]));
        assertTrue(EditableMeshSelectionOptimizer.fillSoftSelectionColors(
                emptySel, 0, 1.0f, 1.0f, 1.0f, 1.0f, new float[0]));

        // alpha = -0.0f produces -0.0f (same bit pattern as 0.0f * -0.0f)
        final float[] negZeroOut = new float[CHANNELS_RGBA];
        assertTrue(EditableMeshSelectionOptimizer.fillSoftSelectionColors(
                emptySel, 1, -0.0f, 1.0f, 1.0f, 1.0f, negZeroOut));
        assertEquals(Float.floatToRawIntBits(-0.0f), Float.floatToRawIntBits(negZeroOut[3]));

        // alpha = NaN produces NaN (same as 0.0f * Float.NaN)
        final float[] nanOut = new float[CHANNELS_RGBA];
        assertTrue(EditableMeshSelectionOptimizer.fillSoftSelectionColors(
                emptySel, 1, Float.NaN, 1.0f, 1.0f, 1.0f, nanOut));
        assertTrue(Float.isNaN(nanOut[0]));
        assertTrue(Float.isNaN(nanOut[3]));
    }

    @Test
    void steadyStateRenderFramesAllocateZeroHeapBytes() throws Exception {
        final com.sun.management.ThreadMXBean threadBean =
                (com.sun.management.ThreadMXBean) ManagementFactory.getThreadMXBean();
        if (!threadBean.isThreadAllocatedMemorySupported()) {
            return;
        }
        if (!threadBean.isThreadAllocatedMemoryEnabled()) {
            threadBean.setThreadAllocatedMemoryEnabled(true);
        }

        final SyntheticSelectionHost host =
                new SyntheticSelectionHost(getClass().getClassLoader());
        final int vertexCount = 2048;
        final Object[] selectedRefs = new Object[128];
        for (int i = 0; i < selectedRefs.length; i++) {
            selectedRefs[i] = host.newMeshPointRef(i * 15, (i + 1) / 128.0f);
        }
        final Object selector = host.newPointSelector(selectedRefs, false);
        final Object artMeshSelection = host.newArtMeshSelection(selector);
        final float[] outColors = new float[vertexCount * CHANNELS_RGBA];

        // Warm up ClassValue, MethodHandle linkage, JIT, and thread-local scratch capacity.
        for (int i = 0; i < 200; i++) {
            assertTrue(EditableMeshSelectionOptimizer.fillSoftSelectionColors(
                    artMeshSelection, vertexCount, 0.8f, 1.0f, 0.5f, 0.25f, outColors));
        }

        final long before = threadBean.getCurrentThreadAllocatedBytes();
        for (int i = 0; i < 100; i++) {
            final boolean ok = EditableMeshSelectionOptimizer.fillSoftSelectionColors(
                    artMeshSelection, vertexCount, 0.8f, 1.0f, 0.5f, 0.25f, outColors);
            if (!ok) {
                throw new AssertionError("Expected fillSoftSelectionColors to succeed");
            }
        }
        final long allocated = threadBean.getCurrentThreadAllocatedBytes() - before;
        assertEquals(0L, allocated, "Steady-state fillSoftSelectionColors must allocate 0 bytes on heap");
    }

    /**
     * Reusable zero-allocation iterator base for synthetic {@code PointSelector} instances.
     */
    public abstract static class ReusableArrayIterable implements Iterable<Object>, Iterator<Object> {

        private Object[] items = new Object[0];
        private int cursor;
        private boolean throwOnSecondWeight;
        private int weightCalls;

        void configure(final Object[] items, final boolean throwOnSecondWeight) {
            this.items = items;
            this.throwOnSecondWeight = throwOnSecondWeight;
        }

        @Override
        public Iterator<Object> iterator() {
            cursor = 0;
            weightCalls = 0;
            return this;
        }

        @Override
        public boolean hasNext() {
            return cursor < items.length;
        }

        @Override
        public Object next() {
            if (cursor >= items.length) {
                throw new NoSuchElementException();
            }
            return items[cursor++];
        }

        protected float lookupWeight(final Object ref, final float fallback) {
            weightCalls++;
            if (throwOnSecondWeight && weightCalls == 2) {
                throw new IllegalStateException("Simulated getWeight failure");
            }
            if (ref instanceof SyntheticWeightHolder holder) {
                return holder.weight();
            }
            return fallback;
        }
    }

    /** Marker interface exposing test weights without reflection in the hot loop. */
    public interface SyntheticWeightHolder {
        float weight();
    }

    private static final class SyntheticSelectionHost extends ClassLoader {

        private final Class<?> meshPointRefClass;
        private final Class<?> pointSelectorClass;
        private final Class<?> artMeshSelectionClass;
        private final Constructor<?> meshPointRefCtor;
        private final Constructor<?> pointSelectorCtor;
        private final Constructor<?> artMeshSelectionCtor;

        SyntheticSelectionHost(final ClassLoader parent) throws Exception {
            super(parent);
            defineIPointRef();
            this.meshPointRefClass = defineMeshPointRef();
            this.pointSelectorClass = definePointSelector();
            this.artMeshSelectionClass = defineArtMeshSelection();
            this.meshPointRefCtor = meshPointRefClass.getConstructor(int.class, float.class);
            this.pointSelectorCtor = pointSelectorClass.getConstructor();
            this.artMeshSelectionCtor = artMeshSelectionClass.getConstructor(pointSelectorClass);
        }

        Object newMeshPointRef(final int vertexIndex, final float weight) throws Exception {
            return meshPointRefCtor.newInstance(vertexIndex, weight);
        }

        Object newPointSelector(final Object[] items, final boolean throwOnSecondWeight) throws Exception {
            final Object selector = pointSelectorCtor.newInstance();
            ((ReusableArrayIterable) selector).configure(items, throwOnSecondWeight);
            return selector;
        }

        Object newArtMeshSelection(final Object selector) throws Exception {
            return artMeshSelectionCtor.newInstance(selector);
        }

        private Class<?> defineIPointRef() {
            final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
            cw.visit(
                    Opcodes.V17,
                    Opcodes.ACC_PUBLIC | Opcodes.ACC_INTERFACE | Opcodes.ACC_ABSTRACT,
                    IPOINT_REF_INTERNAL,
                    null,
                    "java/lang/Object",
                    null);
            cw.visitEnd();
            final byte[] bytes = cw.toByteArray();
            return defineClass(IPOINT_REF_INTERNAL.replace('/', '.'), bytes, 0, bytes.length);
        }

        private Class<?> defineMeshPointRef() {
            final String weightHolderInternal =
                    SyntheticWeightHolder.class.getName().replace('.', '/');
            final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
            cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, MESH_POINT_REF_INTERNAL, null, "java/lang/Object", new String[] {
                IPOINT_REF_INTERNAL, weightHolderInternal
            });
            cw.visitField(Opcodes.ACC_PRIVATE | Opcodes.ACC_FINAL, "index", "I", null, null)
                    .visitEnd();
            cw.visitField(Opcodes.ACC_PRIVATE | Opcodes.ACC_FINAL, "weight", "F", null, null)
                    .visitEnd();

            final MethodVisitor init = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "(IF)V", null, null);
            init.visitCode();
            init.visitVarInsn(Opcodes.ALOAD, 0);
            init.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
            init.visitVarInsn(Opcodes.ALOAD, 0);
            init.visitVarInsn(Opcodes.ILOAD, 1);
            init.visitFieldInsn(Opcodes.PUTFIELD, MESH_POINT_REF_INTERNAL, "index", "I");
            init.visitVarInsn(Opcodes.ALOAD, 0);
            init.visitVarInsn(Opcodes.FLOAD, 2);
            init.visitFieldInsn(Opcodes.PUTFIELD, MESH_POINT_REF_INTERNAL, "weight", "F");
            init.visitInsn(Opcodes.RETURN);
            init.visitMaxs(0, 0);
            init.visitEnd();

            final MethodVisitor getIdx = cw.visitMethod(
                    Opcodes.ACC_PUBLIC, OptimizationMeshHostNames.MESH_POINT_METHOD_A, "()I", null, null);
            getIdx.visitCode();
            getIdx.visitVarInsn(Opcodes.ALOAD, 0);
            getIdx.visitFieldInsn(Opcodes.GETFIELD, MESH_POINT_REF_INTERNAL, "index", "I");
            getIdx.visitInsn(Opcodes.IRETURN);
            getIdx.visitMaxs(0, 0);
            getIdx.visitEnd();

            final MethodVisitor getWeight = cw.visitMethod(Opcodes.ACC_PUBLIC, "weight", "()F", null, null);
            getWeight.visitCode();
            getWeight.visitVarInsn(Opcodes.ALOAD, 0);
            getWeight.visitFieldInsn(Opcodes.GETFIELD, MESH_POINT_REF_INTERNAL, "weight", "F");
            getWeight.visitInsn(Opcodes.FRETURN);
            getWeight.visitMaxs(0, 0);
            getWeight.visitEnd();

            cw.visitEnd();
            final byte[] bytes = cw.toByteArray();
            return defineClass(MESH_POINT_REF_INTERNAL.replace('/', '.'), bytes, 0, bytes.length);
        }

        private Class<?> definePointSelector() {
            final String superInternal = ReusableArrayIterable.class.getName().replace('.', '/');
            final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
            cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, POINT_SELECTOR_INTERNAL, null, superInternal, null);

            final MethodVisitor init = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
            init.visitCode();
            init.visitVarInsn(Opcodes.ALOAD, 0);
            init.visitMethodInsn(Opcodes.INVOKESPECIAL, superInternal, "<init>", "()V", false);
            init.visitInsn(Opcodes.RETURN);
            init.visitMaxs(0, 0);
            init.visitEnd();

            final MethodVisitor getWeight =
                    cw.visitMethod(Opcodes.ACC_PUBLIC, "getWeight", "(L" + IPOINT_REF_INTERNAL + ";F)F", null, null);
            getWeight.visitCode();
            getWeight.visitVarInsn(Opcodes.ALOAD, 0);
            getWeight.visitVarInsn(Opcodes.ALOAD, 1);
            getWeight.visitVarInsn(Opcodes.FLOAD, 2);
            getWeight.visitMethodInsn(
                    Opcodes.INVOKEVIRTUAL, superInternal, "lookupWeight", "(Ljava/lang/Object;F)F", false);
            getWeight.visitInsn(Opcodes.FRETURN);
            getWeight.visitMaxs(0, 0);
            getWeight.visitEnd();

            cw.visitEnd();
            final byte[] bytes = cw.toByteArray();
            return defineClass(POINT_SELECTOR_INTERNAL.replace('/', '.'), bytes, 0, bytes.length);
        }

        private Class<?> defineArtMeshSelection() {
            final String selectorDesc = "L" + POINT_SELECTOR_INTERNAL + ";";
            final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
            cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, ARTMESH_SELECTION_INTERNAL, null, "java/lang/Object", null);
            cw.visitField(Opcodes.ACC_PRIVATE | Opcodes.ACC_FINAL, "selector", selectorDesc, null, null)
                    .visitEnd();

            final MethodVisitor init =
                    cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "(" + selectorDesc + ")V", null, null);
            init.visitCode();
            init.visitVarInsn(Opcodes.ALOAD, 0);
            init.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
            init.visitVarInsn(Opcodes.ALOAD, 0);
            init.visitVarInsn(Opcodes.ALOAD, 1);
            init.visitFieldInsn(Opcodes.PUTFIELD, ARTMESH_SELECTION_INTERNAL, "selector", selectorDesc);
            init.visitInsn(Opcodes.RETURN);
            init.visitMaxs(0, 0);
            init.visitEnd();

            final MethodVisitor getPointSelector =
                    cw.visitMethod(Opcodes.ACC_PUBLIC, "getPointSelector", "()" + selectorDesc, null, null);
            getPointSelector.visitCode();
            getPointSelector.visitVarInsn(Opcodes.ALOAD, 0);
            getPointSelector.visitFieldInsn(Opcodes.GETFIELD, ARTMESH_SELECTION_INTERNAL, "selector", selectorDesc);
            getPointSelector.visitInsn(Opcodes.ARETURN);
            getPointSelector.visitMaxs(0, 0);
            getPointSelector.visitEnd();

            cw.visitEnd();
            final byte[] bytes = cw.toByteArray();
            return defineClass(ARTMESH_SELECTION_INTERNAL.replace('/', '.'), bytes, 0, bytes.length);
        }
    }
}
