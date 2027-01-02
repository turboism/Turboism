package dev.turboism.plugin.physicsgifrecorder.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.sdk.cubism.preview.PreviewRawFrame;
import dev.turboism.test.plugin.NoopPluginLogger;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;

class AsyncFrameStagingPipelineTest {

    @Test
    void stagesRgbaRawFramesConcurrentlyInExactOrderAndPreservesPixelsBitExact() throws Exception {
        final int width = 24;
        final int height = 16;
        final int frameCount = 16;
        final List<PreviewRawFrame> rawFrames = new ArrayList<>(frameCount);
        for (int index = 0; index < frameCount; index++) {
            rawFrames.add(rgbaFrame(width, height, index));
        }

        final Path stagedDir;
        try (var staging = new FrameStagingDirectory(NoopPluginLogger.INSTANCE, 32L * 1024L * 1024L);
                var pipeline = new AsyncFrameStagingPipeline(staging, 4, 4)) {
            stagedDir = staging.directory();
            for (PreviewRawFrame frame : rawFrames) {
                pipeline.enqueue(frame);
            }
            pipeline.drain();

            assertEquals(width, staging.width());
            assertEquals(height, staging.height());
            assertEquals(frameCount, staging.frameCount());
            assertTrue(staging.totalBytes() > 0L);

            final List<Path> stagedPaths = staging.frames();
            assertEquals(frameCount, stagedPaths.size());
            for (int index = 0; index < frameCount; index++) {
                final BufferedImage decoded =
                        ImageIO.read(stagedPaths.get(index).toFile());
                assertRawRgbaEquals(rawFrames.get(index), decoded, index);
            }
        }
        assertFalse(Files.exists(stagedDir), "staging directory must be recursively deleted on close");
        assertNoLiveStagerThreads();
    }

    @Test
    void stagesRgbRawFramesLosslessly() throws Exception {
        final int width = 12;
        final int height = 10;
        final PreviewRawFrame rgb0 = rgbFrame(width, height, 3);
        final PreviewRawFrame rgb1 = rgbFrame(width, height, 19);

        try (var staging = new FrameStagingDirectory(NoopPluginLogger.INSTANCE, 4L * 1024L * 1024L);
                var pipeline = new AsyncFrameStagingPipeline(staging, 2, 2)) {
            pipeline.enqueue(rgb0);
            pipeline.enqueue(rgb1);
            pipeline.drain();

            assertEquals(2, staging.frameCount());
            assertRawRgbEquals(rgb0, ImageIO.read(staging.frames().get(0).toFile()));
            assertRawRgbEquals(rgb1, ImageIO.read(staging.frames().get(1).toFile()));
        }
        assertNoLiveStagerThreads();
    }

    @Test
    void rejectsDimensionChangeImmediatelyOnEnqueue() throws Exception {
        try (var staging = new FrameStagingDirectory(NoopPluginLogger.INSTANCE, 4L * 1024L * 1024L);
                var pipeline = new AsyncFrameStagingPipeline(staging, 2, 4)) {
            pipeline.enqueue(rgbaFrame(16, 12, 0));
            assertThrows(
                    FrameStagingDirectory.FrameSizeChangedException.class,
                    () -> pipeline.enqueue(rgbaFrame(20, 12, 1)));
        }
        assertNoLiveStagerThreads();
    }

    @Test
    void enforcesMaxStagingBytesUnderConcurrentWorkersWithoutDeadlockingFullQueue() throws Exception {
        final PreviewRawFrame sample = rgbaFrame(64, 48, 0);
        final byte[] singlePng = AsyncFrameStagingPipeline.encodeRawFrameToPng(sample);
        final long tightLimit = singlePng.length * 2L + 16L;

        try (var staging = new FrameStagingDirectory(NoopPluginLogger.INSTANCE, tightLimit);
                var pipeline = new AsyncFrameStagingPipeline(staging, 4, 2)) {
            final IOException failure = assertThrows(FrameStagingDirectory.StagingLimitExceededException.class, () -> {
                for (int index = 0; index < 20; index++) {
                    pipeline.enqueue(rgbaFrame(64, 48, index));
                }
                pipeline.drain();
            });
            assertTrue(failure instanceof FrameStagingDirectory.StagingLimitExceededException);
            assertTrue(staging.totalBytes() <= tightLimit, "atomic byte counter must never exceed maxStagingBytes");
        }
        assertNoLiveStagerThreads();
    }

