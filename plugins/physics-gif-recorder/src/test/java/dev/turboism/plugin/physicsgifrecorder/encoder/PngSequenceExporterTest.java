package dev.turboism.plugin.physicsgifrecorder.encoder;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.plugin.physicsgifrecorder.service.FrameStagingDirectory;
import dev.turboism.sdk.cubism.preview.PreviewFrame;
import dev.turboism.test.plugin.NoopPluginLogger;
import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

public class PngSequenceExporterTest {

    @TempDir
    Path tempDir;

    @Test
    void exportsBitExactTrueColorTransparentPngSequenceWithFixedNumbering() throws Exception {
        final List<BufferedImage> originals = List.of(gradientRgbaFrame(32, 24, 0), gradientRgbaFrame(32, 24, 40));
        final Path outputDir = tempDir.resolve("png-seq-transparent");
        try (var staging = new FrameStagingDirectory(NoopPluginLogger.INSTANCE)) {
            for (BufferedImage image : originals) {
                staging.append(toPreviewFrame(image));
            }
            final int exported =
                    PngSequenceExporter.export(staging.frames(), outputDir, 32, 24, 32, 24, true, Color.WHITE);
            assertEquals(2, exported);
        }

        final Path frame1 = outputDir.resolve("physics_0001.png");
        final Path frame2 = outputDir.resolve("physics_0002.png");
        assertTrue(Files.isRegularFile(frame1));
        assertTrue(Files.isRegularFile(frame2));

        assertPixelsBitExact(originals.get(0), ImageIO.read(frame1.toFile()));
        assertPixelsBitExact(originals.get(1), ImageIO.read(frame2.toFile()));
    }

    @Test
    void exportsScaledAndSolidBackgroundFlattenedPngSequence() throws Exception {
        final BufferedImage original = new BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < 16; y++) {
            for (int x = 0; x < 16; x++) {
                // Left half fully transparent, right half opaque red.
                original.setRGB(x, y, x < 8 ? 0x00000000 : 0xFFFF0000);
            }
        }
        final Path outputDir = tempDir.resolve("png-seq-flat");
        final Color matte = new Color(0x10, 0x80, 0x40);
        try (var staging = new FrameStagingDirectory(NoopPluginLogger.INSTANCE)) {
            staging.append(toPreviewFrame(original));
            final int exported = PngSequenceExporter.export(staging.frames(), outputDir, 16, 16, 8, 8, false, matte);
            assertEquals(1, exported);
        }

