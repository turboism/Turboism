package dev.turboism.adapter.cubism.command;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.command.export.AnimatedGifExportPipeline;
import dev.turboism.adapter.cubism.command.export.MediaFrameExportPipeline;
import dev.turboism.runtime.exec.RuntimeThreads;
import dev.turboism.sdk.cubism.command.EditorAnimatedGifExportOptions;
import dev.turboism.sdk.cubism.command.EditorCommandResult;
import dev.turboism.sdk.cubism.command.EditorFileCommand;
import dev.turboism.sdk.cubism.command.EditorOverwritePolicy;
import dev.turboism.sdk.cubism.command.export.EditorSceneExportScope;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;
import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

final class OffEdtAnimatedGifExportPipelineTest {

    @TempDir
    Path tempDir;

    @Test
    void gif89aOptionsMatrixCoversTransparencyLoopColorCountDitherSupersamplingAndFrameOptimization() throws Exception {
        final ExecutorService executor =
                RuntimeThreads.fixedLane(4, 32, RuntimeThreads.daemonThreads("turboism-gif-matrix"));
        try {
            // 1. Transparent background + loop=true + colorCount=16 + dither=false
            final Path transparentGif = tempDir.resolve("transparent-loop.gif");
            final EditorAnimatedGifExportOptions transparentOpts = new EditorAnimatedGifExportOptions(
                    16, 16, 15.0, 0, 2, true, true, 80, 16, false, false, true, false);
            final AnimatedGifExportPipeline transparentPipe =
                    AnimatedGifExportPipeline.create(executor, AnimatedGifExportPipeline.DEFAULT_PREPROCESSOR, 2);
            transparentPipe.runSequence(
                    transparentGif,
                    16,
                    16,
                    15.0,
                    3,
                    transparentOpts,
                    idx -> idx,
                    frame -> captureTransparentFrame(16, 16, frame));

            final byte[] transparentBytes = Files.readAllBytes(transparentGif);
            assertEquals("GIF89a", new String(transparentBytes, 0, 6, StandardCharsets.US_ASCII));
            assertTrue(containsAscii(transparentBytes, "NETSCAPE2.0"), "loop=true must emit NETSCAPE2.0 extension");
            final List<BufferedImage> transparentFrames = readAllGifFrames(transparentBytes);
            assertEquals(3, transparentFrames.size());
            // Top-left quadrant is transparent (alpha == 0); bottom-right quadrant is opaque red/green/blue
            assertEquals(
                    0,
                    (transparentFrames.get(0).getRGB(2, 2) >>> 24) & 0xFF,
                    "transparent pixel must decode with alpha=0");
            assertEquals(
                    255,
                    (transparentFrames.get(0).getRGB(12, 12) >>> 24) & 0xFF,
                    "opaque pixel must decode with alpha=255");

            // 2. Opaque background + loop=false + colorCount=2 (monochrome)
            final Path opaqueNoLoopGif = tempDir.resolve("opaque-noloop.gif");
            final EditorAnimatedGifExportOptions opaqueOpts = new EditorAnimatedGifExportOptions(
                    16, 16, 15.0, 0, 1, false, false, 80, 2, false, false, false, false);
            final AnimatedGifExportPipeline opaquePipe =
                    AnimatedGifExportPipeline.create(executor, AnimatedGifExportPipeline.DEFAULT_PREPROCESSOR, 2);
            opaquePipe.runSequence(
                    opaqueNoLoopGif,
                    16,
                    16,
                    15.0,
                    2,
                    opaqueOpts,
                    idx -> idx,
                    frame -> captureTransparentFrame(16, 16, frame));

            final byte[] opaqueBytes = Files.readAllBytes(opaqueNoLoopGif);
            assertEquals("GIF89a", new String(opaqueBytes, 0, 6, StandardCharsets.US_ASCII));
            assertFalse(containsAscii(opaqueBytes, "NETSCAPE2.0"), "loop=false must omit NETSCAPE2.0 extension");
            final List<BufferedImage> opaqueFrames = readAllGifFrames(opaqueBytes);
            assertEquals(2, opaqueFrames.size());
            assertEquals(
                    255,
                    (opaqueFrames.get(0).getRGB(2, 2) >>> 24) & 0xFF,
                    "transparentBackground=false must decode opaque");

            // 3. Supersampling 2x -> 1x downsampling averages 2x2 black/white checkerboard to mid-gray
            final Path supersampledGif = tempDir.resolve("supersampled.gif");
            final EditorAnimatedGifExportOptions superOpts = new EditorAnimatedGifExportOptions(
                    8, 8, 12.0, 0, 0, false, true, 80, 64, false, true, false, false);
            final AnimatedGifExportPipeline superPipe =
                    AnimatedGifExportPipeline.create(executor, AnimatedGifExportPipeline.DEFAULT_PREPROCESSOR, 1);
            superPipe.runSequence(
                    supersampledGif, 8, 8, 12.0, 1, superOpts, idx -> idx, frame -> captureCheckerboard(16, 16));

            final List<BufferedImage> superFrames = readAllGifFrames(Files.readAllBytes(supersampledGif));
            assertEquals(1, superFrames.size());
            assertEquals(8, superFrames.get(0).getWidth());
            assertEquals(8, superFrames.get(0).getHeight());
            final int rgb = superFrames.get(0).getRGB(4, 4);
            final int r = (rgb >>> 16) & 0xFF;
            final int g = (rgb >>> 8) & 0xFF;
            final int b = rgb & 0xFF;
            assertTrue(
                    r >= 100 && r <= 160 && g >= 100 && g <= 160 && b >= 100 && b <= 160,
                    "2x black/white checkerboard should downsample to mid-gray, got rgb=(" + r + "," + g + "," + b
                            + ")");

            // 4. Dithering enabled vs disabled on smooth gradient with small palette (colorCount=8)
            final Path ditherOffGif = tempDir.resolve("dither-off.gif");
            final Path ditherOnGif = tempDir.resolve("dither-on.gif");
            final EditorAnimatedGifExportOptions ditherOffOpts = new EditorAnimatedGifExportOptions(
                    32, 32, 10.0, 0, 0, false, true, 80, 8, false, false, false, false);
            final EditorAnimatedGifExportOptions ditherOnOpts = new EditorAnimatedGifExportOptions(
                    32, 32, 10.0, 0, 0, false, true, 80, 8, true, false, false, false);
            AnimatedGifExportPipeline.create(executor, AnimatedGifExportPipeline.DEFAULT_PREPROCESSOR, 1)
                    .runSequence(
                            ditherOffGif,
                            32,
                            32,
                            10.0,
                            1,
                            ditherOffOpts,
                            idx -> idx,
                            frame -> captureGradient(32, 32, 0));
            AnimatedGifExportPipeline.create(executor, AnimatedGifExportPipeline.DEFAULT_PREPROCESSOR, 1)
                    .runSequence(
                            ditherOnGif,
                            32,
                            32,
                            10.0,
                            1,
                            ditherOnOpts,
                            idx -> idx,
                            frame -> captureGradient(32, 32, 0));
            final byte[] ditherOffBytes = Files.readAllBytes(ditherOffGif);
            final byte[] ditherOnBytes = Files.readAllBytes(ditherOnGif);
            assertEquals(1, readAllGifFrames(ditherOffBytes).size());
            assertEquals(1, readAllGifFrames(ditherOnBytes).size());
            assertFalse(
                    java.util.Arrays.equals(ditherOffBytes, ditherOnBytes),
                    "dither=true must affect quantized output on gradient");

            // 5. Frame optimization enabled vs disabled on mostly-static canvas with small moving square
            final Path optOffGif = tempDir.resolve("opt-off.gif");
            final Path optOnGif = tempDir.resolve("opt-on.gif");
            final EditorAnimatedGifExportOptions optOff = new EditorAnimatedGifExportOptions(
                    64, 64, 15.0, 0, 5, false, true, 80, 256, false, false, false, false);
            final EditorAnimatedGifExportOptions optOn = new EditorAnimatedGifExportOptions(
                    64, 64, 15.0, 0, 5, false, true, 80, 256, false, false, true, false);
            AnimatedGifExportPipeline.create(executor, AnimatedGifExportPipeline.DEFAULT_PREPROCESSOR, 2)
                    .runSequence(
                            optOffGif,
                            64,
                            64,
                            15.0,
                            6,
                            optOff,
                            idx -> idx,
                            frame -> captureMovingDotOnStaticBg(64, 64, frame));
            AnimatedGifExportPipeline.create(executor, AnimatedGifExportPipeline.DEFAULT_PREPROCESSOR, 2)
                    .runSequence(
                            optOnGif,
                            64,
                            64,
                            15.0,
                            6,
                            optOn,
                            idx -> idx,
                            frame -> captureMovingDotOnStaticBg(64, 64, frame));
            assertEquals(6, readAllGifFrames(Files.readAllBytes(optOffGif)).size());
            assertEquals(6, readAllGifFrames(Files.readAllBytes(optOnGif)).size());
            assertTrue(
                    Files.size(optOnGif) < Files.size(optOffGif),
                    "frameOptimization=true should reduce GIF size on mostly-static animation (" + Files.size(optOnGif)
                            + " vs " + Files.size(optOffGif) + ")");
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void duplicateSceneFramesReuseCapturedSnapshotWhilePreservingOutputFrameCount() throws Exception {
        final ExecutorService executor =
                RuntimeThreads.fixedLane(2, 16, RuntimeThreads.daemonThreads("turboism-gif-dup"));
        try {
            final AtomicInteger captureCount = new AtomicInteger();
            final Path outGif = tempDir.resolve("dup-frames.gif");
            final EditorAnimatedGifExportOptions options = new EditorAnimatedGifExportOptions(
                    16, 16, 30.0, 0, 2, false, true, 80, 64, false, false, true, false);
            final AnimatedGifExportPipeline pipeline =
                    AnimatedGifExportPipeline.create(executor, AnimatedGifExportPipeline.DEFAULT_PREPROCESSOR, 2);

            // 6 output frames mapped onto 3 distinct scene frames (0, 0, 1, 1, 2, 2)
            pipeline.runSequence(outGif, 16, 16, 30.0, 6, options, idx -> idx / 2, sceneFrame -> {
                captureCount.incrementAndGet();
                return captureGradient(16, 16, sceneFrame);
            });

            assertEquals(3, captureCount.get(), "Duplicate consecutive scene frames must reuse captured frame");
            assertEquals(
                    6, readAllGifFrames(Files.readAllBytes(outGif)).size(), "Output GIF must preserve all 6 frames");
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void boundedBackpressureStressTestCapsPeakInFlightSnapshotsOffEdtWithoutDeadlock() throws Exception {
        final int width = 96;
        final int height = 96;
        final int frameCount = 16;
        final int maxInFlight = 3;
        final AtomicInteger currentInFlight = new AtomicInteger();
        final AtomicInteger peakInFlight = new AtomicInteger();
        final AtomicInteger preparedCount = new AtomicInteger();
        final AtomicBoolean anyOnEdt = new AtomicBoolean(false);

        final ExecutorService executor =
                RuntimeThreads.fixedLane(4, 64, RuntimeThreads.daemonThreads("turboism-gif-stress"));
        try {
            final AnimatedGifExportPipeline pipeline = AnimatedGifExportPipeline.create(
                    executor,
                    (snapshot, targetWidth, targetHeight, options) -> {
                        if (SwingUtilities.isEventDispatchThread()) {
                            anyOnEdt.set(true);
                        }
                        final int active = currentInFlight.incrementAndGet();
                        peakInFlight.accumulateAndGet(active, Math::max);
                        try {
                            final var prepared = AnimatedGifExportPipeline.DEFAULT_PREPROCESSOR.prepare(
                                    snapshot, targetWidth, targetHeight, options);
                            preparedCount.incrementAndGet();
                            return prepared;
                        } finally {
                            currentInFlight.decrementAndGet();
                        }
                    },
                    maxInFlight);

            final BufferedImage reusableHostBuffer = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
            final Path outGif = tempDir.resolve("stress.gif");
            final EditorAnimatedGifExportOptions options = new EditorAnimatedGifExportOptions(
                    width, height, 24.0, 0, frameCount - 1, false, true, 80, 64, false, false, true, false);
            pipeline.runSequence(outGif, width, height, 24.0, frameCount, options, idx -> idx, sceneFrame -> {
                fillGradient(reusableHostBuffer, sceneFrame);
                return MediaFrameExportPipeline.captureSnapshot(reusableHostBuffer);
            });

            assertFalse(anyOnEdt.get(), "No GIF preprocessing may run on the Swing EDT");
            assertEquals(frameCount, preparedCount.get());
            assertTrue(
                    peakInFlight.get() <= maxInFlight,
                    "Peak in-flight frames (" + peakInFlight.get() + ") exceeded Semaphore bound (" + maxInFlight
                            + ")");
            assertEquals(0, currentInFlight.get());
            assertEquals(
                    frameCount, readAllGifFrames(Files.readAllBytes(outGif)).size());
            assertNoTempFiles(tempDir);
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void midExportFailureAndCancellationAbortCleanlyAwaitQuiescenceAndDeleteTempFiles() throws Exception {
        final CountDownLatch slowWorkerStarted = new CountDownLatch(1);
        final CountDownLatch releaseSlowWorker = new CountDownLatch(1);
        final AtomicBoolean slowWorkerExited = new AtomicBoolean(false);
        final AtomicInteger callCounter = new AtomicInteger();

        final ExecutorService executor =
                RuntimeThreads.fixedLane(2, 16, RuntimeThreads.daemonThreads("turboism-gif-abort"));
        try {
            final AnimatedGifExportPipeline failPipeline = AnimatedGifExportPipeline.create(
                    executor,
                    (snapshot, targetWidth, targetHeight, options) -> {
                        final int n = callCounter.getAndIncrement();
                        if (n == 0) {
                            slowWorkerStarted.countDown();
                            try {
                                releaseSlowWorker.await(5, TimeUnit.SECONDS);
                            } catch (InterruptedException ignored) {
                                // expected on cancel
                            } finally {
                                slowWorkerExited.set(true);
                            }
                            return AnimatedGifExportPipeline.DEFAULT_PREPROCESSOR.prepare(
                                    snapshot, targetWidth, targetHeight, options);
                        }
                        throw new IOException("Simulated quantizer failure on frame 1");
                    },
                    2);

            final Path failedGif = tempDir.resolve("failed.gif");
            final EditorAnimatedGifExportOptions options = new EditorAnimatedGifExportOptions(
                    16, 16, 15.0, 0, 3, false, true, 80, 32, false, false, false, false);
            assertThrows(
                    IOException.class,
                    () -> failPipeline.runSequence(failedGif, 16, 16, 15.0, 4, options, idx -> idx, frame -> {
                        if (frame == 2) {
                            releaseSlowWorker.countDown();
                        }
                        return captureGradient(16, 16, frame);
                    }));
            releaseSlowWorker.countDown();
            failPipeline.abortAndAwaitQuiescence();
            assertTrue(failPipeline.isAborted());
            assertTrue(slowWorkerExited.get(), "abortAndAwaitQuiescence must wait for active workers to exit");
            assertFalse(Files.exists(failedGif), "Failed GIF export must not leave partial target file");
            assertNoTempFiles(tempDir);

            // Cancellation via thread interrupt mid-capture
            final Path cancelledGif = tempDir.resolve("cancelled.gif");
            final AnimatedGifExportPipeline cancelPipeline =
                    AnimatedGifExportPipeline.create(executor, AnimatedGifExportPipeline.DEFAULT_PREPROCESSOR, 2);
            final AtomicInteger captured = new AtomicInteger();
            try {
                assertThrows(
                        IOException.class,
                        () -> cancelPipeline.runSequence(cancelledGif, 16, 16, 15.0, 8, options, idx -> idx, frame -> {
                            if (captured.incrementAndGet() == 2) {
                                Thread.currentThread().interrupt();
                            }
                            return captureGradient(16, 16, frame);
                        }));
            } finally {
                Thread.interrupted(); // clear interrupt flag for test cleanup
            }
            cancelPipeline.abortAndAwaitQuiescence();
            assertTrue(cancelPipeline.isAborted());
            assertTrue(captured.get() <= 2, "Cancellation must stop capturing remaining frames immediately");
            assertFalse(Files.exists(cancelledGif), "Cancelled GIF export must not leave target file");
            assertNoTempFiles(tempDir);
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void commandAdapterRoutesAnimatedGifExportOffEdtWhileBracketingHostRenderAndDisposeOnEdt() throws Exception {
        final VerifiedEditorFileCommandOperationsTest.VideoExportFakeHost host =
                new VerifiedEditorFileCommandOperationsTest.VideoExportFakeHost(24.0, 20, List.of());
        VerifiedEditorFileCommandOperationsTest.VideoExportFakeHost.resetMediaRecorders();

        final VerifiedEditorCommandAdapter adapter =
                new VerifiedEditorCommandAdapter(null, host.resolver("5.3.05", false), host.resolver("5.3.05", false));
        final Path gifFile = tempDir.resolve("adapter-off-edt.gif");
        final EditorAnimatedGifExportOptions options =
                new EditorAnimatedGifExportOptions(32, 24, 24.0, 0, 4, true, true, 80, 128, true, true, true, true);
        final ResolvedEditorFileCommand request = new ResolvedEditorFileCommand(
                EditorFileCommand.EXPORT_ANIMATED_GIF,
                gifFile,
                EditorOverwritePolicy.REPLACE_EXISTING,
                false,
                java.util.Optional.of(options));

        assertFalse(SwingUtilities.isEventDispatchThread(), "Test caller must run off EDT");
        final EditorCommandResult result = adapter.execute(request);

        assertEquals(EditorCommandResult.Status.EXECUTED, result.status());
        assertNull(
                VerifiedEditorFileCommandOperationsTest.VideoExportFakeHost.FakeMediaAppCtrl.INSTANCE.lastGifCall,
                "Blocking legacy host GIF export must not be invoked");
        final var ctx = VerifiedEditorFileCommandOperationsTest.VideoExportFakeHost.FakeRenderCtx.lastCreated;
        assertNotNull(ctx);
        assertTrue(ctx.usedSixArgConstructor);
        assertEquals(64, ctx.width, "supersampling=true must render at 2x width");
        assertEquals(48, ctx.height, "supersampling=true must render at 2x height");
        assertTrue(ctx.applyPhysicsAndMotionSync);
        assertFalse(ctx.showCanvasBackground);
        assertTrue(ctx.disposed, "renderCtx must be disposed on EDT");
        assertTrue(ctx.allCallsOnEdt.get(), "All host renderCtx calls must execute on EDT");
        assertEquals(5, ctx.renderedFrames.size());

        final List<BufferedImage> frames = readAllGifFrames(Files.readAllBytes(gifFile));
        assertEquals(5, frames.size());
        assertEquals(32, frames.get(0).getWidth());
        assertEquals(24, frames.get(0).getHeight());
        assertNoTempFiles(tempDir);

        // Physics/motion sync gate on 5.1.03 via VerifiedEditorCommandAdapter
        VerifiedEditorFileCommandOperationsTest.VideoExportFakeHost.resetMediaRecorders();
        final VerifiedEditorCommandAdapter adapter51 =
                new VerifiedEditorCommandAdapter(null, host.resolver("5.1.03", false), host.resolver("5.1.03", false));
        final EditorCommandResult unavailable = adapter51.execute(request);
        assertEquals(EditorCommandResult.Status.UNAVAILABLE, unavailable.status());
        assertNull(VerifiedEditorFileCommandOperationsTest.VideoExportFakeHost.FakeRenderCtx.lastCreated);
    }

    @Test
    void multiSceneBatchGifExportAbortsImmediatelyWhenCancelledBeforeSecondScene() throws Exception {
        final MultiSceneBatchExportTest.FakeHost host = new MultiSceneBatchExportTest.FakeHost();
        final var s1 = host.addScene("guid-a", "Alpha", true, "track-a");
        host.addScene("guid-b", "Beta", true, "track-b");
        host.setActiveScene(s1);
        MultiSceneBatchExportTest.FakeRenderContext.RECORDED.clear();

        final Path bundleDir = tempDir.resolve("batch-cancel-gif");
        Files.createDirectories(bundleDir);
        final EditorAnimatedGifExportOptions batchOpts = new EditorAnimatedGifExportOptions(
                32,
                24,
                24.0,
                0,
                2,
                false,
                true,
                80,
                64,
                false,
                false,
                true,
                false,
                EditorSceneExportScope.exportFlaggedScenes());

        try (VerifiedEditorFileCommandOperations ops = host.openOperations("5.3.05")) {
            Thread.currentThread().interrupt();
            final EditorCommandResult result;
            try {
                result = ops.exportSceneAsAnimatedGif(new ResolvedEditorFileCommand(
                        EditorFileCommand.EXPORT_ANIMATED_GIF,
                        bundleDir.resolve("out.gif"),
                        EditorOverwritePolicy.REPLACE_EXISTING,
                        true,
                        java.util.Optional.of(batchOpts)));
            } finally {
                Thread.interrupted();
            }

            assertEquals(EditorCommandResult.Status.FAILED, result.status());
            assertEquals(0, host.gifExportCalls.get());
            assertFalse(Files.exists(bundleDir.resolve("Beta.gif")));
            assertFalse(Files.exists(bundleDir.resolve("Alpha.gif")));
            for (final var ctx : MultiSceneBatchExportTest.FakeRenderContext.RECORDED) {
                assertTrue(ctx.disposed, "Any created renderCtx must be disposed");
                assertTrue(ctx.allCallsOnEdt.get(), "All renderCtx calls must occur on EDT");
            }
            assertNoTempFiles(bundleDir);
        }
    }

    private static MediaFrameExportPipeline.FrameSnapshot captureTransparentFrame(
            final int width, final int height, final int frame) {
        final BufferedImage img = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        final int opaqueColor =
                switch (frame % 3) {
                    case 0 -> 0xFFFF2020;
                    case 1 -> 0xFF20FF20;
                    default -> 0xFF2020FF;
                };
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                img.setRGB(x, y, (x < width / 2 && y < height / 2) ? 0x00000000 : opaqueColor);
            }
        }
        return MediaFrameExportPipeline.captureSnapshot(img);
    }

    private static MediaFrameExportPipeline.FrameSnapshot captureCheckerboard(final int width, final int height) {
        final BufferedImage img = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                final boolean white = ((x + y) & 1) == 0;
                img.setRGB(x, y, white ? 0xFFFFFFFF : 0xFF000000);
            }
        }
        return MediaFrameExportPipeline.captureSnapshot(img);
    }

    private static MediaFrameExportPipeline.FrameSnapshot captureGradient(
            final int width, final int height, final int seed) {
        final BufferedImage img = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        fillGradient(img, seed);
        return MediaFrameExportPipeline.captureSnapshot(img);
    }

    private static void fillGradient(final BufferedImage img, final int seed) {
        final int w = img.getWidth();
        final int h = img.getHeight();
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                final int r = (x * 255 / Math.max(1, w - 1) + seed * 13) & 0xFF;
                final int g = (y * 255 / Math.max(1, h - 1) + seed * 7) & 0xFF;
                final int b = ((x + y) * 127 / Math.max(1, w + h - 2)) & 0xFF;
                img.setRGB(x, y, 0xFF000000 | (r << 16) | (g << 8) | b);
            }
        }
    }

    private static MediaFrameExportPipeline.FrameSnapshot captureMovingDotOnStaticBg(
            final int width, final int height, final int frame) {
        final BufferedImage img = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                img.setRGB(x, y, 0xFF102030);
            }
        }
        final int dotX = 4 + frame * 4;
        final int dotY = 12;
        for (int dy = 0; dy < 4; dy++) {
            for (int dx = 0; dx < 4; dx++) {
                img.setRGB(dotX + dx, dotY + dy, 0xFFFFCC00);
            }
        }
        return MediaFrameExportPipeline.captureSnapshot(img);
    }

