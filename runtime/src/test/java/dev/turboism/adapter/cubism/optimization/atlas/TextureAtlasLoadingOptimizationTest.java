package dev.turboism.adapter.cubism.optimization.atlas;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.optimization.OptimizationHostNames;
import java.awt.EventQueue;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

class TextureAtlasLoadingOptimizationTest {

    @Test
    void atlasLoadingClearsItsScopeWhenNativeInitializationFails() throws Exception {
        final var initializer = MethodHandles.lookup()
                .findStatic(
                        TextureAtlasLoadingOptimizationTest.class,
                        "failWhileLoading",
                        MethodType.methodType(void.class, Object.class));
        final var failure = new IllegalStateException("Native initialization failed");
        EventQueue.invokeAndWait(() -> {
            assertSame(
                    failure,
                    assertThrows(IllegalStateException.class, () -> TextureAtlasLoading.run(failure, initializer)));
            assertFalse(TextureAtlasLoading.isInitializing());
        });
    }

    private static void failWhileLoading(final Object failure) {
        assertTrue(TextureAtlasLoading.isInitializing());
        TextureAtlasLoading.layerReady();
        throw (IllegalStateException) failure;
    }

    @Test
    void loadingTransformerDetectsDrawableGroupsStructurallyAndFailsClosedOnAmbiguity() {
        final String model = "com/live2d/cubism/doc/modeling/ui/atlasEditor/impl/TAE_DataModel";
        final byte[] valid = taeDataModelBytes(1, false);
        final byte[] patched = new TextureAtlasLoadingTransformer(true).transform(null, model, null, null, valid);
        assertNotNull(patched);
        assertTrue(methodCalls(patched).stream()
                .anyMatch(call -> call.contains("TextureAtlasLoading.resolveDrawableGroups(")));

        assertNotNull(new TextureAtlasLoadingTransformer(false)
                .transform(null, model, null, null, taeDataModelBytes(0, false)));
        assertNull(new TextureAtlasLoadingTransformer(true)
                .transform(null, model, null, null, taeDataModelBytes(0, false)));
        assertNull(new TextureAtlasLoadingTransformer(true)
                .transform(null, model, null, null, taeDataModelBytes(2, false)));
        assertNull(new TextureAtlasLoadingTransformer(true)
                .transform(null, model, null, null, taeDataModelBytes(1, true)));
    }

    @Test
    void meshSolverTransformerDetectsProgressTypeStructurallyAndFailsClosedOnAmbiguity() {
        final String progress = "com/live2d/util/j/a";
        final byte[] valid = meshOpsBytes(progress, false);
        assertEquals(progress, TextureAtlasMeshSolverTransformer.progressType(valid));
        final byte[] patched = TextureAtlasMeshSolverTransformer.transform(valid);
        assertNotNull(patched);
        final List<String> calls = methodCalls(patched);
        assertTrue(calls.stream().anyMatch(call -> call.contains("TextureAtlasMeshFastOps.extractOutlines(")));
        assertTrue(calls.stream().anyMatch(call -> call.contains("TextureAtlasMeshFastOps.mergeTrianglesAfterClear(")));

        assertNull(TextureAtlasMeshSolverTransformer.progressType(meshOpsBytes(progress, true)));
        assertNull(TextureAtlasMeshSolverTransformer.transform(meshOpsBytes(progress, true)));
        assertNull(TextureAtlasMeshSolverTransformer.progressType(meshOpsBytes("com/example/Progress", false)));
    }

    @Test
    void fastOpsAndParallelMeshesCleanlyFallBackWhenHostBindingIsUnavailable() throws Exception {
        final Object unsupported = new Object();
        assertNull(TextureAtlasMeshFastOps.extractOutlines(null));
        assertNull(TextureAtlasMeshFastOps.extractOutlines(unsupported));
        assertFalse(TextureAtlasMeshFastOps.mergeTrianglesAfterClear(unsupported, new int[0][]));
        assertFalse(TextureAtlasMeshFastOps.applyPrepared(unsupported, new int[0], new int[0], 0));
        assertThrows(IllegalStateException.class, () -> TextureAtlasMeshFastOps.extractOutlinesAndPoints(unsupported));

        final var preloadOnEdt = MethodHandles.lookup()
                .findStatic(
                        TextureAtlasLoadingOptimizationTest.class,
                        "preloadUnsupportedHost",
                        MethodType.methodType(void.class, Object.class));
        EventQueue.invokeAndWait(() -> {
            try {
                TextureAtlasLoading.run(unsupported, preloadOnEdt);
            } catch (Throwable failure) {
                throw new RuntimeException(failure);
            }
        });
    }

