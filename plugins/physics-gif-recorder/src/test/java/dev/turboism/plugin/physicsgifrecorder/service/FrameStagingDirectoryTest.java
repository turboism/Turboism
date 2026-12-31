package dev.turboism.plugin.physicsgifrecorder.service;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.sdk.cubism.preview.PreviewFrame;
import dev.turboism.test.plugin.NoopPluginLogger;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;

class FrameStagingDirectoryTest {

    @Test
    void writesRawPngBytesWithoutDecodingAndDeletesRecursivelyOnClose() throws Exception {
        final byte[] png0 = encodePng(8, 6, 0x80112233);
        final byte[] png1 = encodePng(8, 6, 0x40445566);
        final Path stagedDir;
        try (var staging = new FrameStagingDirectory(NoopPluginLogger.INSTANCE, 1024L * 1024L)) {
            stagedDir = staging.directory();
            assertTrue(Files.isDirectory(stagedDir));

            staging.append(new PreviewFrame(8, 6, png0));
            staging.append(new PreviewFrame(8, 6, png1));

            assertEquals(8, staging.width());
            assertEquals(6, staging.height());
            assertEquals(2, staging.frameCount());
            assertEquals(png0.length + png1.length, staging.totalBytes());
            assertArrayEquals(png0, Files.readAllBytes(staging.frames().get(0)));
            assertArrayEquals(png1, Files.readAllBytes(staging.frames().get(1)));
        }
        assertFalse(Files.exists(stagedDir), "closing staging must recursively delete its temporary directory");
    }

    @Test
    void rejectsDimensionChangeWithoutDecodingPixels() throws Exception {
        final byte[] png8x6 = encodePng(8, 6, 0xFF000000);
        final byte[] png10x6 = encodePng(10, 6, 0xFF000000);
        try (var staging = new FrameStagingDirectory(NoopPluginLogger.INSTANCE, 1024L * 1024L)) {
            staging.append(new PreviewFrame(8, 6, png8x6));
            assertThrows(
                    FrameStagingDirectory.FrameSizeChangedException.class,
                    () -> staging.append(new PreviewFrame(10, 6, png10x6)));
        }
    }

    @Test
    void enforcesConfiguredDiskSpaceLimit() throws Exception {
        final byte[] png = encodePng(8, 6, 0xFF123456);
        try (var staging = new FrameStagingDirectory(NoopPluginLogger.INSTANCE, png.length + 1L)) {
            staging.append(new PreviewFrame(8, 6, png));
            assertThrows(
                    FrameStagingDirectory.StagingLimitExceededException.class,
                    () -> staging.append(new PreviewFrame(8, 6, png)));
        }
    }

    private static byte[] encodePng(final int width, final int height, final int argb) throws Exception {
        final BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                image.setRGB(x, y, argb);
            }
        }
        final ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(image, "png", out);
        return out.toByteArray();
    }
}