    private static List<BufferedImage> readAllGifFrames(final byte[] gifBytes) throws IOException {
        final Iterator<ImageReader> readers = ImageIO.getImageReadersByFormatName("gif");
        assertTrue(readers.hasNext(), "Standard JDK GIF ImageReader must be available");
        final ImageReader reader = readers.next();
        final List<BufferedImage> frames = new ArrayList<>();
        try (ImageInputStream iis = ImageIO.createImageInputStream(new ByteArrayInputStream(gifBytes))) {
            reader.setInput(iis, false);
            final int count = reader.getNumImages(true);
            for (int i = 0; i < count; i++) {
                frames.add(reader.read(i));
            }
        } finally {
            reader.dispose();
        }
        return frames;
    }

    private static boolean containsAscii(final byte[] bytes, final String ascii) {
        final byte[] needle = ascii.getBytes(StandardCharsets.US_ASCII);
        outer:
        for (int i = 0; i <= bytes.length - needle.length; i++) {
            for (int j = 0; j < needle.length; j++) {
                if (bytes[i + j] != needle[j]) {
                    continue outer;
                }
            }
            return true;
        }
        return false;
    }

    private static void assertNoTempFiles(final Path dir) throws IOException {
        try (Stream<Path> entries = Files.list(dir)) {
            final List<Path> leftovers = entries.filter(
                            p -> p.getFileName().toString().endsWith(".tmp"))
                    .toList();
            assertArrayEquals(new Path[0], leftovers.toArray(Path[]::new), "No leftover .tmp files expected");
        }
    }
}