    private static void preloadUnsupportedHost(final Object mesh) {
        TextureAtlasParallelMeshes.preload(Map.of("group", List.of(mesh)), Object.class);
        assertFalse(TextureAtlasLoading.meshBatch().isPrepared(mesh));
        assertFalse(TextureAtlasParallelMeshes.tryApplyPrepared(mesh));
    }

    @Test
    void fastOpsExactHandlesCoverSnapshotOrderPriorityUpgradeAndEmptyEdgeCases() throws Throwable {
        final SyntheticMeshLoader loader = new SyntheticMeshLoader();
        final Class<?> meshClass = loader.loadClass("com.live2d.graphics3d.editableMesh.GEditableMesh2");
        final Class<?> pointClass = loader.loadClass("com.live2d.graphics3d.editableMesh.MPoint2");
        final Class<?> edgeClass = loader.loadClass("com.live2d.graphics3d.editableMesh.MEdge");
        final Class<?> edgeTypeClass = loader.loadClass("com.live2d.graphics3d.editableMesh.MEdge$EdgeType");

        final Constructor<?> pointCtor = pointClass.getConstructor(float.class, float.class);
        final Constructor<?> edgeCtor = edgeClass.getConstructor(int.class, int.class, edgeTypeClass);
        final Object normalType = edgeTypeClass.getField("NORMAL").get(null);
        final Object autoType = edgeTypeClass.getField("AUTO_TRIANGULATION").get(null);
        final Object notInitType = edgeTypeClass.getField("NOT_INITIALIZED").get(null);

        final Object mesh = meshClass.getConstructor().newInstance();
        @SuppressWarnings("unchecked")
        final List<Object> points =
                (List<Object>) meshClass.getMethod("getPoints").invoke(mesh);
        @SuppressWarnings("unchecked")
        final List<Object> edges =
                (List<Object>) meshClass.getMethod("getEdges").invoke(mesh);

        // CCW square (0,0) -> (10,0) -> (10,10) -> (0,10)
        points.add(pointCtor.newInstance(0f, 0f));
        points.add(pointCtor.newInstance(10f, 0f));
        points.add(pointCtor.newInstance(10f, 10f));
        points.add(pointCtor.newInstance(0f, 10f));

        // Interleave non-auto edges in a specific order with AUTO_TRIANGULATION edges and a low-priority edge.
        edges.add(edgeCtor.newInstance(2, 3, normalType));
        edges.add(edgeCtor.newInstance(0, 2, autoType));
        edges.add(edgeCtor.newInstance(0, 1, normalType));
        edges.add(edgeCtor.newInstance(1, 3, notInitType));
        edges.add(edgeCtor.newInstance(3, 0, normalType));
        edges.add(edgeCtor.newInstance(1, 2, normalType));

        final TextureAtlasMeshFastOps.OutlineSnapshot snapshot = TextureAtlasMeshFastOps.extractOutlinesAndPoints(mesh);
        assertSame(points, snapshot.points());
        // Exact original occurrence order of non-AUTO_TRIANGULATION edges must be preserved.
        assertArrayEquals(new int[] {2, 0, 1, 3, 1}, snapshot.fixedEdgeU());
        assertArrayEquals(new int[] {3, 1, 3, 0, 2}, snapshot.fixedEdgeV());
        assertArrayEquals(new float[] {0f, 0f, 10f, 0f, 10f, 10f, 0f, 10f}, snapshot.positionsXY());

        final List<int[]> publicContours = TextureAtlasMeshFastOps.extractOutlines(mesh);
        assertNotNull(publicContours);
        assertEquals(snapshot.contours().size(), publicContours.size());
        for (int i = 0; i < publicContours.size(); i++) {
            assertArrayEquals(snapshot.contours().get(i), publicContours.get(i));
        }

        // Verify buildIncidentEdgeTable exercises exact edgeIndex1/edgeIndex2 handles.
        final List<Object> boundaryEdges =
                List.of(edgeCtor.newInstance(0, 1, normalType), edgeCtor.newInstance(1, 2, normalType));
        final int[][] incident = TextureAtlasMeshFastOps.buildIncidentEdgeTable(points, boundaryEdges);
        assertArrayEquals(new int[] {0}, incident[0]);
        assertArrayEquals(new int[] {0, 1}, incident[1]);
        assertArrayEquals(new int[] {1}, incident[2]);
        assertArrayEquals(new int[0], incident[3]);

        // Verify applyPrepared exercises clearAutoTriangulation, edgePriority (byte upgrade), newEdge, and
        // setCachedIndices.
        final int[][] triangles = {{0, 1, 3}, {1, 2, 3}};
        final int[] cachedIndices = {0, 1, 3, 1, 2, 3};
        final int[] uniquePairs = TextureAtlasMeshFastOps.deduplicateTriangleEdges(triangles);
        assertTrue(TextureAtlasMeshFastOps.applyPrepared(mesh, cachedIndices, uniquePairs, 6));
        assertArrayEquals(
                cachedIndices, (int[]) meshClass.getField("cachedIndices").get(mesh));
        final Field versionField = meshClass.getDeclaredField("_edge_edit_version");
        versionField.setAccessible(true);
        assertEquals(6, versionField.getInt(mesh));
        // Edge (1, 3) was NOT_INITIALIZED (priority 0 < auto priority 1) and must be upgraded to AUTO_TRIANGULATION.
        boolean foundUpgraded13 = false;
        for (final Object edge : edges) {
            final int u = (int) edgeClass.getMethod("getIndex1").invoke(edge);
            final int v = (int) edgeClass.getMethod("getIndex2").invoke(edge);
            if ((u == 1 && v == 3) || (u == 3 && v == 1)) {
                assertSame(autoType, edgeClass.getMethod("getType").invoke(edge));
                foundUpgraded13 = true;
            }
        }
        assertTrue(foundUpgraded13);

        // Verify mergeTrianglesAfterClear exercises exact handles as well.
        assertTrue(TextureAtlasMeshFastOps.mergeTrianglesAfterClear(mesh, triangles));
        assertEquals(12, versionField.getInt(mesh));

        // Verify all-auto edges and empty contours produce empty contours and empty fixed edge arrays.
        edges.clear();
        edges.add(edgeCtor.newInstance(0, 1, autoType));
        edges.add(edgeCtor.newInstance(1, 2, autoType));
        final TextureAtlasMeshFastOps.OutlineSnapshot allAutoSnapshot =
                TextureAtlasMeshFastOps.extractOutlinesAndPoints(mesh);
        assertTrue(allAutoSnapshot.contours().isEmpty());
        assertEquals(0, allAutoSnapshot.fixedEdgeU().length);
        assertEquals(0, allAutoSnapshot.fixedEdgeV().length);

        edges.clear();
        final TextureAtlasMeshFastOps.OutlineSnapshot emptySnapshot =
                TextureAtlasMeshFastOps.extractOutlinesAndPoints(mesh);
        assertTrue(emptySnapshot.contours().isEmpty());
        assertEquals(0, emptySnapshot.fixedEdgeU().length);
        assertEquals(0, emptySnapshot.fixedEdgeV().length);
    }