    @Test
    void closeAbortsWorkersImmediatelyAndAllowsSafeStagingCleanup() throws Exception {
        final Path stagedDir;
        try (var staging = new FrameStagingDirectory(NoopPluginLogger.INSTANCE, 32L * 1024L * 1024L);
                var pipeline = new AsyncFrameStagingPipeline(staging, 4, 4)) {
            stagedDir = staging.directory();
            for (int index = 0; index < 8; index++) {
                pipeline.enqueue(rgbaFrame(48, 36, index));
            }
            pipeline.close();
            assertNoLiveStagerThreads();
        }
        assertFalse(Files.exists(stagedDir), "staging directory must be deleted cleanly after abort");
    }

    private static PreviewRawFrame rgbaFrame(final int width, final int height, final int seed) {
        final byte[] pixels = new byte[width * height * 4];
        int offset = 0;
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                pixels[offset++] = (byte) ((x * 11 + seed * 7) & 0xFF);
                pixels[offset++] = (byte) ((y * 13 + seed * 5) & 0xFF);
                pixels[offset++] = (byte) ((x * 3 + y * 9 + seed) & 0xFF);
                pixels[offset++] = (byte) ((x == 0 && y == 0) ? 0x00 : ((x + seed) % 3 == 0 ? 0x80 : 0xFF));
            }
        }
        return new PreviewRawFrame(width, height, PreviewRawFrame.PixelFormat.RGBA, pixels);
    }

    private static PreviewRawFrame rgbFrame(final int width, final int height, final int seed) {
        final byte[] pixels = new byte[width * height * 3];
        int offset = 0;
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                pixels[offset++] = (byte) ((x * 17 + seed) & 0xFF);
                pixels[offset++] = (byte) ((y * 23 + seed * 3) & 0xFF);
                pixels[offset++] = (byte) ((x * 5 + y * 7 + seed) & 0xFF);
            }
        }
        return new PreviewRawFrame(width, height, PreviewRawFrame.PixelFormat.RGB, pixels);
    }

    private static void assertRawRgbaEquals(
            final PreviewRawFrame expected, final BufferedImage actual, final int frameIndex) {
        assertEquals(expected.width(), actual.getWidth());
        assertEquals(expected.height(), actual.getHeight());
        final byte[] pixels = expected.pixels();
        int offset = 0;
        for (int y = 0; y < expected.height(); y++) {
            for (int x = 0; x < expected.width(); x++) {
                final int r = pixels[offset++] & 0xFF;
                final int g = pixels[offset++] & 0xFF;
                final int b = pixels[offset++] & 0xFF;
                final int a = pixels[offset++] & 0xFF;
                final int expectedArgb = (a << 24) | (r << 16) | (g << 8) | b;
                assertEquals(
                        expectedArgb,
                        actual.getRGB(x, y),
                        "RGBA mismatch at frame " + frameIndex + " (" + x + "," + y + ")");
            }
        }
    }

    private static void assertRawRgbEquals(final PreviewRawFrame expected, final BufferedImage actual) {
        assertEquals(expected.width(), actual.getWidth());
        assertEquals(expected.height(), actual.getHeight());
        final byte[] pixels = expected.pixels();
        int offset = 0;
        for (int y = 0; y < expected.height(); y++) {
            for (int x = 0; x < expected.width(); x++) {
                final int r = pixels[offset++] & 0xFF;
                final int g = pixels[offset++] & 0xFF;
                final int b = pixels[offset++] & 0xFF;
                final int expectedArgb = 0xFF000000 | (r << 16) | (g << 8) | b;
                assertEquals(expectedArgb, actual.getRGB(x, y), "RGB mismatch at (" + x + "," + y + ")");
            }
        }
    }

    private static void assertNoLiveStagerThreads() throws InterruptedException {
        final long deadlineNanos = System.nanoTime() + TimeUnit.SECONDS.toNanos(2L);
        for (Thread thread : Thread.getAllStackTraces().keySet()) {
            if (!thread.getName().startsWith("turboism-physics-frame-stager-") || !thread.isAlive()) {
                continue;
            }
            final long remainingNanos = deadlineNanos - System.nanoTime();
            if (remainingNanos <= 0L) {
                break;
            }
            thread.join(Math.max(1L, TimeUnit.NANOSECONDS.toMillis(remainingNanos)));
        }
        final boolean anyAlive = Thread.getAllStackTraces().keySet().stream()
                .anyMatch(thread -> thread.getName().startsWith("turboism-physics-frame-stager-") && thread.isAlive());
        assertFalse(anyAlive, "staging worker threads must terminate after drain/close");
    }
}
