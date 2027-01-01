package dev.turboism.plugin.physicsgifrecorder.encoder;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Random;
import javax.imageio.ImageIO;
import javax.imageio.metadata.IIOMetadataNode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class GifFrameEncoderTest {
    @TempDir
    Path temporary;

    @Test
    void streamsExactFrameCountWithCorrectDurationAndInfiniteLoop() throws Exception {
        final Path raw = temporary.resolve("recording.gif");
        writeRecording(raw, 90, 30, false);
        assertGif(raw, 90, 300, 160, 100);
        try (var input = ImageIO.createImageInputStream(raw.toFile())) {
            final var reader = ImageIO.getImageReadersByFormatName("gif").next();
            try {
                reader.setInput(input);
                final var root = (IIOMetadataNode) reader.getImageMetadata(0).getAsTree("javax_imageio_gif_image_1.0");
                final var extension = (IIOMetadataNode)
                        root.getElementsByTagName("ApplicationExtension").item(0);
                assertEquals("NETSCAPE", extension.getAttribute("applicationID"));
                assertArrayEquals(new byte[] {1, 0, 0}, (byte[]) extension.getUserObject());
            } finally {
                reader.dispose();
            }
        }
    }

    @Test
    void realGifsicleHonorsLimitAndPreservesCountAndTiming() throws Exception {
        final String gifsicle = realGifsicle();
        final Path raw = temporary.resolve("input with spaces.gif");
        final Path output = temporary.resolve("output with spaces.gif");
        writeRecording(raw, 12, 30, true);
        final java.util.List<String> optimizeEvents = new java.util.ArrayList<>();
        GifFrameEncoder.optimize(
                gifsicle,
                raw,
                output,
                20_000,
                160,
                100,
                12,
                (phase, completed, total) -> optimizeEvents.add(phase + ":" + completed + "/" + total));
        assertTrue(Files.size(output) <= 20_000);
        assertGif(output, 12, 40, -1, -1);
        assertTrue(
                !optimizeEvents.isEmpty() && optimizeEvents.get(0).equals("OPTIMIZING:1/24"),
                "optimize must report step 1/24 progress: " + optimizeEvents);

        final Path png0 = temporary.resolve("opt1.png");
        final Path png1 = temporary.resolve("opt2.png");
        ImageIO.write(new BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB), "png", png0.toFile());
        ImageIO.write(new BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB), "png", png1.toFile());
        final java.util.List<String> exportEvents = new java.util.ArrayList<>();
        GifFrameEncoder.exportFromPngFrames(
                java.util.List.of(png0, png1),
                20,
                gifsicle,
                temporary.resolve("progress-opt.gif"),
                100_000L,
                16,
                16,
                java.awt.Color.WHITE,
                (phase, completed, total) -> exportEvents.add(phase + ":" + completed + "/" + total));
        assertEquals(java.util.List.of("ENCODING:1/2", "ENCODING:2/2", "OPTIMIZING:1/24"), exportEvents);
    }

    @Test
    void realGifsiclePreservesIdenticalFramesAndSupportsUnlockedPixelScaling() throws Exception {
        final String gifsicle = realGifsicle();
        final Path raw = temporary.resolve("input.gif");
        final Path output = temporary.resolve("output.gif");
        writeRecording(raw, 6, 30, false);
        GifFrameEncoder.optimize(gifsicle, raw, output, Long.MAX_VALUE, 80, 80, 6);
        assertGif(output, 6, 20, 80, 80);
    }

    @Test
    void rejectsImpossibleLimitAndMissingExecutable() throws Exception {
        assertThrows(
                java.io.IOException.class,
                () -> GifFrameEncoder.verifyExecutable(
                        temporary.resolve("missing gifsicle").toString()));
        final String gifsicle = realGifsicle();
        final Path raw = temporary.resolve("input.gif");
        writeRecording(raw, 3, 30, false);
        assertThrows(
                java.io.IOException.class,
                () -> GifFrameEncoder.optimize(gifsicle, raw, temporary.resolve("output.gif"), 1, 160, 100, 3));
    }

    /**
     * Turning optimization off must not require Gifsicle at all.
     *
     * <p>The export dialog lets the operator clear "optimize" and keep the recording at its original
     * size. That path used to run Gifsicle anyway with an unlimited size ceiling, so a machine
     * without Gifsicle could not export a GIF at all - the recording was retained and the export
     * failed with a spawn error. With optimization off the encoder must publish the recording as-is.
     */
    @Test
    void optimizationOffPublishesTheRecordingWithoutGifsicle() throws Exception {
        final Path raw = temporary.resolve("raw.gif");
        final Path output = temporary.resolve("output.gif");
        writeRecording(raw, 6, 30, false);

        GifFrameEncoder.optimize(
                temporary.resolve("missing gifsicle").toString(), raw, output, Long.MAX_VALUE, 160, 100, 6);

        assertGif(output, 6, 20, 160, 100);
        assertArrayEquals(Files.readAllBytes(raw), Files.readAllBytes(output), "the recording must be published as-is");
    }

    @Test
    void optimizationOffSameDimensionsTakesPassThroughCopyWithoutReencoding() throws Exception {
        final Path raw = temporary.resolve("raw-passthrough.gif");
        final Path output = temporary.resolve("output-passthrough.gif");
        writeRecording(raw, 4, 25, false);
        // Append a harmless trailing marker after the GIF trailer (0x3B): a re-encoding pass would
        // strip it, whereas a direct pass-through copy preserves the file byte-for-byte.
        final byte[] original = Files.readAllBytes(raw);
        final byte[] withMarker = java.util.Arrays.copyOf(original, original.length + 4);
        withMarker[original.length] = 'T';
        withMarker[original.length + 1] = 'R';
        withMarker[original.length + 2] = 'B';
        withMarker[original.length + 3] = 'O';
        Files.write(raw, withMarker);

        GifFrameEncoder.optimize("missing-gifsicle", raw, output, Long.MAX_VALUE, 160, 100, 4);

        assertArrayEquals(withMarker, Files.readAllBytes(output), "same-size unoptimized export must copy as-is");
    }

    @Test
    void optimizationOffDifferentDimensionsRescalesAndPreservesTiming() throws Exception {
        final Path raw = temporary.resolve("raw-rescale.gif");
        final Path output = temporary.resolve("output-rescale.gif");
        writeRecording(raw, 6, 30, false);

        GifFrameEncoder.optimize("missing-gifsicle", raw, output, Long.MAX_VALUE, 80, 50, 6);

        assertGif(output, 6, 20, 80, 50);
    }

    @Test
    void cachedMetadataPreservesConstantDelayTimingAndLoopOnlyOnFirstFrame() throws Exception {
        final Path raw = temporary.resolve("constant-fps.gif");
        writeRecording(raw, 10, 25, false);
        assertGif(raw, 10, 40, 160, 100);
        try (var input = ImageIO.createImageInputStream(raw.toFile())) {
            final var reader = ImageIO.getImageReadersByFormatName("gif").next();
            try {
                reader.setInput(input);
                final var firstRoot =
                        (IIOMetadataNode) reader.getImageMetadata(0).getAsTree("javax_imageio_gif_image_1.0");
                assertEquals(
                        1,
                        firstRoot.getElementsByTagName("ApplicationExtension").getLength(),
                        "frame 0 carries NETSCAPE loop extension");
                final var secondRoot =
                        (IIOMetadataNode) reader.getImageMetadata(1).getAsTree("javax_imageio_gif_image_1.0");
                assertEquals(
                        0,
                        secondRoot.getElementsByTagName("ApplicationExtension").getLength(),
                        "subsequent frames must not duplicate NETSCAPE loop extension");
            } finally {
                reader.dispose();
            }
        }
    }

    @Test
    void interruptionStopsOptimizationBeforeStartingAnotherProcess() throws Exception {
        Thread.currentThread().interrupt();
        try {
            assertThrows(
                    InterruptedException.class,
                    () -> GifFrameEncoder.optimize(
                            "missing", temporary.resolve("input"), temporary.resolve("output"), 1, 1, 1, 1));
        } finally {
            Thread.interrupted();
        }
    }

    @Test
    void exportFromPngFramesFlattensAlphaOntoBackgroundColorWithoutGifsicle() throws Exception {
        final BufferedImage transparent = new BufferedImage(16, 12, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < 12; y++) {
            for (int x = 0; x < 16; x++) {
                transparent.setRGB(x, y, x < 8 ? 0x00000000 : 0xFFFF0000);
            }
        }
        final Path png0 = temporary.resolve("f1.png");
        final Path png1 = temporary.resolve("f2.png");
        ImageIO.write(transparent, "png", png0.toFile());
        ImageIO.write(transparent, "png", png1.toFile());

        final Path output = temporary.resolve("from-png.gif");
        final java.awt.Color matte = new java.awt.Color(0x00, 0xFF, 0x00);
        GifFrameEncoder.exportFromPngFrames(
                java.util.List.of(png0, png1),
                20,
                temporary.resolve("missing-gifsicle").toString(),
                output,
                Long.MAX_VALUE,
                16,
                12,
                matte);

        assertGif(output, 2, 10, 16, 12);
        final BufferedImage decoded = ImageIO.read(output.toFile());
        assertEquals(matte.getRGB(), decoded.getRGB(0, 0), "transparent area must be flattened onto matte color");
    }

    @Test
    void exportFromPngFramesFailsFastWhenOptimizedAndGifsicleMissing() throws Exception {
        final Path png0 = temporary.resolve("f1.png");
        ImageIO.write(new BufferedImage(8, 8, BufferedImage.TYPE_INT_ARGB), "png", png0.toFile());
        assertThrows(
                GifFrameEncoder.OptimizerUnavailableException.class,
                () -> GifFrameEncoder.exportFromPngFrames(
                        java.util.List.of(png0),
                        30,
                        temporary.resolve("missing-gifsicle").toString(),
                        temporary.resolve("out.gif"),
                        100_000L,
                        8,
                        8,
                        java.awt.Color.WHITE));
    }

    @Test
    void exportFromPngFramesReportsEncodingProgressWithoutGifsicle() throws Exception {
        final Path png0 = temporary.resolve("p1.png");
        final Path png1 = temporary.resolve("p2.png");
        final Path png2 = temporary.resolve("p3.png");
        ImageIO.write(new BufferedImage(8, 8, BufferedImage.TYPE_INT_ARGB), "png", png0.toFile());
        ImageIO.write(new BufferedImage(8, 8, BufferedImage.TYPE_INT_ARGB), "png", png1.toFile());
        ImageIO.write(new BufferedImage(8, 8, BufferedImage.TYPE_INT_ARGB), "png", png2.toFile());

        final java.util.List<String> events = new java.util.ArrayList<>();
        GifFrameEncoder.exportFromPngFrames(
                java.util.List.of(png0, png1, png2),
                20,
                "",
                temporary.resolve("progress.gif"),
                Long.MAX_VALUE,
                8,
                8,
                java.awt.Color.WHITE,
                (phase, completed, total) -> events.add(phase + ":" + completed + "/" + total));

        assertEquals(java.util.List.of("ENCODING:1/3", "ENCODING:2/3", "ENCODING:3/3"), events);
    }

    @Test
    void exportFromPngFramesPreservesExactMultiFrameOrderAndPixelsAcrossParallelPipeline() throws Exception {
        final int frameCount = 16;
        final java.util.List<Path> staged = new java.util.ArrayList<>(frameCount);
        final java.awt.Color matte = new java.awt.Color(0x18, 0x28, 0x38);
        for (int index = 0; index < frameCount; index++) {
            final BufferedImage frame = new BufferedImage(24, 16, BufferedImage.TYPE_INT_ARGB);
            final int markerColor = 0xFF000000 | (((index * 15) & 0xFF) << 16) | (((index * 9) & 0xFF) << 8) | 0x40;
            for (int y = 0; y < 16; y++) {
                for (int x = 0; x < 24; x++) {
                    frame.setRGB(x, y, x < 12 ? 0x00000000 : markerColor);
                }
            }
            final Path path = temporary.resolve(String.format("gif_frame_%02d.png", index));
            ImageIO.write(frame, "png", path.toFile());
            staged.add(path);
        }

        final Path parallelOut = temporary.resolve("parallel.gif");
        final Path sequentialOut = temporary.resolve("sequential.gif");
        GifFrameEncoder.exportFromPngFrames(staged, 25, "", parallelOut, Long.MAX_VALUE, 12, 8, matte);
        try (var encoder = new GifFrameEncoder(sequentialOut, 25)) {
            for (Path path : staged) {
                encoder.append(FrameImageProcessor.prepare(FrameImageProcessor.readPng(path), 12, 8, false, matte));
            }
        }

        assertGif(parallelOut, frameCount, 64, 12, 8);
        assertArrayEquals(
                Files.readAllBytes(sequentialOut),
                Files.readAllBytes(parallelOut),
                "parallel GIF export must match sequential baseline byte-for-byte");
    }

    private static String realGifsicle() {
        final String executable = System.getenv("TURBOISM_TEST_GIFSICLE");
        org.junit.jupiter.api.Assumptions.assumeTrue(
                executable != null, "set TURBOISM_TEST_GIFSICLE for real optimizer checks");
        return executable;
    }

    private static void writeRecording(final Path raw, final int frames, final int fps, final boolean noise)
            throws Exception {
        final Random random = new Random(91);
        try (var encoder = new GifFrameEncoder(raw, fps)) {
            for (int frame = 0; frame < frames; frame++) {
                final BufferedImage image = new BufferedImage(160, 100, BufferedImage.TYPE_INT_RGB);
                for (int y = 0; y < 100; y++) {
                    for (int x = 0; x < 160; x++) image.setRGB(x, y, noise ? random.nextInt(0x1000000) : 0x336699);
                }
                encoder.append(image);
            }
        }
    }

    private static void assertGif(
            final Path file, final int frames, final int duration, final int width, final int height) throws Exception {
        try (var input = ImageIO.createImageInputStream(file.toFile())) {
            final var reader = ImageIO.getImageReadersByFormatName("gif").next();
            try {
                reader.setInput(input);
                assertEquals(frames, reader.getNumImages(true));
                if (width > 0) {
                    assertEquals(width, reader.getWidth(0));
                    assertEquals(height, reader.getHeight(0));
                }
                int delay = 0;
                for (int frame = 0; frame < frames; frame++) {
                    final var root =
                            (IIOMetadataNode) reader.getImageMetadata(frame).getAsTree("javax_imageio_gif_image_1.0");
                    final var control = (IIOMetadataNode)
                            root.getElementsByTagName("GraphicControlExtension").item(0);
                    delay += Integer.parseInt(control.getAttribute("delayTime"));
                }
                assertEquals(duration, delay);
            } finally {
                reader.dispose();
            }
        }
    }
}
