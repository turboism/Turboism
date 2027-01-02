package dev.turboism.adapter.cubism.command;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.command.batch.BatchMediaExportCoordinator;
import dev.turboism.adapter.cubism.command.export.AnimatedGifExportPipeline;
import dev.turboism.adapter.cubism.command.export.Gif89aCodec;
import dev.turboism.adapter.cubism.command.export.MediaFrameExportPipeline;
import dev.turboism.runtime.exec.RuntimeThreads;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import javax.imageio.ImageIO;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.FieldVisitor;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

final class OffEdtMediaFrameExportPipelineTest {

    @TempDir
    Path tempDir;

    @Test
    void fastPngPipelineMatchesReferenceWritePngWithQualityPixelForPixelAcrossLayouts() throws Exception {
        final int width = 97;
        final int height = 73;
        final int[] imageTypes = {
            BufferedImage.TYPE_INT_ARGB,
            BufferedImage.TYPE_INT_RGB,
            BufferedImage.TYPE_4BYTE_ABGR,
            BufferedImage.TYPE_3BYTE_BGR,
            BufferedImage.TYPE_USHORT_565_RGB
        };
        final ExecutorService executor =
                RuntimeThreads.fixedLane(4, 64, RuntimeThreads.daemonThreads("turboism-test-parity"));
        try {
            final MediaFrameExportPipeline pipeline =
                    MediaFrameExportPipeline.create(executor, MediaFrameExportPipeline.DEFAULT_ENCODER, 4, false);
            final List<Path> pipelineFiles = new ArrayList<>();
            final List<Path> referenceFiles = new ArrayList<>();
            for (int i = 0; i < imageTypes.length; i++) {
                final BufferedImage source = createPatternImage(width, height, imageTypes[i], i * 17);
                final Path refFile = tempDir.resolve("ref_" + i + ".png");
                final Path fastFile = tempDir.resolve("fast_" + i + ".png");
                MediaFrameExportPipeline.writePngWithThreadLocalWriter(source, refFile, 100);

                pipeline.acquireSlot();
                final MediaFrameExportPipeline.FrameSnapshot snapshot =
                        MediaFrameExportPipeline.captureSnapshot(source);
                // Overwrite the source image immediately to prove the snapshot is decoupled from host buffer reuse.
                clearImage(source);
                pipeline.submitFrame(snapshot, fastFile, MediaFrameExportPipeline.DEFAULT_PNG_QUALITY, true);

                referenceFiles.add(refFile);
                pipelineFiles.add(fastFile);
            }
            pipeline.awaitAll();

            for (int i = 0; i < imageTypes.length; i++) {
                final BufferedImage expected =
                        ImageIO.read(referenceFiles.get(i).toFile());
                final BufferedImage actual = ImageIO.read(pipelineFiles.get(i).toFile());
                assertNotNull(expected);
                assertNotNull(actual);
                assertEquals(expected.getWidth(), actual.getWidth());
                assertEquals(expected.getHeight(), actual.getHeight());
                final int[] expectedPixels = expected.getRGB(0, 0, width, height, null, 0, width);
                final int[] actualPixels = actual.getRGB(0, 0, width, height, null, 0, width);
                assertArrayEquals(
                        expectedPixels, actualPixels, "Pixel mismatch for BufferedImage type=" + imageTypes[i]);
            }
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void nonDefaultQualityUsesThreadLocalPngWriterOffEdtWithExactPixelParity() throws Exception {
        final int width = 64;
        final int height = 64;
        final BufferedImage source = createPatternImage(width, height, BufferedImage.TYPE_INT_ARGB, 3);
        final Path refFile = tempDir.resolve("ref-q25.png");
        final Path outFile = tempDir.resolve("out-q25.png");
        MediaFrameExportPipeline.writePngWithThreadLocalWriter(source, refFile, 25);

        final AtomicBoolean encodedOnEdt = new AtomicBoolean(true);
        final ExecutorService executor =
                RuntimeThreads.fixedLane(2, 16, RuntimeThreads.daemonThreads("turboism-test-fallback"));
        try {
            final MediaFrameExportPipeline pipeline = MediaFrameExportPipeline.create(
                    executor,
                    (snapshot, targetFile, quality, useFastDefault, singleFrame) -> {
                        encodedOnEdt.set(SwingUtilities.isEventDispatchThread());
                        assertFalse(useFastDefault, "Non-default quality must route to PNGImageWriter fallback");
                        MediaFrameExportPipeline.encodeSnapshotToFile(
                                snapshot, targetFile, quality, useFastDefault, singleFrame);
                    },
                    2,
                    true);
            pipeline.acquireSlot();
            pipeline.submitFrame(MediaFrameExportPipeline.captureSnapshot(source), outFile, 25, false);
            pipeline.awaitAll();

            assertFalse(encodedOnEdt.get(), "Fallback PNGImageWriter encoding must run off the EDT");
            final BufferedImage expected = ImageIO.read(refFile.toFile());
            final BufferedImage actual = ImageIO.read(outFile.toFile());
            assertArrayEquals(
                    expected.getRGB(0, 0, width, height, null, 0, width),
                    actual.getRGB(0, 0, width, height, null, 0, width));
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void duplicateFrameCopiesChainEventDrivenAfterSourceWriteCompletes() throws Exception {
        final int width = 48;
        final int height = 48;
        final CountDownLatch allowSourceWrite = new CountDownLatch(1);
        final Path sourceFile = tempDir.resolve("frame_0000.png");
        final Path dup1 = tempDir.resolve("frame_0001.png");
        final Path dup2 = tempDir.resolve("frame_0002.png");

        final ExecutorService executor =
                RuntimeThreads.fixedLane(3, 32, RuntimeThreads.daemonThreads("turboism-test-dup"));
        try {
            final MediaFrameExportPipeline pipeline = MediaFrameExportPipeline.create(
                    executor,
                    (snapshot, targetFile, quality, useFastDefault, singleFrame) -> {
                        try {
                            assertTrue(allowSourceWrite.await(5, TimeUnit.SECONDS));
                        } catch (InterruptedException ex) {
                            Thread.currentThread().interrupt();
                            throw new IOException(ex);
                        }
                        MediaFrameExportPipeline.encodeSnapshotToFile(
                                snapshot, targetFile, quality, useFastDefault, singleFrame);
                    },
                    2,
                    false);
            final BufferedImage img = createPatternImage(width, height, BufferedImage.TYPE_INT_ARGB, 9);
            pipeline.acquireSlot();
            final CompletableFuture<Void> sourceFuture =
                    pipeline.submitFrame(MediaFrameExportPipeline.captureSnapshot(img), sourceFile, 100, true);
            final CompletableFuture<Void> dup1Future = pipeline.submitDuplicateCopy(sourceFuture, sourceFile, dup1);
            final CompletableFuture<Void> dup2Future = pipeline.submitDuplicateCopy(sourceFuture, sourceFile, dup2);

            assertFalse(dup1Future.isDone(), "Duplicate copy must wait for source frame completion");
            assertFalse(dup2Future.isDone(), "Duplicate copy must wait for source frame completion");
            allowSourceWrite.countDown();
            pipeline.awaitAll();

            final byte[] sourceBytes = Files.readAllBytes(sourceFile);
            assertArrayEquals(sourceBytes, Files.readAllBytes(dup1));
            assertArrayEquals(sourceBytes, Files.readAllBytes(dup2));
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void boundedBackpressureStressTestCapsPeakInFlightSnapshotsWithoutDeadlock() throws Exception {
        final int width = 512;
        final int height = 512;
        final int frameCount = 24;
        final int maxInFlight = 3;
        final AtomicInteger currentInFlight = new AtomicInteger();
        final AtomicInteger peakInFlight = new AtomicInteger();
        final AtomicInteger encodedCount = new AtomicInteger();
        final AtomicBoolean anyOnEdt = new AtomicBoolean(false);

        final ExecutorService executor =
                RuntimeThreads.fixedLane(4, 64, RuntimeThreads.daemonThreads("turboism-test-stress"));
        try {
            final MediaFrameExportPipeline pipeline = MediaFrameExportPipeline.create(
                    executor,
                    (snapshot, targetFile, quality, useFastDefault, singleFrame) -> {
                        if (SwingUtilities.isEventDispatchThread()) {
                            anyOnEdt.set(true);
                        }
                        final int active = currentInFlight.incrementAndGet();
                        peakInFlight.accumulateAndGet(active, Math::max);
                        try {
                            MediaFrameExportPipeline.encodeSnapshotToFile(
                                    snapshot, targetFile, quality, useFastDefault, singleFrame);
                            encodedCount.incrementAndGet();
                        } finally {
                            currentInFlight.decrementAndGet();
                        }
                    },
                    maxInFlight,
                    false);

            final BufferedImage reusableHostBuffer = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
            for (int i = 0; i < frameCount; i++) {
                fillPattern(reusableHostBuffer, i);
                final Path out = tempDir.resolve(String.format(Locale.ROOT, "stress_%04d.png", i));
                pipeline.acquireSlot();
                final MediaFrameExportPipeline.FrameSnapshot snapshot =
                        MediaFrameExportPipeline.captureSnapshot(reusableHostBuffer);
                pipeline.submitFrame(snapshot, out, 100, true);
            }
            pipeline.awaitAll();

            assertFalse(anyOnEdt.get(), "No frame encoding may run on EDT");
            assertEquals(frameCount, encodedCount.get());
            assertTrue(
                    peakInFlight.get() <= maxInFlight,
                    "Peak in-flight frames (" + peakInFlight.get() + ") exceeded Semaphore bound (" + maxInFlight
                            + ")");
            assertEquals(0, currentInFlight.get());

            // Spot-check first and last frame pixel integrity after reusableHostBuffer was mutated 24 times.
            final BufferedImage first =
                    ImageIO.read(tempDir.resolve("stress_0000.png").toFile());
            final BufferedImage last =
                    ImageIO.read(tempDir.resolve("stress_0023.png").toFile());
            assertEquals(pixelFor(0, 0, 0), first.getRGB(0, 0));
            assertEquals(pixelFor(0, 0, frameCount - 1), last.getRGB(0, 0));
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void midBatchFailureAbortsPipelineAndAwaitsWorkerQuiescenceBeforeReturning() throws Exception {
        final CountDownLatch slowWorkerStarted = new CountDownLatch(1);
        final CountDownLatch releaseSlowWorker = new CountDownLatch(1);
        final AtomicBoolean slowWorkerExited = new AtomicBoolean(false);

        final ExecutorService executor =
                RuntimeThreads.fixedLane(2, 16, RuntimeThreads.daemonThreads("turboism-test-abort"));
        try {
            final MediaFrameExportPipeline pipeline = MediaFrameExportPipeline.create(
                    executor,
                    (snapshot, targetFile, quality, useFastDefault, singleFrame) -> {
                        if (targetFile.getFileName().toString().equals("frame_0.png")) {
                            slowWorkerStarted.countDown();
                            try {
                                releaseSlowWorker.await(5, TimeUnit.SECONDS);
                            } catch (InterruptedException ignored) {
                                // expected when aborted
                            } finally {
                                slowWorkerExited.set(true);
                            }
                            return;
                        }
                        throw new IOException("Simulated disk full on frame_1");
                    },
                    2,
                    false);

            final BufferedImage img = createPatternImage(16, 16, BufferedImage.TYPE_INT_ARGB, 1);
            pipeline.acquireSlot();
            pipeline.submitFrame(
                    MediaFrameExportPipeline.captureSnapshot(img), tempDir.resolve("frame_0.png"), 100, true);
            assertTrue(slowWorkerStarted.await(5, TimeUnit.SECONDS));

            pipeline.acquireSlot();
            pipeline.submitFrame(
                    MediaFrameExportPipeline.captureSnapshot(img), tempDir.resolve("frame_1.png"), 100, true);

            assertThrows(IOException.class, pipeline::awaitAll);
            releaseSlowWorker.countDown();
            pipeline.abortAndAwaitQuiescence();
            assertTrue(slowWorkerExited.get(), "abortAndAwaitQuiescence must wait for active workers to exit");
            assertTrue(pipeline.isAborted());
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void markAbortedUnblocksProducerWaitingInAcquireSlotWhenQueuedTasksNeverRun() throws Exception {
        final CountDownLatch blockerEntered = new CountDownLatch(1);
        final CountDownLatch releaseBlocker = new CountDownLatch(1);
        final ExecutorService singleWorker =
                RuntimeThreads.fixedLane(1, 16, RuntimeThreads.daemonThreads("turboism-test-slot-abort"));
        try {
            singleWorker.submit(() -> {
                blockerEntered.countDown();
                try {
                    releaseBlocker.await(5, TimeUnit.SECONDS);
                } catch (InterruptedException ignored) {
                    Thread.currentThread().interrupt();
                }
            });
            assertTrue(blockerEntered.await(5, TimeUnit.SECONDS));

            final MediaFrameExportPipeline pipeline = MediaFrameExportPipeline.create(
                    singleWorker, (snapshot, targetFile, quality, useFastDefault, singleFrame) -> {}, 1, false);
            final BufferedImage img = createPatternImage(8, 8, BufferedImage.TYPE_INT_ARGB, 1);
            pipeline.acquireSlot();
            pipeline.submitFrame(
                    MediaFrameExportPipeline.captureSnapshot(img), tempDir.resolve("queued_0.png"), 100, true);

            final CompletableFuture<Throwable> acquireOutcome = CompletableFuture.supplyAsync(() -> {
                try {
                    pipeline.acquireSlot();
                    return null;
                } catch (Throwable failure) {
                    return failure;
                }
            });

            pipeline.markAborted(new IOException("External abort while slot exhausted"));
            final Throwable failure = acquireOutcome.get(5, TimeUnit.SECONDS);
            assertTrue(failure instanceof IOException, "Expected acquireSlot to unblock with IOException");
            pipeline.abortAndAwaitQuiescence();
        } finally {
            releaseBlocker.countDown();
            singleWorker.shutdownNow();
        }
    }

    @Test
    void concurrentSubmissionsDuringWorkerFailureAbortCleanlyWithoutDeadlock() throws Exception {
        final ExecutorService executor =
                RuntimeThreads.fixedLane(4, 64, RuntimeThreads.daemonThreads("turboism-test-race"));
        try {
            final MediaFrameExportPipeline pipeline = MediaFrameExportPipeline.create(
                    executor,
                    (snapshot, targetFile, quality, useFastDefault, singleFrame) -> {
                        if (targetFile.getFileName().toString().equals("race_0003.png")) {
                            throw new IOException("Simulated failure during active submission");
                        }
                    },
                    8,
                    false);
            final BufferedImage img = createPatternImage(8, 8, BufferedImage.TYPE_INT_ARGB, 2);
            final MediaFrameExportPipeline.FrameSnapshot snapshot = MediaFrameExportPipeline.captureSnapshot(img);

            assertThrows(
                    IOException.class,
                    () -> pipeline.runSequence(
                            64,
                            idx -> idx,
                            idx -> tempDir.resolve(String.format(Locale.ROOT, "race_%04d.png", idx)),
                            (sceneFrame, fallbackFile) -> snapshot,
                            100,
                            true));
            pipeline.abortAndAwaitQuiescence();
            assertTrue(pipeline.isAborted());
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void byteBudgetCalculationRespectsHighResolutionMemoryBounds() {
        final long budget128MiB = 128L * 1024L * 1024L;
        // 4K RGBA frame = 3840 * 2160 * 4 = 33,177,600 bytes (~31.6 MiB) -> max 4 in-flight frames
        assertEquals(4, MediaFrameExportPipeline.computeMaxInFlightSlots(3840, 2160, 8, budget128MiB));
        // 8K RGBA frame = 7680 * 4320 * 4 = 132,710,400 bytes -> clamped to minimum 1 slot
        assertEquals(1, MediaFrameExportPipeline.computeMaxInFlightSlots(7680, 4320, 8, budget128MiB));
        // Small frame capped by workerCount * 2
        assertEquals(8, MediaFrameExportPipeline.computeMaxInFlightSlots(64, 64, 4, budget128MiB));
    }

    @Test
    void pipelineAndMediaExecutorContainNoTimersOrThreadSleepPollingInBytecode() throws Exception {
        final Class<?>[] classesToInspect = {
            MediaFrameExportPipeline.class,
            AnimatedGifExportPipeline.class,
            Gif89aCodec.class,
            Class.forName("dev.turboism.adapter.cubism.command.export.Gif89aLzwEncoder"),
            Class.forName("dev.turboism.adapter.cubism.command.export.AnimatedGifExportCoordinator"),
            BatchMediaExportCoordinator.class,
            VerifiedMediaExportCommandExecutor.class
        };
        for (final Class<?> clazz : classesToInspect) {
            final String resource = "/" + clazz.getName().replace('.', '/') + ".class";
            final List<String> forbiddenReferences = new ArrayList<>();
            try (InputStream in = clazz.getResourceAsStream(resource)) {
                assertNotNull(in, "Missing class bytecode for " + clazz.getName());
                new ClassReader(in)
                        .accept(
                                new ClassVisitor(Opcodes.ASM9) {
                                    @Override
                                    public FieldVisitor visitField(
                                            final int access,
                                            final String name,
                                            final String descriptor,
                                            final String signature,
                                            final Object value) {
                                        checkType(descriptor, clazz.getSimpleName() + "." + name, forbiddenReferences);
                                        return null;
                                    }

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
                                                    final String mName,
                                                    final String mDesc,
                                                    final boolean isInterface) {
                                                if ("java/lang/Thread".equals(owner) && "sleep".equals(mName)) {
                                                    forbiddenReferences.add(
                                                            clazz.getSimpleName() + "." + name + " calls Thread.sleep");
                                                }
                                                checkType(
                                                        owner, clazz.getSimpleName() + "." + name, forbiddenReferences);
                                            }

                                            @Override
                                            public void visitTypeInsn(final int opcode, final String type) {
                                                checkType(
                                                        type, clazz.getSimpleName() + "." + name, forbiddenReferences);
                                            }
                                        };
                                    }
                                },
                                0);
            }
            assertTrue(
                    forbiddenReferences.isEmpty(),
                    "Forbidden timer or polling references found in " + clazz.getName() + ": " + forbiddenReferences);
        }
    }

    private static void checkType(final String typeOrDesc, final String site, final List<String> violations) {
        if (typeOrDesc == null) {
            return;
        }
        if (typeOrDesc.contains("javax/swing/Timer")
                || typeOrDesc.contains("java/util/Timer")
                || typeOrDesc.contains("ScheduledExecutorService")
                || typeOrDesc.contains("ScheduledThreadPoolExecutor")) {
            violations.add(site + " -> " + typeOrDesc);
        }
    }

    private static BufferedImage createPatternImage(
            final int width, final int height, final int imageType, final int seed) {
        final BufferedImage img = new BufferedImage(width, height, imageType);
        fillPattern(img, seed);
        return img;
    }

    private static void fillPattern(final BufferedImage img, final int seed) {
        final int w = img.getWidth();
        final int h = img.getHeight();
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                img.setRGB(x, y, pixelFor(x, y, seed));
            }
        }
    }

    private static int pixelFor(final int x, final int y, final int seed) {
        final int a = ((x * 3 + y * 5 + seed * 11) & 0xFF);
        final int r = ((x * 7 + seed * 13) & 0xFF);
        final int g = ((y * 11 + seed * 5) & 0xFF);
        final int b = (((x ^ y) + seed * 17) & 0xFF);
        return (a << 24) | (r << 16) | (g << 8) | b;
    }

    private static void clearImage(final BufferedImage img) {
        final int w = img.getWidth();
        final int h = img.getHeight();
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                img.setRGB(x, y, 0x00000000);
            }
        }
    }
}
