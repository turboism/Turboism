package dev.turboism.adapter.cubism.optimization.atlas;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.optimization.OptimizationAtlasHostNames;
import java.awt.Component;
import java.awt.Container;
import java.awt.Dialog;
import java.awt.EventQueue;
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
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.JDialog;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JPanel;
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
    void sharedBoundedElasticPoolsAreReusedPerLoaderIsolatedAndSurviveSessionClose() throws Exception {
        final ClassLoader loaderA = new URLClassLoader(new URL[0], ClassLoader.getPlatformClassLoader());
        final ClassLoader loaderB = new URLClassLoader(new URL[0], ClassLoader.getPlatformClassLoader());
        try {
            final ThreadPoolExecutor previewA1 = TextureAtlasPreviewImages.sharedPool(loaderA);
            final ThreadPoolExecutor previewA2 = TextureAtlasPreviewImages.sharedPool(loaderA);
            final ThreadPoolExecutor previewB = TextureAtlasPreviewImages.sharedPool(loaderB);

            final ThreadPoolExecutor meshA1 = TextureAtlasParallelMeshes.sharedPool(loaderA);
            final ThreadPoolExecutor meshA2 = TextureAtlasParallelMeshes.sharedPool(loaderA);
            final ThreadPoolExecutor meshB = TextureAtlasParallelMeshes.sharedPool(loaderB);

            assertSame(previewA1, previewA2, "Preview pool must be reused for the same host ClassLoader");
            assertSame(meshA1, meshA2, "Mesh pool must be reused for the same host ClassLoader");
            assertNotSame(previewA1, meshA1, "Preview and mesh pools must remain physically isolated");
            assertNotSame(previewA1, previewB, "Distinct host ClassLoaders must use distinct preview pools");
            assertNotSame(meshA1, meshB, "Distinct host ClassLoaders must use distinct mesh pools");

            for (final ThreadPoolExecutor pool : List.of(previewA1, meshA1)) {
                assertTrue(pool.allowsCoreThreadTimeOut(), "Shared pool must reclaim idle core threads");
                assertTrue(
                        pool.getKeepAliveTime(TimeUnit.NANOSECONDS) > 0L,
                        "Shared pool must configure positive idle keep-alive");
                assertFalse(pool.isShutdown(), "Shared pool must stay active");
            }

            final AtomicReference<Thread> previewWorker = new AtomicReference<>();
            previewA1.submit(() -> previewWorker.set(Thread.currentThread())).get(5, TimeUnit.SECONDS);
            assertTrue(previewWorker.get().isDaemon());
            assertTrue(previewWorker.get().getName().startsWith("turboism-texture-atlas-preview-"));
            assertSame(loaderA, previewWorker.get().getContextClassLoader());

            final AtomicReference<Thread> meshWorker = new AtomicReference<>();
            meshA1.submit(() -> meshWorker.set(Thread.currentThread())).get(5, TimeUnit.SECONDS);
            assertTrue(meshWorker.get().isDaemon());
            assertTrue(meshWorker.get().getName().startsWith("turboism-texture-atlas-mesh-"));
            assertSame(loaderA, meshWorker.get().getContextClassLoader());

            final var noopInit = MethodHandles.lookup()
                    .findStatic(
                            TextureAtlasLoadingOptimizationTest.class,
                            "noopLoadingSession",
                            MethodType.methodType(void.class, Object.class));
            EventQueue.invokeAndWait(() -> {
                try {
                    TextureAtlasLoading.run(new Object(), noopInit);
                    TextureAtlasLoading.run(new Object(), noopInit);
                } catch (Throwable failure) {
                    throw new RuntimeException(failure);
                }
            });
            assertFalse(previewA1.isShutdown(), "Closing a session must not shut down the shared preview pool");
            assertFalse(meshA1.isShutdown(), "Closing a session must not shut down the shared mesh pool");
            assertFalse(TextureAtlasLoading.isInitializing());
        } finally {
            ((URLClassLoader) loaderA).close();
            ((URLClassLoader) loaderB).close();
        }
    }

    @SuppressWarnings("unused")
    private static void noopLoadingSession(final Object ignored) {
        TextureAtlasLoading.layerReady();
    }

    @Test
    void previewImagesReuseSharedPoolAcrossConsecutiveSessionsAndPopulateLayers(@TempDir final Path tempDir)
            throws Exception {
        try (URLClassLoader loader = compileSyntheticPreviewHost(tempDir)) {
            final Class<?> imgResClass = loader.loadClass("com.live2d.graphics.CImageResource");
            final Class<?> colorTypeClass =
                    loader.loadClass("com.live2d.graphics." + OptimizationAtlasHostNames.COLOR_TYPE_CLASS);
            final Class<?> layerClass = loader.loadClass("com.live2d.test.SyntheticPreviewLayer");
            final Object colorType = colorTypeClass.getConstructor().newInstance();

            final ThreadPoolExecutor sharedPool = TextureAtlasPreviewImages.sharedPool(loader);
            final int expectedWorkers = Math.min(
                    TextureAtlasPreviewImages.MAX_WORKERS_CAP,
                    Math.max(2, Runtime.getRuntime().availableProcessors() - 1));
            assertEquals(
                    expectedWorkers,
                    sharedPool.getMaximumPoolSize(),
                    "Preview pool must scale elastically up to MAX_WORKERS_CAP");

            final var runPreview = MethodHandles.lookup()
                    .findStatic(
                            TextureAtlasLoadingOptimizationTest.class,
                            "scheduleSyntheticPreviews",
                            MethodType.methodType(void.class, Object.class));

            for (int sessionIdx = 0; sessionIdx < 2; sessionIdx++) {
                final Object srcImage = imgResClass.getConstructor().newInstance();
                final Object layer1 = layerClass.getConstructor().newInstance();
                final Object layer2 = layerClass.getConstructor().newInstance();
                final CountDownLatch assignedLatch = new CountDownLatch(2);
                layerClass.getMethod("setAssignedLatch", CountDownLatch.class).invoke(layer1, assignedLatch);
                layerClass.getMethod("setAssignedLatch", CountDownLatch.class).invoke(layer2, assignedLatch);
                final PreviewSessionState state = new PreviewSessionState(srcImage, colorType, layer1, layer2, null);
                EventQueue.invokeAndWait(() -> {
                    try {
                        TextureAtlasLoading.run(state, runPreview);
                    } catch (Throwable failure) {
                        throw new RuntimeException(failure);
                    }
                });
                assertTrue(
                        assignedLatch.await(5, TimeUnit.SECONDS),
                        "Async preview callbacks must populate both layers on EDT");
                assertNotNull(layerClass.getMethod("getPreview").invoke(layer1), "layer1 preview must be assigned");
                assertNotNull(layerClass.getMethod("getPreview").invoke(layer2), "layer2 preview must be assigned");
                assertTrue(
                        (boolean) layerClass.getMethod("wasAssignedOnEdt").invoke(layer1),
                        "layer1 preview must be assigned on EDT");
                assertTrue(
                        (boolean) layerClass.getMethod("wasAssignedOnEdt").invoke(layer2),
                        "layer2 preview must be assigned on EDT");
                assertEquals(
                        1,
                        imgResClass.getMethod("getDecodeCount").invoke(srcImage),
                        "Duplicate preview requests for the same srcImage must be deduplicated within a session");
                final String decodeThread =
                        (String) imgResClass.getMethod("getLastDecodeThread").invoke(srcImage);
                assertTrue(
                        decodeThread != null && decodeThread.startsWith("turboism-texture-atlas-preview-"),
                        "Preview decode must run on shared preview worker thread: " + decodeThread);
                assertFalse(sharedPool.isShutdown(), "Shared preview pool must stay open after session " + sessionIdx);
            }
            assertSame(
                    sharedPool,
                    TextureAtlasPreviewImages.sharedPool(loader),
                    "Consecutive sessions must keep reusing the same shared preview pool");
            assertTrue(
                    sharedPool.getTaskCount() >= 2L, "Shared preview pool must have accepted tasks from both sessions");
        } finally {
            TextureAtlasPreviewImages.cancelActiveAsyncSession();
        }
    }

    @Test
    void asyncPreviewDoesNotBlockRunAndTriggersRepaintOnEdt(@TempDir final Path tempDir) throws Exception {
        final AtomicReference<JDialog> dialogRef = new AtomicReference<>();
        try (URLClassLoader loader = compileSyntheticPreviewHost(tempDir)) {
            final Class<?> imgResClass = loader.loadClass("com.live2d.graphics.CImageResource");
            final Class<?> colorTypeClass =
                    loader.loadClass("com.live2d.graphics." + OptimizationAtlasHostNames.COLOR_TYPE_CLASS);
            final Class<?> layerClass = loader.loadClass("com.live2d.test.SyntheticPreviewLayer");
            final Object colorType = colorTypeClass.getConstructor().newInstance();

            final CountDownLatch decodeStarted = new CountDownLatch(1);
            final CountDownLatch releaseDecode = new CountDownLatch(1);
            final CountDownLatch assignedLatch = new CountDownLatch(2);
            final AtomicInteger repaintCalls = new AtomicInteger();
            final AtomicInteger listRefreshCalls = new AtomicInteger();

            final Object srcImage = imgResClass.getConstructor().newInstance();
            imgResClass
                    .getMethod("setGate", CountDownLatch.class, CountDownLatch.class)
                    .invoke(srcImage, decodeStarted, releaseDecode);
            final Object layer1 = layerClass.getConstructor().newInstance();
            final Object layer2 = layerClass.getConstructor().newInstance();
            layerClass.getMethod("setAssignedLatch", CountDownLatch.class).invoke(layer1, assignedLatch);
            layerClass.getMethod("setAssignedLatch", CountDownLatch.class).invoke(layer2, assignedLatch);

            final var runPreview = MethodHandles.lookup()
                    .findStatic(
                            TextureAtlasLoadingOptimizationTest.class,
                            "scheduleSyntheticPreviews",
                            MethodType.methodType(void.class, Object.class));

            EventQueue.invokeAndWait(() -> {
                final JDialog dialog = new JDialog();
                final JPanel panel = new JPanel() {
                    @Override
                    public void repaint() {
                        repaintCalls.incrementAndGet();
                        super.repaint();
                    }
                };
                dialog.setContentPane(panel);
                dialog.setSize(120, 80);
                dialog.setVisible(true);
                dialogRef.set(dialog);
                final PreviewSessionState state = new PreviewSessionState(
                        srcImage, colorType, layer1, layer2, panel, listRefreshCalls::incrementAndGet);
                try {
                    TextureAtlasLoading.run(state, runPreview);
                } catch (Throwable failure) {
                    throw new RuntimeException(failure);
                }
                assertFalse(TextureAtlasLoading.isInitializing());
            });

            // run() returned immediately while the worker is still gated on releaseDecode.
            assertTrue(decodeStarted.await(5, TimeUnit.SECONDS), "Worker should have started decoding");
            assertNull(layerClass.getMethod("getPreview").invoke(layer1), "layer1 must still be null before release");
            assertNotNull(TextureAtlasPreviewImages.activeAsyncSessionForTest());

            final int repaintsBefore = repaintCalls.get();
            releaseDecode.countDown();

            assertTrue(assignedLatch.await(5, TimeUnit.SECONDS), "Previews must backfill after worker completes");
            assertTrue(
                    TextureAtlasPreviewImages.awaitActiveAsyncSessionForTest(5, TimeUnit.SECONDS),
                    "Async session must complete and clean up");
            EventQueue.invokeAndWait(() -> {});
            assertNotNull(layerClass.getMethod("getPreview").invoke(layer1));
            assertNotNull(layerClass.getMethod("getPreview").invoke(layer2));
            assertTrue(repaintCalls.get() > repaintsBefore, "Backfill must trigger incremental repaint on panel");
            assertEquals(
                    1,
                    listRefreshCalls.get(),
                    "Completed async backfill must refresh the host model-image list once on EDT");
            assertNull(
                    TextureAtlasPreviewImages.activeAsyncSessionForTest(),
                    "Completed async preview session must clear active reference");
        } finally {
            TextureAtlasPreviewImages.cancelActiveAsyncSession();
            final JDialog dialog = dialogRef.get();
            if (dialog != null) {
                EventQueue.invokeAndWait(dialog::dispose);
            }
        }
    }

    @Test
    void asyncPreviewCancelsOnSameModelSupersedeInterruptsWorkersAndIsolatesConcurrentWindows(
            @TempDir final Path tempDir) throws Exception {
        final AtomicReference<JDialog> dialogARef = new AtomicReference<>();
        final AtomicReference<JDialog> dialogBRef = new AtomicReference<>();
        try (URLClassLoader loader = compileSyntheticPreviewHost(tempDir)) {
            final Class<?> imgResClass = loader.loadClass("com.live2d.graphics.CImageResource");
            final Class<?> colorTypeClass =
                    loader.loadClass("com.live2d.graphics." + OptimizationAtlasHostNames.COLOR_TYPE_CLASS);
            final Class<?> layerClass = loader.loadClass("com.live2d.test.SyntheticPreviewLayer");
            final Object colorType = colorTypeClass.getConstructor().newInstance();

            final var runPreview = MethodHandles.lookup()
                    .findStatic(
                            TextureAtlasLoadingOptimizationTest.class,
                            "scheduleSyntheticPreviews",
                            MethodType.methodType(void.class, Object.class));

            // Case 1: Reopening the SAME model/window cancels & interrupts the prior worker.
            final CountDownLatch firstStarted = new CountDownLatch(1);
            final CountDownLatch firstInterrupted = new CountDownLatch(1);
            final CountDownLatch releaseFirst = new CountDownLatch(1);
            final Object firstSrc = imgResClass.getConstructor().newInstance();
            imgResClass
                    .getMethod("setGate", CountDownLatch.class, CountDownLatch.class, CountDownLatch.class)
                    .invoke(firstSrc, firstStarted, releaseFirst, firstInterrupted);
            final Object firstLayer1 = layerClass.getConstructor().newInstance();
            final Object firstLayer2 = layerClass.getConstructor().newInstance();

            final Object secondSrc = imgResClass.getConstructor().newInstance();
            final Object secondLayer1 = layerClass.getConstructor().newInstance();
            final Object secondLayer2 = layerClass.getConstructor().newInstance();
            final CountDownLatch secondAssigned = new CountDownLatch(2);
            layerClass.getMethod("setAssignedLatch", CountDownLatch.class).invoke(secondLayer1, secondAssigned);
            layerClass.getMethod("setAssignedLatch", CountDownLatch.class).invoke(secondLayer2, secondAssigned);

            final PreviewSessionState sharedModel =
                    new PreviewSessionState(firstSrc, colorType, firstLayer1, firstLayer2, null);
            EventQueue.invokeAndWait(() -> {
                try {
                    TextureAtlasLoading.run(sharedModel, runPreview);
                } catch (Throwable failure) {
                    throw new RuntimeException(failure);
                }
            });
            assertTrue(firstStarted.await(5, TimeUnit.SECONDS));

            // Re-running on the same model instance supersedes and interrupts the prior session without releasing gate.
            sharedModel.update(secondSrc, secondLayer1, secondLayer2);
            EventQueue.invokeAndWait(() -> {
                try {
                    TextureAtlasLoading.run(sharedModel, runPreview);
                } catch (Throwable failure) {
                    throw new RuntimeException(failure);
                }
            });
            assertTrue(
                    firstInterrupted.await(5, TimeUnit.SECONDS),
                    "Superseding the same model must interrupt the previous running worker thread");
            assertTrue(secondAssigned.await(5, TimeUnit.SECONDS), "Second session previews must complete");
            EventQueue.invokeAndWait(() -> {});
            assertNull(
                    layerClass.getMethod("getPreview").invoke(firstLayer1),
                    "Superseded session must not backfill stale layer1");
            assertNull(
                    layerClass.getMethod("getPreview").invoke(firstLayer2),
                    "Superseded session must not backfill stale layer2");
            assertNotNull(layerClass.getMethod("getPreview").invoke(secondLayer1));
            assertNotNull(layerClass.getMethod("getPreview").invoke(secondLayer2));

            // Case 2: Two independent atlas windows stay isolated; closing window A interrupts only window A.
            final CountDownLatch startedA = new CountDownLatch(1);
            final CountDownLatch interruptedA = new CountDownLatch(1);
            final CountDownLatch releaseA = new CountDownLatch(1);
            final Object srcA = imgResClass.getConstructor().newInstance();
            imgResClass
                    .getMethod("setGate", CountDownLatch.class, CountDownLatch.class, CountDownLatch.class)
                    .invoke(srcA, startedA, releaseA, interruptedA);
            final Object layerA1 = layerClass.getConstructor().newInstance();
            final Object layerA2 = layerClass.getConstructor().newInstance();

            final CountDownLatch startedB = new CountDownLatch(1);
            final CountDownLatch releaseB = new CountDownLatch(1);
            final CountDownLatch assignedB = new CountDownLatch(2);
            final Object srcB = imgResClass.getConstructor().newInstance();
            imgResClass
                    .getMethod("setGate", CountDownLatch.class, CountDownLatch.class)
                    .invoke(srcB, startedB, releaseB);
            final Object layerB1 = layerClass.getConstructor().newInstance();
            final Object layerB2 = layerClass.getConstructor().newInstance();
            layerClass.getMethod("setAssignedLatch", CountDownLatch.class).invoke(layerB1, assignedB);
            layerClass.getMethod("setAssignedLatch", CountDownLatch.class).invoke(layerB2, assignedB);

            final AtomicReference<PreviewSessionState> stateARef = new AtomicReference<>();
            final AtomicReference<PreviewSessionState> stateBRef = new AtomicReference<>();

            EventQueue.invokeAndWait(() -> {
                final JDialog dialogA = new JDialog();
                final JPanel panelA = new JPanel();
                dialogA.setContentPane(panelA);
                dialogA.setSize(120, 80);
                dialogA.setVisible(true);
                dialogARef.set(dialogA);
                final PreviewSessionState stateA = new PreviewSessionState(srcA, colorType, layerA1, layerA2, panelA);
                stateARef.set(stateA);

                final JDialog dialogB = new JDialog();
                final JPanel panelB = new JPanel();
                dialogB.setContentPane(panelB);
                dialogB.setSize(120, 80);
                dialogB.setVisible(true);
                dialogBRef.set(dialogB);
                final PreviewSessionState stateB = new PreviewSessionState(srcB, colorType, layerB1, layerB2, panelB);
                stateBRef.set(stateB);

                try {
                    TextureAtlasLoading.run(stateA, runPreview);
                    TextureAtlasLoading.run(stateB, runPreview);
                } catch (Throwable failure) {
                    throw new RuntimeException(failure);
                }
            });
            assertTrue(startedA.await(5, TimeUnit.SECONDS), "Window A worker should start");
            assertTrue(startedB.await(5, TimeUnit.SECONDS), "Window B worker should start");
            assertEquals(
                    2,
                    TextureAtlasPreviewImages.activeAsyncSessionCountForTest(),
                    "Opening window B must not cancel window A's active async preview session");
            assertNotNull(TextureAtlasPreviewImages.activeAsyncSessionForTest(stateARef.get()));
            assertNotNull(TextureAtlasPreviewImages.activeAsyncSessionForTest(stateBRef.get()));

            // Closing window A must cancel and interrupt ONLY window A's worker.
            EventQueue.invokeAndWait(() -> dialogARef.get().dispose());
            assertTrue(
                    interruptedA.await(5, TimeUnit.SECONDS),
                    "Closing window A must interrupt its running preview worker thread");
            EventQueue.invokeAndWait(() -> {});
            assertNull(
                    TextureAtlasPreviewImages.activeAsyncSessionForTest(stateARef.get()),
                    "Window A session must be cleared on window close");
            assertNotNull(
                    TextureAtlasPreviewImages.activeAsyncSessionForTest(stateBRef.get()),
                    "Window B session must stay active after window A closes");

            // Release window B and confirm its previews complete cleanly.
            releaseB.countDown();
            assertTrue(assignedB.await(5, TimeUnit.SECONDS), "Window B previews must still backfill");
            assertTrue(TextureAtlasPreviewImages.awaitActiveAsyncSessionForTest(5, TimeUnit.SECONDS));
            EventQueue.invokeAndWait(() -> {});
            assertNull(
                    layerClass.getMethod("getPreview").invoke(layerA1), "Closed window A must skip preview backfill");
            assertNotNull(
                    layerClass.getMethod("getPreview").invoke(layerB1), "Independent window B must backfill layerB1");
            assertNotNull(
                    layerClass.getMethod("getPreview").invoke(layerB2), "Independent window B must backfill layerB2");
            assertEquals(0, TextureAtlasPreviewImages.activeAsyncSessionCountForTest());
        } finally {
            TextureAtlasPreviewImages.cancelActiveAsyncSession();
            for (final JDialog dialog : List.of(dialogARef.get(), dialogBRef.get())) {
                if (dialog != null && dialog.isDisplayable()) {
                    EventQueue.invokeAndWait(dialog::dispose);
                }
            }
        }
    }

    @Test
    void previewAndLoadingBytecodeUseExactHandlesAndNoTimersOrPaintImmediately() throws Exception {
        for (final String classResource : List.of(
                "dev/turboism/adapter/cubism/optimization/atlas/TextureAtlasPreviewImages.class",
                "dev/turboism/adapter/cubism/optimization/atlas/TextureAtlasPreviewImages$Host.class",
                "dev/turboism/adapter/cubism/optimization/atlas/TextureAtlasPreviewImages$UiAccessor.class")) {
            try (InputStream in =
                    TextureAtlasPreviewImages.class.getClassLoader().getResourceAsStream(classResource)) {
                assertNotNull(in, "Missing class resource: " + classResource);
                final List<String> calls = methodCalls(in.readAllBytes());
                assertFalse(
                        calls.stream().anyMatch(call -> call.startsWith("java/lang/invoke/MethodHandle.invoke(")),
                        "Must not use non-exact MethodHandle.invoke in " + classResource);
                assertFalse(
                        calls.stream().anyMatch(call -> call.contains("javax/swing/Timer")),
                        "Must not use javax.swing.Timer in " + classResource);
                assertFalse(
                        calls.stream().anyMatch(call -> call.contains("java/util/Timer")),
                        "Must not use java.util.Timer in " + classResource);
                assertFalse(
                        calls.stream().anyMatch(call -> call.contains("ScheduledExecutorService")),
                        "Must not use ScheduledExecutorService in " + classResource);
            }
        }
    }

    @Test
    void smallMeshesArePackedIntoCoarseParallelBatches() {
        final var rev = new TextureAtlasParallelMeshes.Revision(1, 1);

        // Fewer than SMALL_BATCH_MIN_MESHES with no large meshes -> skipped.
        final List<TextureAtlasParallelMeshes.Candidate> tiny = List.of(
                new TextureAtlasParallelMeshes.Candidate(new Object(), 12, rev),
                new TextureAtlasParallelMeshes.Candidate(new Object(), 10, rev),
                new TextureAtlasParallelMeshes.Candidate(new Object(), 8, rev));
        assertTrue(TextureAtlasParallelMeshes.packSmallBatches(tiny, true).isEmpty());
        // With large meshes present, even 3 small meshes pack into 1 batch.
        assertEquals(1, TextureAtlasParallelMeshes.packSmallBatches(tiny, false).size());

        // Small-only with 6 meshes of 12 points (72 points) splits across >= 2 batches for parallelism.
        final List<TextureAtlasParallelMeshes.Candidate> sixSmall = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            sixSmall.add(new TextureAtlasParallelMeshes.Candidate(new Object(), 12, rev));
        }
        final List<List<TextureAtlasParallelMeshes.Candidate>> splitBatches =
                TextureAtlasParallelMeshes.packSmallBatches(sixSmall, true);
        assertEquals(2, splitBatches.size(), "Small-only models must split into at least 2 parallel batches");
        assertEquals(
                6,
                splitBatches.stream().mapToInt(List::size).sum(),
                "All small meshes must be preserved across batches");

        // 40 small meshes of 20 points each -> capped by SMALL_BATCH_TARGET_POINTS (256) and SMALL_BATCH_MAX_MESHES
        // (16).
        final List<TextureAtlasParallelMeshes.Candidate> fortySmall = new ArrayList<>();
        for (int i = 0; i < 40; i++) {
            fortySmall.add(new TextureAtlasParallelMeshes.Candidate(new Object(), 20, rev));
        }
        final List<List<TextureAtlasParallelMeshes.Candidate>> coarseBatches =
                TextureAtlasParallelMeshes.packSmallBatches(fortySmall, true);
        assertTrue(
                coarseBatches.size() >= 3 && coarseBatches.size() <= 5,
                "Unexpected batch count: " + coarseBatches.size());
        assertEquals(40, coarseBatches.stream().mapToInt(List::size).sum());
        for (final List<TextureAtlasParallelMeshes.Candidate> batch : coarseBatches) {
            assertTrue(batch.size() <= TextureAtlasParallelMeshes.SMALL_BATCH_MAX_MESHES);
            final int batchPoints = batch.stream()
                    .mapToInt(TextureAtlasParallelMeshes.Candidate::pointCount)
                    .sum();
            assertTrue(batchPoints <= TextureAtlasParallelMeshes.SMALL_BATCH_TARGET_POINTS);
        }
    }

    public static final class PreviewSessionState implements TextureAtlasPreviewImages.UiHost {
        private Object srcImage;
        private final Object colorType;
        private Object layer1;
        private Object layer2;
        private final JPanel panel;
        private final Runnable onRefresh;

        PreviewSessionState(
                final Object srcImage,
                final Object colorType,
                final Object layer1,
                final Object layer2,
                final JPanel panel) {
            this(srcImage, colorType, layer1, layer2, panel, null);
        }

        PreviewSessionState(
                final Object srcImage,
                final Object colorType,
                final Object layer1,
                final Object layer2,
                final JPanel panel,
                final Runnable onRefresh) {
            this.srcImage = srcImage;
            this.colorType = colorType;
            this.layer1 = layer1;
            this.layer2 = layer2;
            this.panel = panel;
            this.onRefresh = onRefresh;
        }

        void update(final Object nextSrcImage, final Object nextLayer1, final Object nextLayer2) {
            this.srcImage = nextSrcImage;
            this.layer1 = nextLayer1;
            this.layer2 = nextLayer2;
        }

        @Override
        public Component atlasPanel() {
            return panel;
        }

        @Override
        public void refreshModelImageList() {
            if (onRefresh != null) {
                onRefresh.run();
            }
        }
    }

    @SuppressWarnings("unused")
    private static void scheduleSyntheticPreviews(final Object rawState) throws Throwable {
        final PreviewSessionState state = (PreviewSessionState) rawState;
        assertNull(TextureAtlasPreviewImages.acquireOrSchedule(state.layer1, state.srcImage, 16, 16, state.colorType));
        assertNull(TextureAtlasPreviewImages.acquireOrSchedule(state.layer2, state.srcImage, 16, 16, state.colorType));
    }

    private static URLClassLoader compileSyntheticPreviewHost(final Path root) throws Exception {
        final Path srcDir = root.resolve("preview-src");
        final Path outDir = root.resolve("preview-classes");
        final Path graphicsDir = srcDir.resolve("com/live2d/graphics");
        final Path testDir = srcDir.resolve("com/live2d/test");
        Files.createDirectories(graphicsDir);
        Files.createDirectories(testDir);
        Files.createDirectories(outDir);

        final String colorTypeName = OptimizationAtlasHostNames.COLOR_TYPE_CLASS;
        final Path colorTypeFile = graphicsDir.resolve(colorTypeName + ".java");
        final Path writableFile = graphicsDir.resolve("CWritableImage.java");
        final Path resourceFile = graphicsDir.resolve("CImageResource.java");
        final Path layerFile = testDir.resolve("SyntheticPreviewLayer.java");

        Files.writeString(colorTypeFile, """
                package com.live2d.graphics;
                public final class %s {}
                """.formatted(colorTypeName));
        Files.writeString(writableFile, """
                package com.live2d.graphics;
                import java.awt.image.BufferedImage;
                public final class CWritableImage {
                    private final BufferedImage image;
                    public CWritableImage(BufferedImage image) { this.image = image; }
                    public CWritableImage createScaled(int w, int h, %s colorType) {
                        return new CWritableImage(new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB));
                    }
                    public BufferedImage getJBufferedImage() { return image; }
                }
                """.formatted(colorTypeName));
        Files.writeString(resourceFile, """
                package com.live2d.graphics;
                import java.awt.image.BufferedImage;
                import java.util.concurrent.CountDownLatch;
                import java.util.concurrent.TimeUnit;
                import java.util.concurrent.atomic.AtomicInteger;
                public final class CImageResource {
                    private final AtomicInteger decodeCount = new AtomicInteger();
                    private volatile String lastDecodeThread;
                    private volatile CountDownLatch startedLatch;
                    private volatile CountDownLatch releaseLatch;
                    private volatile CountDownLatch interruptedLatch;
                    public void setGate(CountDownLatch started, CountDownLatch release) {
                        setGate(started, release, null);
                    }
                    public void setGate(CountDownLatch started, CountDownLatch release, CountDownLatch interrupted) {
                        this.startedLatch = started;
                        this.releaseLatch = release;
                        this.interruptedLatch = interrupted;
                    }
                    public CWritableImage getImage() {
                        decodeCount.incrementAndGet();
                        lastDecodeThread = Thread.currentThread().getName();
                        CountDownLatch started = this.startedLatch;
                        if (started != null) {
                            started.countDown();
                        }
                        CountDownLatch release = this.releaseLatch;
                        if (release != null) {
                            try {
                                release.await(5, TimeUnit.SECONDS);
                            } catch (InterruptedException interrupted) {
                                Thread.currentThread().interrupt();
                                CountDownLatch interruptedSignal = this.interruptedLatch;
                                if (interruptedSignal != null) {
                                    interruptedSignal.countDown();
                                }
                            }
                        }
                        return new CWritableImage(new BufferedImage(32, 32, BufferedImage.TYPE_INT_ARGB));
                    }
                    public int getDecodeCount() { return decodeCount.get(); }
                    public String getLastDecodeThread() { return lastDecodeThread; }
                }
                """);
        Files.writeString(layerFile, """
                package com.live2d.test;
                import com.live2d.graphics.CWritableImage;
                import java.awt.EventQueue;
                import java.util.concurrent.CountDownLatch;
                public final class SyntheticPreviewLayer {
                    private volatile CWritableImage preview;
                    private volatile boolean assignedOnEdt;
                    private volatile CountDownLatch assignedLatch;
                    public void setAssignedLatch(CountDownLatch latch) { this.assignedLatch = latch; }
                    public void setPreviewImg$cubism(CWritableImage preview) {
                        this.preview = preview;
                        this.assignedOnEdt = EventQueue.isDispatchThread();
                        CountDownLatch latch = this.assignedLatch;
                        if (latch != null) {
                            latch.countDown();
                        }
                    }
                    public CWritableImage getPreview() { return preview; }
                    public boolean wasAssignedOnEdt() { return assignedOnEdt; }
                }
                """);

        final JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        assertNotNull(compiler, "System JavaCompiler must be available");
        final int rc = compiler.run(
                null,
                null,
                null,
                "-d",
                outDir.toString(),
                colorTypeFile.toString(),
                writableFile.toString(),
                resourceFile.toString(),
                layerFile.toString());
        assertEquals(0, rc, "Synthetic preview host compilation failed");
        return new URLClassLoader(new URL[] {outDir.toUri().toURL()}, ClassLoader.getPlatformClassLoader());
    }

    @Test
    void lazyProgressDialogSkipsFastOpensAndShowsThrottledDialogPastDelayThreshold() throws Exception {
        final AtomicLong clock = new AtomicLong(1_000_000_000L);
        TextureAtlasLoading.setNanoClockForTest(clock::get);
        final AtomicReference<JFrame> ownerRef = new AtomicReference<>();
        try {
            final var fastInit = MethodHandles.lookup()
                    .findStatic(
                            TextureAtlasLoadingOptimizationTest.class,
                            "runFastOpenUnderDelay",
                            MethodType.methodType(void.class, Object.class));
            final var slowInit = MethodHandles.lookup()
                    .findStatic(
                            TextureAtlasLoadingOptimizationTest.class,
                            "runSlowOpenPastDelay",
                            MethodType.methodType(void.class, Object.class));

            EventQueue.invokeAndWait(() -> {
                final JFrame owner = new JFrame("Atlas Owner");
                owner.setSize(200, 120);
                owner.setVisible(true);
                ownerRef.set(owner);
                try {
                    final LazyDialogState fastState = new LazyDialogState(owner, clock);
                    TextureAtlasLoading.run(fastState, fastInit);
                    assertEquals(0, ownedDialogs(owner).size(), "Fast open must not create a JDialog");

                    final LazyDialogState slowState = new LazyDialogState(owner, clock);
                    TextureAtlasLoading.run(slowState, slowInit);
                    assertNotNull(slowState.shownDialog, "Slow open past delay must lazily create a JDialog");
                    assertFalse(
                            slowState.shownDialog.isDisplayable(),
                            "Lazily created JDialog must be disposed when run() exits");
                    assertFalse(slowState.shownDialog.isVisible());
                } catch (Throwable failure) {
                    throw new RuntimeException(failure);
                }
            });

            // Verify TextureAtlasLoading and its nested Progress class do not call Toolkit.sync() or timers.
            for (final String classResource : List.of(
                    "dev/turboism/adapter/cubism/optimization/atlas/TextureAtlasLoading.class",
                    "dev/turboism/adapter/cubism/optimization/atlas/TextureAtlasLoading$Progress.class")) {
                try (InputStream in = TextureAtlasLoading.class.getClassLoader().getResourceAsStream(classResource)) {
                    assertNotNull(in, "Missing class resource: " + classResource);
                    final List<String> calls = methodCalls(in.readAllBytes());
                    assertFalse(
                            calls.stream().anyMatch(call -> call.contains("paintImmediately(")),
                            "Must not call paintImmediately() in " + classResource);
                    assertFalse(
                            calls.stream().anyMatch(call -> call.contains("java/awt/Toolkit.sync(")),
                            "Must not call Toolkit.sync() in " + classResource);
                    assertFalse(
                            calls.stream().anyMatch(call -> call.contains("javax/swing/Timer")),
                            "Must not use javax.swing.Timer in " + classResource);
                    assertFalse(
                            calls.stream().anyMatch(call -> call.contains("java/util/Timer")),
                            "Must not use java.util.Timer in " + classResource);
                    assertFalse(
                            calls.stream().anyMatch(call -> call.contains("ScheduledExecutorService")),
                            "Must not use ScheduledExecutorService in " + classResource);
                }
            }
        } finally {
            TextureAtlasLoading.resetNanoClockForTest();
            final JFrame owner = ownerRef.get();
            if (owner != null) {
                EventQueue.invokeAndWait(owner::dispose);
            }
        }
    }

    private static final class LazyDialogState {
        private final JFrame owner;
        private final AtomicLong clock;
        private JDialog shownDialog;

        private LazyDialogState(final JFrame owner, final AtomicLong clock) {
            this.owner = owner;
            this.clock = clock;
        }
    }

    @SuppressWarnings("unused")
    private static void runFastOpenUnderDelay(final Object rawState) {
        final LazyDialogState state = (LazyDialogState) rawState;
        state.clock.addAndGet(TimeUnit.MILLISECONDS.toNanos(100));
        TextureAtlasLoading.layerReady();
        assertEquals(0, ownedDialogs(state.owner).size());
        state.clock.addAndGet(TimeUnit.MILLISECONDS.toNanos(149));
        TextureAtlasLoading.layerReady();
        assertEquals(0, ownedDialogs(state.owner).size());
    }

    @SuppressWarnings("unused")
    private static void runSlowOpenPastDelay(final Object rawState) {
        final LazyDialogState state = (LazyDialogState) rawState;
        // Layers 1 and 2 finish before SHOW_DELAY_NANOS: no dialog yet.
        state.clock.addAndGet(TimeUnit.MILLISECONDS.toNanos(100));
        TextureAtlasLoading.layerReady();
        TextureAtlasLoading.layerReady();
        assertEquals(0, ownedDialogs(state.owner).size());

        // Layer 3 crosses SHOW_DELAY_NANOS: dialog lazily opens with count 3.
        state.clock.addAndGet(TimeUnit.MILLISECONDS.toNanos(150));
        TextureAtlasLoading.layerReady();
        final List<JDialog> dialogs = ownedDialogs(state.owner);
        assertEquals(1, dialogs.size(), "Dialog must open once delay threshold is reached");
        final JDialog dialog = dialogs.get(0);
        state.shownDialog = dialog;
        assertEquals(Dialog.ModalityType.MODELESS, dialog.getModalityType());
        assertTrue(dialog.isVisible());
        final JLabel label = findFirstLabel(dialog.getContentPane());
        assertNotNull(label);
        assertTrue(dialog.isShowing(), "Progress dialog must be showing during synchronous EDT initialization");
        assertTrue(label.getText().contains("3"), "Initial label must reflect completed count 3: " + label.getText());
        final int paintsAfterShow = TextureAtlasLoading.activeProgressPaintCountForTest();
        assertTrue(
                paintsAfterShow >= 1,
                "Progress dialog must flush an observable paint synchronously on initial show: " + paintsAfterShow);

        // Layer 4 within REPAINT_INTERVAL: throttled, label stays at 3 and no extra paint is flushed.
        state.clock.addAndGet(TimeUnit.MILLISECONDS.toNanos(50));
        TextureAtlasLoading.layerReady();
        assertTrue(label.getText().contains("3"), "Throttled update must keep count 3: " + label.getText());
        assertEquals(
                paintsAfterShow,
                TextureAtlasLoading.activeProgressPaintCountForTest(),
                "Throttled layer update must not flush redundant dialog paints");

        // Layer 5 past REPAINT_INTERVAL: updates to 5 and flushes paint synchronously during init.
        state.clock.addAndGet(TimeUnit.MILLISECONDS.toNanos(60));
        TextureAtlasLoading.layerReady();
        assertTrue(label.getText().contains("5"), "Unthrottled update must reflect count 5: " + label.getText());
        final int paintsAfterInterval = TextureAtlasLoading.activeProgressPaintCountForTest();
        assertTrue(
                paintsAfterInterval > paintsAfterShow,
                "Interval update must flush an observable paint during synchronous EDT init");

        // Step threshold: 16 rapid layers without clock advance update to 21 and flush paint.
        for (int i = 0; i < TextureAtlasLoading.PROGRESS_UPDATE_STEP; i++) {
            TextureAtlasLoading.layerReady();
        }
        assertTrue(label.getText().contains("21"), "Step-threshold update must reflect count 21: " + label.getText());
        assertTrue(
                TextureAtlasLoading.activeProgressPaintCountForTest() > paintsAfterInterval,
                "Step-threshold update must flush an observable paint during synchronous EDT init");
    }

    private static List<JDialog> ownedDialogs(final Window owner) {
        return Arrays.stream(owner.getOwnedWindows())
                .filter(JDialog.class::isInstance)
                .map(JDialog.class::cast)
                .filter(Window::isDisplayable)
                .toList();
    }

    private static JLabel findFirstLabel(final Container root) {
        for (final Component child : root.getComponents()) {
            if (child instanceof JLabel label) {
                return label;
            }
            if (child instanceof Container container) {
                final JLabel nested = findFirstLabel(container);
                if (nested != null) {
                    return nested;
                }
            }
        }
        return null;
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
        final String edgePriorityMethod = OptimizationAtlasHostNames.EDGE_PRIORITY_METHOD;
        final String companionSimpleName = OptimizationAtlasHostNames.COMPANION_CLASS.substring(1);
        final String cwPatchMethod = OptimizationAtlasHostNames.CW_PATCH_METHOD;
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
