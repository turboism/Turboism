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
import java.awt.Component;
import java.awt.Container;
import java.awt.Dialog;
import java.awt.EventQueue;
import java.awt.GraphicsEnvironment;
import java.awt.Window;
import java.io.InputStream;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.JDialog;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.tools.JavaCompiler;
import javax.tools.ToolProvider;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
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
    void extractOutlinesAndPointsPreservesFixedEdgeOrderAndHandlesEmptyAndAutoOnlyMeshes(@TempDir final Path tempDir)
            throws Exception {
        try (URLClassLoader loader = compileSyntheticMeshHost(tempDir, false)) {
            final Class<?> meshClass = loader.loadClass("com.live2d.graphics3d.editableMesh.GEditableMesh2");
            final Class<?> pointClass = loader.loadClass("com.live2d.graphics3d.editableMesh.MPoint2");
            final Class<?> edgeClass = loader.loadClass("com.live2d.graphics3d.editableMesh.MEdge");
            final Class<?> edgeTypeClass = loader.loadClass("com.live2d.graphics3d.editableMesh.MEdge$EdgeType");
            final Object autoType = edgeTypeClass.getField("AUTO_TRIANGULATION").get(null);
            final Object normalType = edgeTypeClass.getField("NORMAL").get(null);
            final Object lockedType = edgeTypeClass.getField("LOCKED").get(null);
            final Object userTriType =
                    edgeTypeClass.getField("USER_TRIANGULATION").get(null);
            final Object notInitType = edgeTypeClass.getField("NOT_INITIALIZED").get(null);

            final Object mesh = meshClass.getConstructor().newInstance();
            @SuppressWarnings("unchecked")
            final List<Object> points =
                    (List<Object>) meshClass.getMethod("getPoints").invoke(mesh);
            @SuppressWarnings("unchecked")
            final List<Object> edges =
                    (List<Object>) meshClass.getMethod("getEdges").invoke(mesh);
            final var pointCtor = pointClass.getConstructor(float.class, float.class);
            final var edgeCtor = edgeClass.getConstructor(int.class, int.class, edgeTypeClass);

            points.add(pointCtor.newInstance(0.0f, 0.0f));
            points.add(pointCtor.newInstance(10.0f, 0.0f));
            points.add(pointCtor.newInstance(10.0f, 10.0f));
            points.add(pointCtor.newInstance(0.0f, 10.0f));

            edges.add(edgeCtor.newInstance(0, 1, lockedType));
            edges.add(edgeCtor.newInstance(0, 2, autoType));
            edges.add(edgeCtor.newInstance(1, 2, normalType));
            edges.add(edgeCtor.newInstance(2, 3, userTriType));
            edges.add(edgeCtor.newInstance(1, 3, autoType));
            edges.add(edgeCtor.newInstance(3, 0, notInitType));

            final TextureAtlasMeshFastOps.OutlineSnapshot snapshot;
            try {
                snapshot = TextureAtlasMeshFastOps.extractOutlinesAndPoints(mesh);
            } catch (Throwable failure) {
                throw new AssertionError("extractOutlinesAndPoints failed", failure);
            }
            assertSame(points, snapshot.points());
            assertArrayEquals(new int[] {0, 1, 2, 3}, snapshot.fixedEdgeU());
            assertArrayEquals(new int[] {1, 2, 3, 0}, snapshot.fixedEdgeV());
            assertArrayEquals(new float[] {0f, 0f, 10f, 0f, 10f, 10f, 0f, 10f}, snapshot.positionsXY());
            assertEquals(1, snapshot.contours().size());
            final List<int[]> publicOutlines = TextureAtlasMeshFastOps.extractOutlines(mesh);
            assertNotNull(publicOutlines);
            assertEquals(1, publicOutlines.size());
            assertArrayEquals(snapshot.contours().get(0), publicOutlines.get(0));

            // All-AUTO_TRIANGULATION edges yield empty contours and empty fixed-edge arrays.
            edges.clear();
            edges.add(edgeCtor.newInstance(0, 1, autoType));
            edges.add(edgeCtor.newInstance(1, 2, autoType));
            final TextureAtlasMeshFastOps.OutlineSnapshot autoOnly;
            try {
                autoOnly = TextureAtlasMeshFastOps.extractOutlinesAndPoints(mesh);
            } catch (Throwable failure) {
                throw new AssertionError("extractOutlinesAndPoints failed on auto-only mesh", failure);
            }
            assertSame(points, autoOnly.points());
            assertTrue(autoOnly.contours().isEmpty());
            assertEquals(0, autoOnly.fixedEdgeU().length);
            assertEquals(0, autoOnly.fixedEdgeV().length);

            // Open non-auto edges yield empty contours while preserving fixed-edge order.
            edges.clear();
            edges.add(edgeCtor.newInstance(2, 3, normalType));
            edges.add(edgeCtor.newInstance(0, 1, lockedType));
            final TextureAtlasMeshFastOps.OutlineSnapshot openChain;
            try {
                openChain = TextureAtlasMeshFastOps.extractOutlinesAndPoints(mesh);
            } catch (Throwable failure) {
                throw new AssertionError("extractOutlinesAndPoints failed on open-chain mesh", failure);
            }
            assertTrue(openChain.contours().isEmpty());
            assertArrayEquals(new int[] {2, 0}, openChain.fixedEdgeU());
            assertArrayEquals(new int[] {3, 1}, openChain.fixedEdgeV());
        }
    }

    @Test
    void meshFastOpsExactHandlesCoverIncidentTablePriorityUpgradeAndApplyPrepared(@TempDir final Path tempDir)
            throws Exception {
        try (URLClassLoader loader = compileSyntheticMeshHost(tempDir, false)) {
            final Class<?> meshClass = loader.loadClass("com.live2d.graphics3d.editableMesh.GEditableMesh2");
            final Class<?> pointClass = loader.loadClass("com.live2d.graphics3d.editableMesh.MPoint2");
            final Class<?> edgeClass = loader.loadClass("com.live2d.graphics3d.editableMesh.MEdge");
            final Class<?> edgeTypeClass = loader.loadClass("com.live2d.graphics3d.editableMesh.MEdge$EdgeType");
            final Object autoType = edgeTypeClass.getField("AUTO_TRIANGULATION").get(null);
            final Object lockedType = edgeTypeClass.getField("LOCKED").get(null);
            final Object notInitType = edgeTypeClass.getField("NOT_INITIALIZED").get(null);

            final Object mesh = meshClass.getConstructor().newInstance();
            @SuppressWarnings("unchecked")
            final List<Object> points =
                    (List<Object>) meshClass.getMethod("getPoints").invoke(mesh);
            @SuppressWarnings("unchecked")
            final List<Object> edges =
                    (List<Object>) meshClass.getMethod("getEdges").invoke(mesh);
            final var pointCtor = pointClass.getConstructor(float.class, float.class);
            final var edgeCtor = edgeClass.getConstructor(int.class, int.class, edgeTypeClass);

            points.add(pointCtor.newInstance(0.0f, 0.0f));
            points.add(pointCtor.newInstance(10.0f, 0.0f));
            points.add(pointCtor.newInstance(5.0f, 10.0f));
            points.add(pointCtor.newInstance(15.0f, 10.0f));

            final Object lowPriorityEdge = edgeCtor.newInstance(0, 1, notInitType);
            final Object lockedEdge = edgeCtor.newInstance(1, 2, lockedType);
            final Object staleAutoEdge = edgeCtor.newInstance(0, 3, autoType);
            edges.add(lowPriorityEdge);
            edges.add(lockedEdge);
            edges.add(staleAutoEdge);

            final int[][] incident =
                    TextureAtlasMeshFastOps.buildIncidentEdgeTable(points, List.of(lowPriorityEdge, lockedEdge));
            assertArrayEquals(new int[] {0}, incident[0]);
            assertArrayEquals(new int[] {0, 1}, incident[1]);
            assertArrayEquals(new int[] {1}, incident[2]);
            assertArrayEquals(new int[0], incident[3]);

            assertTrue(TextureAtlasMeshFastOps.mergeTrianglesAfterClear(mesh, new int[][] {{0, 1, 2}}));
            final Method getType = edgeClass.getMethod("getType");
            final Method getIndex1 = edgeClass.getMethod("getIndex1");
            final Method getIndex2 = edgeClass.getMethod("getIndex2");
            assertEquals(3, edges.size());
            assertSame(autoType, getType.invoke(edges.get(0)), "NOT_INITIALIZED edge must upgrade to AUTO");
            assertSame(lockedType, getType.invoke(edges.get(1)), "LOCKED edge must preserve priority");
            assertEquals(0, getIndex1.invoke(edges.get(2)));
            assertEquals(2, getIndex2.invoke(edges.get(2)));
            assertSame(autoType, getType.invoke(edges.get(2)));

            final Field versionField = meshClass.getDeclaredField("_edge_edit_version");
            versionField.setAccessible(true);
            assertEquals(3, versionField.getInt(mesh));

            final int[] cached = {0, 1, 2};
            assertTrue(TextureAtlasMeshFastOps.applyPrepared(mesh, cached, new int[] {0, 1, 1, 2, 0, 2}, 3));
            assertSame(cached, meshClass.getMethod("getCached_indices$core").invoke(mesh));
            assertEquals(6, versionField.getInt(mesh));
        }
    }

    @Test
    void hostBindingFailureFallsBackCleanly(@TempDir final Path tempDir) throws Exception {
        try (URLClassLoader brokenLoader = compileSyntheticMeshHost(tempDir, true)) {
            final Class<?> brokenMeshClass =
                    brokenLoader.loadClass("com.live2d.graphics3d.editableMesh.GEditableMesh2");
            final Object brokenMesh = brokenMeshClass.getConstructor().newInstance();

            assertNull(TextureAtlasMeshFastOps.extractOutlines(brokenMesh));
            assertFalse(TextureAtlasMeshFastOps.mergeTrianglesAfterClear(brokenMesh, new int[0][]));
            assertFalse(TextureAtlasMeshFastOps.applyPrepared(brokenMesh, new int[0], new int[0], 0));

            final var runCheck = MethodHandles.lookup()
                    .findStatic(
                            TextureAtlasLoadingOptimizationTest.class,
                            "verifyUnreviewedPreloadFallback",
                            MethodType.methodType(void.class, Object.class));
            EventQueue.invokeAndWait(() -> {
                try {
                    TextureAtlasLoading.run(brokenMesh, runCheck);
                } catch (Throwable failure) {
                    throw new RuntimeException(failure);
                }
            });
        }
    }

    @SuppressWarnings("unused")
    private static void verifyUnreviewedPreloadFallback(final Object brokenMesh) {
        TextureAtlasParallelMeshes.preload(Map.of("img", List.of(brokenMesh)), brokenMesh.getClass());
        assertFalse(TextureAtlasLoading.meshBatch().isPrepared(brokenMesh));
        assertFalse(TextureAtlasParallelMeshes.tryApplyPrepared(brokenMesh));
    }

    @Test
    void sharedElasticPoolsReuseWorkersPerClassLoaderStayIsolatedAndReclaimIdleThreads() throws Exception {
        final ClassLoader loaderA = new ClassLoader(getClass().getClassLoader()) {};
        final ClassLoader loaderB = new ClassLoader(getClass().getClassLoader()) {};

        final ThreadPoolExecutor previewA1 = TextureAtlasPreviewImages.sharedPoolFor(loaderA);
        final ThreadPoolExecutor previewA2 = TextureAtlasPreviewImages.sharedPoolFor(loaderA);
        final ThreadPoolExecutor previewB = TextureAtlasPreviewImages.sharedPoolFor(loaderB);
        final ThreadPoolExecutor meshA1 = TextureAtlasParallelMeshes.sharedPoolFor(loaderA);
        final ThreadPoolExecutor meshA2 = TextureAtlasParallelMeshes.sharedPoolFor(loaderA);
        final ThreadPoolExecutor meshB = TextureAtlasParallelMeshes.sharedPoolFor(loaderB);

        assertSame(previewA1, previewA2, "Preview pool must be reused per host ClassLoader");
        assertSame(meshA1, meshA2, "Mesh pool must be reused per host ClassLoader");
        assertTrue(previewA1 != meshA1, "Preview and mesh pools must remain physically isolated");
        assertTrue(previewA1 != previewB, "Distinct host ClassLoaders must get distinct preview pools");
        assertTrue(meshA1 != meshB, "Distinct host ClassLoaders must get distinct mesh pools");

        assertTrue(previewA1.allowsCoreThreadTimeOut(), "Preview pool must allow core thread timeout");
        assertTrue(meshA1.allowsCoreThreadTimeOut(), "Mesh pool must allow core thread timeout");
        assertTrue(previewA1.getKeepAliveTime(TimeUnit.NANOSECONDS) > 0);
        assertTrue(meshA1.getKeepAliveTime(TimeUnit.NANOSECONDS) > 0);
        assertTrue(previewA1.getMaximumPoolSize() >= 2 && previewA1.getMaximumPoolSize() <= 4);
        assertTrue(meshA1.getMaximumPoolSize() >= 2 && meshA1.getMaximumPoolSize() <= 12);

        final Thread previewWorker = previewA1.submit(Thread::currentThread).get(5, TimeUnit.SECONDS);
        final Thread meshWorker = meshA1.submit(Thread::currentThread).get(5, TimeUnit.SECONDS);
        assertTrue(previewWorker.isDaemon(), "Preview worker must be daemon");
        assertTrue(meshWorker.isDaemon(), "Mesh worker must be daemon");
        assertTrue(previewWorker.getName().startsWith("turboism-texture-atlas-preview-"));
        assertTrue(meshWorker.getName().startsWith("turboism-texture-atlas-mesh-"));
        assertSame(loaderA, previewWorker.getContextClassLoader());
        assertSame(loaderA, meshWorker.getContextClassLoader());

        // Closing per-session batches must not shut down the shared pools.
        try (TextureAtlasPreviewImages previewSession = new TextureAtlasPreviewImages();
                TextureAtlasParallelMeshes meshSession = new TextureAtlasParallelMeshes()) {
            assertNotNull(previewSession);
            assertNotNull(meshSession);
        }
        assertFalse(previewA1.isShutdown(), "Closing preview session must not shut down shared pool");
        assertFalse(meshA1.isShutdown(), "Closing mesh session must not shut down shared pool");

        // Verify idle timeout reclamation on short-lived elastic pools.
        final ThreadPoolExecutor shortPreview =
                TextureAtlasPreviewImages.createSharedPool(loaderA, Duration.ofMillis(40));
        final ThreadPoolExecutor shortMesh =
                TextureAtlasParallelMeshes.createSharedPool(loaderA, Duration.ofMillis(40));
        try {
            shortPreview.submit(() -> {}).get(5, TimeUnit.SECONDS);
            shortMesh.submit(() -> {}).get(5, TimeUnit.SECONDS);
            final long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(3);
            while ((shortPreview.getPoolSize() > 0 || shortMesh.getPoolSize() > 0) && System.nanoTime() < deadline) {
                Thread.sleep(20);
            }
            assertEquals(0, shortPreview.getPoolSize(), "Idle preview workers must be reclaimed after timeout");
            assertEquals(0, shortMesh.getPoolSize(), "Idle mesh workers must be reclaimed after timeout");
        } finally {
            shortPreview.shutdownNow();
            shortMesh.shutdownNow();
        }
    }

    @Test
    void lazyProgressDialogSkipsBelowThresholdOpensAtThresholdAndAvoidsToolkitSyncAndTimers() throws Exception {
        // Verify bytecode contains no Toolkit.sync() or timer/polling calls.
        for (final String classResource : List.of(
                "dev/turboism/adapter/cubism/optimization/atlas/TextureAtlasLoading.class",
                "dev/turboism/adapter/cubism/optimization/atlas/TextureAtlasLoading$Session.class",
                "dev/turboism/adapter/cubism/optimization/atlas/TextureAtlasLoading$Progress.class")) {
            try (InputStream in = TextureAtlasLoading.class.getClassLoader().getResourceAsStream(classResource)) {
                assertNotNull(in, "Missing class resource: " + classResource);
                final List<String> calls = methodCalls(in.readAllBytes());
                assertFalse(
                        calls.stream().anyMatch(c -> c.contains("java/awt/Toolkit.sync()V")),
                        "Toolkit.sync() must not be called in " + classResource);
                assertFalse(
                        calls.stream().anyMatch(c -> c.startsWith("javax/swing/Timer.")),
                        "javax.swing.Timer must not be used in " + classResource);
                assertFalse(
                        calls.stream().anyMatch(c -> c.startsWith("java/util/Timer.")),
                        "java.util.Timer must not be used in " + classResource);
                assertFalse(
                        calls.stream().anyMatch(c -> c.contains("ScheduledExecutorService")),
                        "ScheduledExecutorService must not be used in " + classResource);
            }
        }

        if (GraphicsEnvironment.isHeadless()) {
            return;
        }

        final AtomicReference<JFrame> ownerRef = new AtomicReference<>();
        final AtomicReference<JDialog> observedDialog = new AtomicReference<>();
        final AtomicLong clockNanos = new AtomicLong(1_000_000_000L);
        final var fastInit = MethodHandles.lookup()
                .findStatic(
                        TextureAtlasLoadingOptimizationTest.class,
                        "runFastLayers",
                        MethodType.methodType(void.class, Object.class));
        final var slowInit = MethodHandles.lookup()
                .findStatic(
                        TextureAtlasLoadingOptimizationTest.class,
                        "runSlowLayers",
                        MethodType.methodType(void.class, Object.class));

        try {
            EventQueue.invokeAndWait(() -> {
                final JFrame owner = new JFrame("atlas-lazy-test");
                owner.setSize(200, 120);
                owner.setVisible(true);
                ownerRef.set(owner);

                try {
                    // 1. Fast open below SHOW_DELAY_NANOS: no JDialog created or shown.
                    final LazyDialogState fastState = new LazyDialogState(owner, clockNanos, observedDialog);
                    TextureAtlasLoading.run(fastState, fastInit, TextureAtlasLoading.SHOW_DELAY_NANOS, clockNanos::get);
                    assertNull(observedDialog.get(), "Fast open must not create or show a JDialog");
                    assertEquals(0, ownedDialogs(owner).size());

                    // 2. Slow open crossing SHOW_DELAY_NANOS on layerReady(): JDialog lazily created and disposed.
                    final LazyDialogState slowState = new LazyDialogState(owner, clockNanos, observedDialog);
                    TextureAtlasLoading.run(slowState, slowInit, TextureAtlasLoading.SHOW_DELAY_NANOS, clockNanos::get);
                    assertNotNull(observedDialog.get(), "Slow open must lazily show progress JDialog");
                    assertFalse(
                            observedDialog.get().isDisplayable(),
                            "Progress JDialog must be disposed after TextureAtlasLoading.run finishes");
                } catch (Throwable failure) {
                    throw new RuntimeException(failure);
                }
            });
        } finally {
            final JFrame owner = ownerRef.get();
            if (owner != null) {
                EventQueue.invokeAndWait(owner::dispose);
            }
        }
    }

    private record LazyDialogState(JFrame owner, AtomicLong clockNanos, AtomicReference<JDialog> observedDialog) {}

    @SuppressWarnings("unused")
    private static void runFastLayers(final Object rawState) {
        final LazyDialogState state = (LazyDialogState) rawState;
        for (int i = 0; i < 5; i++) {
            state.clockNanos().addAndGet(TimeUnit.MILLISECONDS.toNanos(20));
            TextureAtlasLoading.layerReady();
            assertEquals(0, ownedDialogs(state.owner()).size(), "Dialog must not appear below SHOW_DELAY_NANOS");
        }
    }

    @SuppressWarnings("unused")
    private static void runSlowLayers(final Object rawState) {
        final LazyDialogState state = (LazyDialogState) rawState;
        // Layer 1 at +50ms, Layer 2 at +150ms -> still below 250ms threshold.
        state.clockNanos().addAndGet(TimeUnit.MILLISECONDS.toNanos(50));
        TextureAtlasLoading.layerReady();
        assertEquals(0, ownedDialogs(state.owner()).size());
        state.clockNanos().addAndGet(TimeUnit.MILLISECONDS.toNanos(100));
        TextureAtlasLoading.layerReady();
        assertEquals(0, ownedDialogs(state.owner()).size());

        // Layer 3 at +250ms -> crosses SHOW_DELAY_NANOS, lazily opens modeless JDialog showing count 3.
        state.clockNanos().addAndGet(TimeUnit.MILLISECONDS.toNanos(100));
        TextureAtlasLoading.layerReady();
        final List<JDialog> dialogs = ownedDialogs(state.owner());
        assertEquals(1, dialogs.size(), "Exactly one progress JDialog should be lazily created");
        final JDialog dialog = dialogs.get(0);
        state.observedDialog().set(dialog);
        assertEquals(Dialog.ModalityType.MODELESS, dialog.getModalityType());
        assertTrue(dialog.isVisible());
        final JLabel label = findFirstLabel(dialog.getContentPane());
        assertNotNull(label);
        assertTrue(label.getText().contains("3"), "Initial label must reflect accumulated count 3: " + label.getText());

        // Layer 4 at +50ms (< REPAINT_INTERVAL) -> throttled, label unchanged.
        state.clockNanos().addAndGet(TimeUnit.MILLISECONDS.toNanos(50));
        TextureAtlasLoading.layerReady();
        assertTrue(
                label.getText().contains("3"), "Label must stay throttled below REPAINT_INTERVAL: " + label.getText());

        // Layer 5 at +100ms (>= REPAINT_INTERVAL) -> repainted with count 5.
        state.clockNanos().addAndGet(TimeUnit.MILLISECONDS.toNanos(100));
        TextureAtlasLoading.layerReady();
        assertTrue(label.getText().contains("5"), "Label must update after REPAINT_INTERVAL: " + label.getText());
    }

    private static List<JDialog> ownedDialogs(final Window owner) {
        final List<JDialog> dialogs = new ArrayList<>();
        for (final Window owned : owner.getOwnedWindows()) {
            if (owned instanceof JDialog dialog && dialog.isDisplayable()) {
                dialogs.add(dialog);
            }
        }
        return dialogs;
    }

    private static JLabel findFirstLabel(final Container root) {
        for (final Component child : root.getComponents()) {
            if (child instanceof JLabel label) {
                return label;
            }
            if (child instanceof Container nested) {
                final JLabel found = findFirstLabel(nested);
                if (found != null) return found;
            }
        }
        return null;
    }

    private static URLClassLoader compileSyntheticMeshHost(final Path root, final boolean wrongEdgeIndexSignature)
            throws Exception {
        final Path srcDir = root.resolve(wrongEdgeIndexSignature ? "broken-src" : "valid-src");
        final Path outDir = root.resolve(wrongEdgeIndexSignature ? "broken-classes" : "valid-classes");
        final Path pkgDir = srcDir.resolve("com/live2d/graphics3d/editableMesh");
        Files.createDirectories(pkgDir);
        Files.createDirectories(outDir);

        final String pointSrc = """
                package com.live2d.graphics3d.editableMesh;
                public final class MPoint2 {
                    private final float x;
                    private final float y;
                    public MPoint2(float x, float y) { this.x = x; this.y = y; }
                    public float getX() { return x; }
                    public float getY() { return y; }
                }
                """;
        final String indexReturnType = wrongEdgeIndexSignature ? "long" : "int";
        final String edgePriorityMethod = OptimizationHostNames.EDGE_PRIORITY_METHOD;
        final String companionSimpleName = OptimizationHostNames.COMPANION_CLASS.substring(1);
        final String cwPatchMethod = OptimizationHostNames.CW_PATCH_METHOD;
        final String edgeSrc = """
                package com.live2d.graphics3d.editableMesh;
                public final class MEdge {
                    public enum EdgeType {
                        NOT_INITIALIZED((byte) 0),
                        AUTO_TRIANGULATION((byte) 1),
                        USER_TRIANGULATION((byte) 2),
                        NORMAL((byte) 3),
                        LOCKED((byte) 4);
                        private final byte priority;
                        EdgeType(byte priority) { this.priority = priority; }
                        public byte %s() { return priority; }
                    }
                    private final int index1;
                    private final int index2;
                    private final EdgeType type;
                    public MEdge(int index1, int index2, EdgeType type) {
                        this.index1 = index1;
                        this.index2 = index2;
                        this.type = type;
                    }
                    public %s getIndex1() { return index1; }
                    public int getIndex2() { return index2; }
                    public EdgeType getType() { return type; }
                }
                """.formatted(edgePriorityMethod, indexReturnType);
        final String meshSrc =
                """
                package com.live2d.graphics3d.editableMesh;
                import java.util.ArrayList;
                import java.util.List;
                public final class GEditableMesh2 {
                    public static final class %s {
                        public boolean %s() { return false; }
                    }
                    public static final %s Companion = new %s();
                    private final List<MPoint2> _points = new ArrayList<>();
                    private final List<MEdge> _edges = new ArrayList<>();
                    private int _edge_edit_version;
                    private int[] cachedIndices;
                    public List<MPoint2> getPoints() { return _points; }
                    public List<MEdge> getEdges() { return _edges; }
                    public void clearAutoTriangulation() {
                        _edges.removeIf(e -> e.getType() == MEdge.EdgeType.AUTO_TRIANGULATION);
                    }
                    public void setCached_indices$core(int[] indices) { this.cachedIndices = indices; }
                    public int[] getCached_indices$core() { return cachedIndices; }
                }
                """.formatted(companionSimpleName, cwPatchMethod, companionSimpleName, companionSimpleName);
        final Path pointFile = pkgDir.resolve("MPoint2.java");
        final Path edgeFile = pkgDir.resolve("MEdge.java");
        final Path meshFile = pkgDir.resolve("GEditableMesh2.java");
        Files.writeString(pointFile, pointSrc);
        Files.writeString(edgeFile, edgeSrc);
        Files.writeString(meshFile, meshSrc);

        final JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        assertNotNull(compiler, "System JavaCompiler must be available");
        final int rc = compiler.run(
                null,
                null,
                null,
                "-d",
                outDir.toString(),
                pointFile.toString(),
                edgeFile.toString(),
                meshFile.toString());
        assertEquals(0, rc, "Synthetic host compilation failed");
        return new URLClassLoader(new URL[] {outDir.toUri().toURL()}, ClassLoader.getPlatformClassLoader());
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