    private static final class SyntheticMeshLoader extends ClassLoader {
        private static final String PKG = "com/live2d/graphics3d/editableMesh/";
        private static final String MESH = PKG + "GEditableMesh2";
        private static final String COMPANION = MESH + OptimizationHostNames.COMPANION_CLASS;
        private static final String POINT = PKG + "MPoint2";
        private static final String EDGE = PKG + "MEdge";
        private static final String EDGE_TYPE = EDGE + "$EdgeType";

        SyntheticMeshLoader() {
            super(TextureAtlasLoadingOptimizationTest.class.getClassLoader());
        }

        @Override
        protected Class<?> findClass(final String name) throws ClassNotFoundException {
            final String internal = name.replace('.', '/');
            final byte[] bytes;
            if (POINT.equals(internal)) {
                bytes = buildPointClass();
            } else if (EDGE_TYPE.equals(internal)) {
                bytes = buildEdgeTypeClass();
            } else if (EDGE.equals(internal)) {
                bytes = buildEdgeClass();
            } else if (COMPANION.equals(internal)) {
                bytes = buildCompanionClass();
            } else if (MESH.equals(internal)) {
                bytes = buildMeshClass();
            } else {
                throw new ClassNotFoundException(name);
            }
            return defineClass(name, bytes, 0, bytes.length);
        }

