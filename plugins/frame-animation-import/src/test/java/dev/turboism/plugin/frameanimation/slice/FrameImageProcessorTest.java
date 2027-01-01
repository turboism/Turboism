package dev.turboism.plugin.frameanimation.slice;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.sdk.cubism.model.AuthorizedImageContent;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;

class FrameImageProcessorTest {

    @Test
    void fitsWithinBudgetForSmallImageWithoutResize() {
        final BufferedImage img = new BufferedImage(300, 300, BufferedImage.TYPE_INT_ARGB);
        final BufferedImage fitted = FrameImageProcessor.fitWithinBudget(img);
        assertEquals(300, fitted.getWidth());
        assertEquals(300, fitted.getHeight());

        final AuthorizedImageContent grant = FrameImageProcessor.toAuthorizedImage(img, "test-small");
        assertNotNull(grant);
        assertEquals(300, grant.width());
        assertEquals(300, grant.height());
    }

    @Test
    void downscalesOversizedImageToFitBudget() {
        // 1254 x 1254 = 1,572,516 pixels, exceeds 1,048,576
        final BufferedImage oversized = new BufferedImage(1254, 1254, BufferedImage.TYPE_INT_ARGB);
        final BufferedImage fitted = FrameImageProcessor.fitWithinBudget(oversized);

        final long pixelCount = (long) fitted.getWidth() * fitted.getHeight();
        assertTrue(
                pixelCount <= FrameImageProcessor.MAX_PIXEL_COUNT,
                "pixel count must be <= MAX_PIXEL_COUNT: " + pixelCount);

        // Verification: AuthorizedImageContent.ofDimensions should NOT throw decoded overflow
        assertDoesNotThrow(() -> {
            final AuthorizedImageContent grant = FrameImageProcessor.toAuthorizedImage(oversized, "test-oversized");
            assertEquals(fitted.getWidth(), grant.width());
            assertEquals(fitted.getHeight(), grant.height());
        });
    }

    @Test
    void processesRealNumbersAssetFrameFromZip() throws Exception {
        final File zipFile = resolveAssetZip();
        if (zipFile == null || !zipFile.exists()) {
            return;
        }

        BufferedImage frame1 = null;
        try (ZipInputStream zis = new ZipInputStream(new FileInputStream(zipFile))) {
            ZipEntry entry;
            while ((entry = zis.getNextEntry()) != null) {
                if (entry.getName().endsWith("frame_1.png")) {
                    frame1 = ImageIO.read(zis);
                    break;
                }
            }
        }

        assertNotNull(frame1, "frame_1.png should be present");
        assertEquals(1254, frame1.getWidth());
        assertEquals(1254, frame1.getHeight());

        final AuthorizedImageContent grant = FrameImageProcessor.toAuthorizedImage(frame1, "numbers-frame-1");
        assertNotNull(grant);
        final long totalPixels = (long) grant.width() * grant.height();
        assertTrue(totalPixels <= FrameImageProcessor.MAX_PIXEL_COUNT, "must satisfy SDK budget");
    }

    @Test
    void toPngBytesMatchesImageIoBitForBitOnIntArgbAndSubimages() throws Exception {
        final BufferedImage argb = new BufferedImage(17, 13, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < argb.getHeight(); y++) {
            for (int x = 0; x < argb.getWidth(); x++) {
                final int a = ((x * 19 + y * 31) % 256) & 0xFF;
                final int r = ((x * 13 + 40) % 256) & 0xFF;
                final int g = ((y * 23 + 80) % 256) & 0xFF;
                final int b = (((x + y) * 17) % 256) & 0xFF;
                argb.setRGB(x, y, (a << 24) | (r << 16) | (g << 8) | b);
            }
        }
        assertDecodedPixelsMatchImageIo(argb);
        assertDecodedPixelsMatchImageIo(argb.getSubimage(3, 2, 11, 9));
        assertDecodedPixelsMatchImageIo(argb.getSubimage(0, 4, argb.getWidth(), 7));
    }

    @Test
    void toPngBytesMatchesImageIoBitForBitOnNonIntArgbImageTypes() throws Exception {
        final int[] types = {
            BufferedImage.TYPE_INT_RGB, BufferedImage.TYPE_3BYTE_BGR, BufferedImage.TYPE_4BYTE_ABGR,
        };
        for (final int type : types) {
            final BufferedImage image = new BufferedImage(15, 11, type);
            for (int y = 0; y < image.getHeight(); y++) {
                for (int x = 0; x < image.getWidth(); x++) {
                    final int a = type == BufferedImage.TYPE_4BYTE_ABGR ? ((x * 29 + y * 11) & 0xFF) : 0xFF;
                    final int r = (x * 17 + 15) & 0xFF;
                    final int g = (y * 21 + 30) & 0xFF;
                    final int b = ((x * 7 + y * 13) + 60) & 0xFF;
                    image.setRGB(x, y, (a << 24) | (r << 16) | (g << 8) | b);
                }
            }
            assertDecodedPixelsMatchImageIo(image);
        }
    }

    private static void assertDecodedPixelsMatchImageIo(final BufferedImage source) throws IOException {
        final byte[] encoded = FrameImageProcessor.toPngBytes(source);
        final ByteArrayOutputStream referenceOut = new ByteArrayOutputStream();
        assertTrue(ImageIO.write(source, "PNG", referenceOut));

        final BufferedImage actualDecoded = ImageIO.read(new ByteArrayInputStream(encoded));
        final BufferedImage expectedDecoded = ImageIO.read(new ByteArrayInputStream(referenceOut.toByteArray()));
        assertNotNull(actualDecoded);
        assertNotNull(expectedDecoded);
        assertEquals(expectedDecoded.getWidth(), actualDecoded.getWidth());
        assertEquals(expectedDecoded.getHeight(), actualDecoded.getHeight());

        final int width = expectedDecoded.getWidth();
        final int height = expectedDecoded.getHeight();
        final int[] expectedPixels = expectedDecoded.getRGB(0, 0, width, height, null, 0, width);
        final int[] actualPixels = actualDecoded.getRGB(0, 0, width, height, null, 0, width);
        assertArrayEquals(expectedPixels, actualPixels);
    }

    private static File resolveAssetZip() {
        final String envPath = System.getenv("NUMBERS_ASSET_ZIP");
        if (envPath != null && !envPath.isBlank()) {
            return new File(envPath);
        }
        final File inDocs = new File(System.getProperty("user.home"), "Documents/numbers_1_7_animation_assets.zip");
        return inDocs.exists() ? inDocs : null;
    }
}