        final BufferedImage decoded =
                ImageIO.read(outputDir.resolve("physics_0001.png").toFile());
        assertNotNull(decoded);
        assertEquals(8, decoded.getWidth());
        assertEquals(8, decoded.getHeight());
        assertFalse(decoded.getColorModel().hasAlpha(), "flattened PNG sequence should be opaque RGB");
        assertEquals(matte.getRGB(), decoded.getRGB(0, 4), "transparent region flattened onto chosen background color");
        assertEquals(0xFFFF0000, decoded.getRGB(7, 4), "opaque region preserved");
    }

    @Test
    void stopsImmediatelyWhenInterrupted() throws Exception {
        try (var staging = new FrameStagingDirectory(NoopPluginLogger.INSTANCE)) {
            staging.append(toPreviewFrame(gradientRgbaFrame(8, 8, 0)));
            Thread.currentThread().interrupt();
            try {
                assertThrows(
                        InterruptedException.class,
                        () -> PngSequenceExporter.export(
                                staging.frames(), tempDir.resolve("interrupted"), 8, 8, 8, 8, true, Color.WHITE));
            } finally {
                Thread.interrupted();
            }
        }
    }

    @Test
    void exportReportsFrameEncodingProgress() throws Exception {
        final Path outputDir = tempDir.resolve("png-seq-progress");
        final Path scaledOutputDir = tempDir.resolve("png-seq-progress-scaled");
        final java.util.List<String> directCopyEvents = new java.util.ArrayList<>();
        final java.util.List<String> parallelEvents = new java.util.ArrayList<>();
        try (var staging = new FrameStagingDirectory(NoopPluginLogger.INSTANCE)) {
            staging.append(toPreviewFrame(gradientRgbaFrame(8, 8, 0)));
            staging.append(toPreviewFrame(gradientRgbaFrame(8, 8, 10)));
            staging.append(toPreviewFrame(gradientRgbaFrame(8, 8, 20)));
            final int exportedDirect = PngSequenceExporter.export(
                    staging.frames(),
                    outputDir,
                    8,
                    8,
                    8,
                    8,
                    true,
                    Color.WHITE,
                    (phase, completed, total) -> directCopyEvents.add(phase + ":" + completed + "/" + total));
            assertEquals(3, exportedDirect);
            final int exportedParallel = PngSequenceExporter.export(
                    staging.frames(),
                    scaledOutputDir,
                    8,
                    8,
                    4,
                    4,
                    false,
                    Color.WHITE,
                    (phase, completed, total) -> parallelEvents.add(phase + ":" + completed + "/" + total));
            assertEquals(3, exportedParallel);
        }
        assertEquals(List.of("ENCODING:1/3", "ENCODING:2/3", "ENCODING:3/3"), directCopyEvents);
        assertEquals(List.of("ENCODING:1/3", "ENCODING:2/3", "ENCODING:3/3"), parallelEvents);
    }

    @Test
    void parallelNonDirectCopyMatchesSequentialPreparedPixelsInExactFrameOrder() throws Exception {
        final int frameCount = 16;
        final Color matte = new Color(0x20, 0x40, 0x60);
        final Path outputScaledTransparent = tempDir.resolve("seq-scaled-transparent");
        final Path outputFlattened = tempDir.resolve("seq-flattened");
        try (var staging = new FrameStagingDirectory(NoopPluginLogger.INSTANCE)) {
            for (int index = 0; index < frameCount; index++) {
                staging.append(toPreviewFrame(gradientRgbaFrame(32, 24, index * 13)));
            }
            final List<Path> staged = staging.frames();
            assertEquals(
                    frameCount,
                    PngSequenceExporter.export(staged, outputScaledTransparent, 32, 24, 16, 12, true, matte));
            assertEquals(frameCount, PngSequenceExporter.export(staged, outputFlattened, 32, 24, 16, 12, false, matte));

            for (int index = 0; index < frameCount; index++) {
                final String fileName = String.format("physics_%04d.png", index + 1);
                final BufferedImage decodedSource = FrameImageProcessor.readPng(staged.get(index));

                final BufferedImage expectedTransparent =
                        FrameImageProcessor.prepare(decodedSource, 16, 12, true, matte);
                final BufferedImage actualTransparent =
                        ImageIO.read(outputScaledTransparent.resolve(fileName).toFile());
                assertPixelsBitExact(expectedTransparent, actualTransparent);

                final BufferedImage expectedFlat = FrameImageProcessor.prepare(decodedSource, 16, 12, false, matte);
                final BufferedImage actualFlat =
                        ImageIO.read(outputFlattened.resolve(fileName).toFile());
                assertEquals(16, actualFlat.getWidth());
                assertEquals(12, actualFlat.getHeight());
                assertFalse(actualFlat.getColorModel().hasAlpha());
                for (int y = 0; y < 12; y++) {
                    for (int x = 0; x < 16; x++) {
                        assertEquals(
                                expectedFlat.getRGB(x, y),
                                actualFlat.getRGB(x, y),
                                "flattened pixel mismatch at frame " + index + " (" + x + "," + y + ")");
                    }
                }
            }
        }
    }

    public static BufferedImage gradientRgbaFrame(final int width, final int height, final int seed) {
        final BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                // More than 256 distinct true-color RGBA values with semi-transparent edges.
                final int alpha = (x == 0 || y == 0) ? 0x00 : (x < 4 ? 0x80 : 0xFF);
                final int r = (x * 7 + seed) & 0xFF;
                final int g = (y * 11 + seed * 3) & 0xFF;
                final int b = ((x * 3 + y * 5 + seed) & 0xFF);
                image.setRGB(x, y, (alpha << 24) | (r << 16) | (g << 8) | b);
            }
        }
        return image;
    }

    public static PreviewFrame toPreviewFrame(final BufferedImage image) throws Exception {
        final ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(image, "png", out);
        return new PreviewFrame(image.getWidth(), image.getHeight(), out.toByteArray());
    }

    public static void assertPixelsBitExact(final BufferedImage expected, final BufferedImage actual) {
        assertNotNull(actual);
        assertEquals(expected.getWidth(), actual.getWidth());
        assertEquals(expected.getHeight(), actual.getHeight());
        assertTrue(actual.getColorModel().hasAlpha());
        for (int y = 0; y < expected.getHeight(); y++) {
            for (int x = 0; x < expected.getWidth(); x++) {
                assertEquals(expected.getRGB(x, y), actual.getRGB(x, y), "pixel mismatch at (" + x + "," + y + ")");
            }
        }
    }
}