        private static byte[] buildPointClass() {
            final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
            cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, POINT, null, "java/lang/Object", null);
            cw.visitField(Opcodes.ACC_PRIVATE | Opcodes.ACC_FINAL, "x", "F", null, null)
                    .visitEnd();
            cw.visitField(Opcodes.ACC_PRIVATE | Opcodes.ACC_FINAL, "y", "F", null, null)
                    .visitEnd();

            final MethodVisitor ctor = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "(FF)V", null, null);
            ctor.visitCode();
            ctor.visitVarInsn(Opcodes.ALOAD, 0);
            ctor.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
            ctor.visitVarInsn(Opcodes.ALOAD, 0);
            ctor.visitVarInsn(Opcodes.FLOAD, 1);
            ctor.visitFieldInsn(Opcodes.PUTFIELD, POINT, "x", "F");
            ctor.visitVarInsn(Opcodes.ALOAD, 0);
            ctor.visitVarInsn(Opcodes.FLOAD, 2);
            ctor.visitFieldInsn(Opcodes.PUTFIELD, POINT, "y", "F");
            ctor.visitInsn(Opcodes.RETURN);
            ctor.visitMaxs(0, 0);
            ctor.visitEnd();

            for (final String[] fieldAndGetter : new String[][] {{"x", "getX"}, {"y", "getY"}}) {
                final MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC, fieldAndGetter[1], "()F", null, null);
                mv.visitCode();
                mv.visitVarInsn(Opcodes.ALOAD, 0);
                mv.visitFieldInsn(Opcodes.GETFIELD, POINT, fieldAndGetter[0], "F");
                mv.visitInsn(Opcodes.FRETURN);
                mv.visitMaxs(0, 0);
                mv.visitEnd();
            }
            cw.visitEnd();
            return cw.toByteArray();
        }

        private static byte[] buildEdgeTypeClass() {
            final String desc = "L" + EDGE_TYPE + ";";
            final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
            cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, EDGE_TYPE, null, "java/lang/Object", null);
            cw.visitField(
                            Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC | Opcodes.ACC_FINAL,
                            "NOT_INITIALIZED",
                            desc,
                            null,
                            null)
                    .visitEnd();
            cw.visitField(
                            Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC | Opcodes.ACC_FINAL,
                            "AUTO_TRIANGULATION",
                            desc,
                            null,
                            null)
                    .visitEnd();
            cw.visitField(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC | Opcodes.ACC_FINAL, "NORMAL", desc, null, null)
                    .visitEnd();
            cw.visitField(Opcodes.ACC_PRIVATE | Opcodes.ACC_FINAL, "priority", "B", null, null)
                    .visitEnd();

            final MethodVisitor ctor = cw.visitMethod(Opcodes.ACC_PRIVATE, "<init>", "(B)V", null, null);
            ctor.visitCode();
            ctor.visitVarInsn(Opcodes.ALOAD, 0);
            ctor.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
            ctor.visitVarInsn(Opcodes.ALOAD, 0);
            ctor.visitVarInsn(Opcodes.ILOAD, 1);
            ctor.visitFieldInsn(Opcodes.PUTFIELD, EDGE_TYPE, "priority", "B");
            ctor.visitInsn(Opcodes.RETURN);
            ctor.visitMaxs(0, 0);
            ctor.visitEnd();

            final MethodVisitor clinit = cw.visitMethod(Opcodes.ACC_STATIC, "<clinit>", "()V", null, null);
            clinit.visitCode();
            emitStaticEdgeType(clinit, "NOT_INITIALIZED", 0, desc);
            emitStaticEdgeType(clinit, "AUTO_TRIANGULATION", 1, desc);
            emitStaticEdgeType(clinit, "NORMAL", 2, desc);
            clinit.visitInsn(Opcodes.RETURN);
            clinit.visitMaxs(0, 0);
            clinit.visitEnd();

            final MethodVisitor prio =
                    cw.visitMethod(Opcodes.ACC_PUBLIC, OptimizationHostNames.EDGE_PRIORITY_METHOD, "()B", null, null);
            prio.visitCode();
            prio.visitVarInsn(Opcodes.ALOAD, 0);
            prio.visitFieldInsn(Opcodes.GETFIELD, EDGE_TYPE, "priority", "B");
            prio.visitInsn(Opcodes.IRETURN);
            prio.visitMaxs(0, 0);
            prio.visitEnd();

            cw.visitEnd();
            return cw.toByteArray();
        }

        private static void emitStaticEdgeType(
                final MethodVisitor mv, final String field, final int priority, final String desc) {
            mv.visitTypeInsn(Opcodes.NEW, EDGE_TYPE);
            mv.visitInsn(Opcodes.DUP);
            mv.visitIntInsn(Opcodes.BIPUSH, priority);
            mv.visitMethodInsn(Opcodes.INVOKESPECIAL, EDGE_TYPE, "<init>", "(B)V", false);
            mv.visitFieldInsn(Opcodes.PUTSTATIC, EDGE_TYPE, field, desc);
        }

        private static byte[] buildEdgeClass() {
            final String typeDesc = "L" + EDGE_TYPE + ";";
            final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
            cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, EDGE, null, "java/lang/Object", null);
            cw.visitField(Opcodes.ACC_PRIVATE | Opcodes.ACC_FINAL, "i1", "I", null, null)
                    .visitEnd();
            cw.visitField(Opcodes.ACC_PRIVATE | Opcodes.ACC_FINAL, "i2", "I", null, null)
                    .visitEnd();
            cw.visitField(Opcodes.ACC_PRIVATE | Opcodes.ACC_FINAL, "type", typeDesc, null, null)
                    .visitEnd();

            final MethodVisitor ctor =
                    cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "(II" + typeDesc + ")V", null, null);
            ctor.visitCode();
            ctor.visitVarInsn(Opcodes.ALOAD, 0);
            ctor.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
            ctor.visitVarInsn(Opcodes.ALOAD, 0);
            ctor.visitVarInsn(Opcodes.ILOAD, 1);
            ctor.visitFieldInsn(Opcodes.PUTFIELD, EDGE, "i1", "I");
            ctor.visitVarInsn(Opcodes.ALOAD, 0);
            ctor.visitVarInsn(Opcodes.ILOAD, 2);
            ctor.visitFieldInsn(Opcodes.PUTFIELD, EDGE, "i2", "I");
            ctor.visitVarInsn(Opcodes.ALOAD, 0);
            ctor.visitVarInsn(Opcodes.ALOAD, 3);
            ctor.visitFieldInsn(Opcodes.PUTFIELD, EDGE, "type", typeDesc);
            ctor.visitInsn(Opcodes.RETURN);
            ctor.visitMaxs(0, 0);
            ctor.visitEnd();

            for (final String[] fg : new String[][] {{"i1", "getIndex1"}, {"i2", "getIndex2"}}) {
                final MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC, fg[1], "()I", null, null);
                mv.visitCode();
                mv.visitVarInsn(Opcodes.ALOAD, 0);
                mv.visitFieldInsn(Opcodes.GETFIELD, EDGE, fg[0], "I");
                mv.visitInsn(Opcodes.IRETURN);
                mv.visitMaxs(0, 0);
                mv.visitEnd();
            }

            final MethodVisitor gt = cw.visitMethod(Opcodes.ACC_PUBLIC, "getType", "()" + typeDesc, null, null);
            gt.visitCode();
            gt.visitVarInsn(Opcodes.ALOAD, 0);
            gt.visitFieldInsn(Opcodes.GETFIELD, EDGE, "type", typeDesc);
            gt.visitInsn(Opcodes.ARETURN);
            gt.visitMaxs(0, 0);
            gt.visitEnd();

            cw.visitEnd();
            return cw.toByteArray();
        }

        private static byte[] buildCompanionClass() {
            final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
            cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, COMPANION, null, "java/lang/Object", null);

            final MethodVisitor ctor = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
            ctor.visitCode();
            ctor.visitVarInsn(Opcodes.ALOAD, 0);
            ctor.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
            ctor.visitInsn(Opcodes.RETURN);
            ctor.visitMaxs(0, 0);
            ctor.visitEnd();

            final MethodVisitor cwFlag =
                    cw.visitMethod(Opcodes.ACC_PUBLIC, OptimizationHostNames.CW_PATCH_METHOD, "()Z", null, null);
            cwFlag.visitCode();
            cwFlag.visitInsn(Opcodes.ICONST_0);
            cwFlag.visitInsn(Opcodes.IRETURN);
            cwFlag.visitMaxs(0, 0);
            cwFlag.visitEnd();

            cw.visitEnd();
            return cw.toByteArray();
        }

        private static byte[] buildMeshClass() {
            final String compDesc = "L" + COMPANION + ";";
            final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
            cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, MESH, null, "java/lang/Object", null);
            cw.visitField(
                            Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC | Opcodes.ACC_FINAL,
                            "Companion",
                            compDesc,
                            null,
                            null)
                    .visitEnd();
            cw.visitField(Opcodes.ACC_PRIVATE | Opcodes.ACC_FINAL, "_points", "Ljava/util/List;", null, null)
                    .visitEnd();
            cw.visitField(Opcodes.ACC_PRIVATE | Opcodes.ACC_FINAL, "_edges", "Ljava/util/List;", null, null)
                    .visitEnd();
            cw.visitField(Opcodes.ACC_PRIVATE, "_edge_edit_version", "I", null, null)
                    .visitEnd();
            cw.visitField(Opcodes.ACC_PUBLIC, "cachedIndices", "[I", null, null).visitEnd();

            final MethodVisitor clinit = cw.visitMethod(Opcodes.ACC_STATIC, "<clinit>", "()V", null, null);
            clinit.visitCode();
            clinit.visitTypeInsn(Opcodes.NEW, COMPANION);
            clinit.visitInsn(Opcodes.DUP);
            clinit.visitMethodInsn(Opcodes.INVOKESPECIAL, COMPANION, "<init>", "()V", false);
            clinit.visitFieldInsn(Opcodes.PUTSTATIC, MESH, "Companion", compDesc);
            clinit.visitInsn(Opcodes.RETURN);
            clinit.visitMaxs(0, 0);
            clinit.visitEnd();

            final MethodVisitor ctor = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
            ctor.visitCode();
            ctor.visitVarInsn(Opcodes.ALOAD, 0);
            ctor.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
            ctor.visitVarInsn(Opcodes.ALOAD, 0);
            ctor.visitTypeInsn(Opcodes.NEW, "java/util/ArrayList");
            ctor.visitInsn(Opcodes.DUP);
            ctor.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/util/ArrayList", "<init>", "()V", false);
            ctor.visitFieldInsn(Opcodes.PUTFIELD, MESH, "_points", "Ljava/util/List;");
            ctor.visitVarInsn(Opcodes.ALOAD, 0);
            ctor.visitTypeInsn(Opcodes.NEW, "java/util/ArrayList");
            ctor.visitInsn(Opcodes.DUP);
            ctor.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/util/ArrayList", "<init>", "()V", false);
            ctor.visitFieldInsn(Opcodes.PUTFIELD, MESH, "_edges", "Ljava/util/List;");
            ctor.visitInsn(Opcodes.RETURN);
            ctor.visitMaxs(0, 0);
            ctor.visitEnd();

            for (final String[] fg : new String[][] {{"_points", "getPoints"}, {"_edges", "getEdges"}}) {
                final MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC, fg[1], "()Ljava/util/List;", null, null);
                mv.visitCode();
                mv.visitVarInsn(Opcodes.ALOAD, 0);
                mv.visitFieldInsn(Opcodes.GETFIELD, MESH, fg[0], "Ljava/util/List;");
                mv.visitInsn(Opcodes.ARETURN);
                mv.visitMaxs(0, 0);
                mv.visitEnd();
            }

            final MethodVisitor clear = cw.visitMethod(Opcodes.ACC_PUBLIC, "clearAutoTriangulation", "()V", null, null);
            clear.visitCode();
            clear.visitInsn(Opcodes.RETURN);
            clear.visitMaxs(0, 0);
            clear.visitEnd();

            final MethodVisitor setCached =
                    cw.visitMethod(Opcodes.ACC_PUBLIC, "setCached_indices$core", "([I)V", null, null);
            setCached.visitCode();
            setCached.visitVarInsn(Opcodes.ALOAD, 0);
            setCached.visitVarInsn(Opcodes.ALOAD, 1);
            setCached.visitFieldInsn(Opcodes.PUTFIELD, MESH, "cachedIndices", "[I");
            setCached.visitInsn(Opcodes.RETURN);
            setCached.visitMaxs(0, 0);
            setCached.visitEnd();

            cw.visitEnd();
            return cw.toByteArray();
        }
    }

    private static List<String> methodCalls(final byte[] bytes) {
        final List<String> calls = new ArrayList<>();
        new ClassReader(bytes)
                .accept(
                        new ClassVisitor(Opcodes.ASM9) {
                            @Override
                            public MethodVisitor visitMethod(
                                    final int access,
                                    final String name,
                                    final String descriptor,
                                    final String signature,
                                    final String[] exceptions) {
                                return new MethodVisitor(Opcodes.ASM9) {
                                    @Override
                                    public void visitMethodInsn(
                                            final int opcode,
                                            final String owner,
                                            final String method,
                                            final String desc,
                                            final boolean itf) {
                                        calls.add(owner + "." + method + desc);
                                    }
                                };
                            }
                        },
                        0);
        return calls;
    }

    private static byte[] taeDataModelBytes(final int groupCalls, final boolean separatePrivateMethod) {
        final String model = "com/live2d/cubism/doc/modeling/ui/atlasEditor/impl/TAE_DataModel";
        final String ctorDesc =
                "(Lcom/live2d/cubism/doc/modeling/CModelingDocument;Lcom/live2d/cubism/doc/model/CModelSource;Lcom/live2d/cubism/doc/modeling/ui/atlasEditor/f;Z)V";
        final String groupsOwner = "com/live2d/cubism/doc/modeling/ui/atlasEditor/impl/W";
        final String groupsDesc = "(Lcom/live2d/cubism/doc/model/CModelSource;)Ljava/util/HashMap;";
        final ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        writer.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, model, null, "java/lang/Object", null);

        final MethodVisitor ctor = writer.visitMethod(Opcodes.ACC_PUBLIC, "<init>", ctorDesc, null, null);
        ctor.visitCode();
        ctor.visitVarInsn(Opcodes.ALOAD, 0);
        ctor.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        ctor.visitVarInsn(Opcodes.ALOAD, 0);
        ctor.visitMethodInsn(Opcodes.INVOKESPECIAL, model, "z", "()V", false);
        ctor.visitInsn(Opcodes.RETURN);
        ctor.visitMaxs(1, 5);
        ctor.visitEnd();

        final MethodVisitor init = writer.visitMethod(Opcodes.ACC_PRIVATE, "z", "()V", null, null);
        init.visitCode();
        if (!separatePrivateMethod) {
            for (int i = 0; i < groupCalls; i++) {
                init.visitInsn(Opcodes.ACONST_NULL);
                init.visitInsn(Opcodes.ACONST_NULL);
                init.visitMethodInsn(Opcodes.INVOKEVIRTUAL, groupsOwner, "a", groupsDesc, false);
                init.visitInsn(Opcodes.POP);
            }
        }
        init.visitInsn(Opcodes.ACONST_NULL);
        init.visitMethodInsn(
                Opcodes.INVOKEINTERFACE,
                "com/live2d/cubism/doc/modeling/ui/atlasEditor/impl/aa",
                "setupEditLayer",
                "()V",
                true);
        init.visitInsn(Opcodes.RETURN);
        init.visitMaxs(2, 1);
        init.visitEnd();

        if (separatePrivateMethod) {
            final MethodVisitor other = writer.visitMethod(Opcodes.ACC_PRIVATE, "v", "()V", null, null);
            other.visitCode();
            for (int i = 0; i < groupCalls; i++) {
                other.visitInsn(Opcodes.ACONST_NULL);
                other.visitInsn(Opcodes.ACONST_NULL);
                other.visitMethodInsn(Opcodes.INVOKEVIRTUAL, groupsOwner, "a", groupsDesc, false);
                other.visitInsn(Opcodes.POP);
            }
            other.visitInsn(Opcodes.RETURN);
            other.visitMaxs(2, 1);
            other.visitEnd();
        }
        writer.visitEnd();
        return writer.toByteArray();
    }

    private static byte[] meshOpsBytes(final String progress, final boolean duplicateOverload) {
        final String owner = TextureAtlasMeshSolverTransformer.MESH_OPS;
        final String mesh = TextureAtlasMeshSolverTransformer.MESH;
        final String applyDesc = "(L" + mesh + ";Ljava/util/List;ZL" + progress + ";)V";
        final String outlinesDesc = "(L" + mesh + ";)Ljava/util/List;";
        final String addEdgeDesc = "(L" + mesh + ";II)V";
        final ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        writer.visit(Opcodes.V17, Opcodes.ACC_PUBLIC | Opcodes.ACC_FINAL, owner, null, "java/lang/Object", null);

        final MethodVisitor outlines =
                writer.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_FINAL, "b", outlinesDesc, null, null);
        outlines.visitCode();
        outlines.visitInsn(Opcodes.ACONST_NULL);
        outlines.visitInsn(Opcodes.ARETURN);
        outlines.visitMaxs(1, 2);
        outlines.visitEnd();

        final MethodVisitor apply =
                writer.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_FINAL, "a", applyDesc, null, null);
        apply.visitCode();
        apply.visitInsn(Opcodes.ACONST_NULL);
        apply.visitVarInsn(Opcodes.ASTORE, 6);
        apply.visitVarInsn(Opcodes.ALOAD, 1);
        apply.visitMethodInsn(Opcodes.INVOKEVIRTUAL, mesh, "clearAutoTriangulation", "()V", false);
        for (int i = 0; i < 3; i++) {
            apply.visitVarInsn(Opcodes.ALOAD, 1);
            apply.visitInsn(Opcodes.ICONST_0);
            apply.visitInsn(Opcodes.ICONST_1);
            apply.visitMethodInsn(Opcodes.INVOKESTATIC, mesh, "addEdgeIfNotExists$default", addEdgeDesc, false);
        }
        apply.visitVarInsn(Opcodes.ALOAD, 4);
        apply.visitMethodInsn(Opcodes.INVOKEINTERFACE, progress, "d", "()V", true);
        apply.visitInsn(Opcodes.RETURN);
        apply.visitMaxs(3, 7);
        apply.visitEnd();

        if (duplicateOverload) {
            final MethodVisitor dup = writer.visitMethod(
                    Opcodes.ACC_PUBLIC | Opcodes.ACC_FINAL,
                    "a",
                    "(L" + mesh + ";Ljava/util/List;ZLcom/live2d/util/i/a;)V",
                    null,
                    null);
            dup.visitCode();
            dup.visitInsn(Opcodes.RETURN);
            dup.visitMaxs(0, 5);
            dup.visitEnd();
        }
        writer.visitEnd();
        return writer.toByteArray();
    }
}
