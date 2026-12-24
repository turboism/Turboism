package dev.turboism.adapter.cubism.optimization.image;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.optimization.export.FastPngExporter;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import java.awt.image.WritableRaster;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Random;
import java.util.zip.Deflater;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;

final class FastPngEncoderParityTest {

    private static final int[] SUPPORTED_LOSSLESS_TYPES = {
        BufferedImage.TYPE_INT_ARGB,
        BufferedImage.TYPE_INT_RGB,
        BufferedImage.TYPE_4BYTE_ABGR,
        BufferedImage.TYPE_3BYTE_BGR
    };

    @Test
    void decodedArgbPixelsMatchImageIoAcrossEdgeCases() throws IOException {
        final int[][] dimensions = {
            {1, 1},
            {2, 3},
            {7, 5},
            {64, 31},
            {257, 129},
            {512, 256}
        };
        final Random rng = new Random(0x5EED1234L);
        for (final int[] dim : dimensions) {
            final int w = dim[0];
            final int h = dim[1];
            final BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
            final int[] expected = ((DataBufferInt) img.getRaster().getDataBuffer()).getData();
            for (int y = 0; y < h; y++) {
                for (int x = 0; x < w; x++) {
                    final int idx = y * w + x;
                    if ((x + y) % 5 == 0) {
                        // Preserve exact RGB even under zero alpha.
                        expected[idx] = rng.nextInt() & 0x00FFFFFF;
                    } else if ((x ^ y) % 7 == 0) {
                        expected[idx] = 0xFF000000 | (rng.nextInt() & 0x00FFFFFF);
                    } else {
                        expected[idx] = rng.nextInt();
                    }
                }
            }

            final ByteArrayOutputStream out = new ByteArrayOutputStream();
            assertTrue(FastPngEncoder.writeIfSupported(img, out));

            final BufferedImage decoded = ImageIO.read(new ByteArrayInputStream(out.toByteArray()));
            assertNotNull(decoded);
            final int[] actual = decoded.getRGB(0, 0, w, h, null, 0, w);
            assertArrayEquals(expected, actual, "Mismatch for " + w + "x" + h);

            final byte[] directBytes = FastPngEncoder.encodeArgbToBytes(expected, w, h);
            assertArrayEquals(out.toByteArray(), directBytes);
        }
    }

    @Test
    void unsupportedBufferedImageTypesReturnFalseForFallback() throws IOException {
        final BufferedImage abgr = new BufferedImage(8, 8, BufferedImage.TYPE_4BYTE_ABGR);
        final ByteArrayOutputStream out = new ByteArrayOutputStream();
        assertFalse(FastPngEncoder.writeIfSupported(abgr, out));
        assertFalse(FastPngEncoder.writeIfSupported(null, out));
    }

    @Test
    void subimagesFallBackAcrossAllSupportedLosslessTypes() throws IOException {
        for (final int type : SUPPORTED_LOSSLESS_TYPES) {
            final BufferedImage parent = new BufferedImage(12, 10, type);
            for (int y = 0; y < parent.getHeight(); y++) {
                for (int x = 0; x < parent.getWidth(); x++) {
                    parent.setRGB(x, y, (0xFF << 24) | ((y * 23) << 16) | ((x * 19) << 8) | ((x + y) * 7));
                }
            }

            // Full-frame parent keeps the fast path.
            assertTrue(FastPngEncoder.isLosslessSupported(parent), "parent supported for type " + type);
            final byte[] parentBytes = FastPngEncoder.encodeLosslessIfSupported(parent);
            assertNotNull(parentBytes, "parent encoded for type " + type);

            // Full-width horizontal strip (y > 0): scanlineStride == width, sampleModelTranslateY != 0.
            assertSubimageRejected(parent.getSubimage(0, 2, 12, 5), "y > 0 full-width type=" + type);
            // X-offset subimage (x > 0): scanlineStride > width, sampleModelTranslateX != 0.
            assertSubimageRejected(parent.getSubimage(3, 0, 6, 10), "x > 0 type=" + type);
            // Interior subimage (x > 0, y > 0).
            assertSubimageRejected(parent.getSubimage(2, 3, 7, 5), "x > 0 && y > 0 type=" + type);
            // Top-left subimage on wider parent (x == 0, y == 0, scanlineStride > width).
            assertSubimageRejected(parent.getSubimage(0, 0, 6, 5), "top-left strided type=" + type);
        }
    }

    @Test
    void nonZeroOriginRasterFallsBack() throws IOException {
        final BufferedImage parent = new BufferedImage(8, 8, BufferedImage.TYPE_INT_ARGB);
        final WritableRaster shifted = parent.getRaster().createWritableChild(0, 0, 8, 8, 2, 3, null);
        final BufferedImage nonZeroOrigin = new BufferedImage(8, 8, BufferedImage.TYPE_INT_ARGB) {
            @Override
            public WritableRaster getRaster() {
                return shifted;
            }
        };

        assertSubimageRejected(nonZeroOrigin, "non-zero-origin ARGB raster");
    }

    @Test
    void fastPngExporterRenderAndEncodePageFallsBackOnSubimages() throws Exception {
        final Method renderAndEncodePage = FastPngExporter.class.getDeclaredMethod(
                "renderAndEncodePage", BufferedImage.class, int.class, boolean.class);
        renderAndEncodePage.setAccessible(true);

        final BufferedImage parent = new BufferedImage(12, 10, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < parent.getHeight(); y++) {
            for (int x = 0; x < parent.getWidth(); x++) {
                parent.setRGB(x, y, (0xFF << 24) | ((y * 20) << 16) | ((x * 15) << 8) | 0x5A);
            }
        }

        final byte[] fullFrame = (byte[]) renderAndEncodePage.invoke(null, parent, 1, false);
        assertNotNull(fullFrame, "full-frame ARGB page should use fast export path");
        assertNotNull(ImageIO.read(new ByteArrayInputStream(fullFrame)));

        assertNull(
                renderAndEncodePage.invoke(null, parent.getSubimage(0, 2, 12, 5), 1, false),
                "y > 0 full-width subimage must fall back to host");
        assertNull(
                renderAndEncodePage.invoke(null, parent.getSubimage(2, 0, 8, 10), 1, false),
                "x > 0 subimage must fall back to host");
        assertNull(
                renderAndEncodePage.invoke(null, parent.getSubimage(0, 0, 8, 6), 1, true),
                "top-left strided subimage must fall back to host");
    }

    @Test
    void sequentialEncodesShrinkOversizedIdatAndRowBuffersWhileKeepingOutputBitIdentical() throws IOException {
        // 1600x655 = 1,048,000 pixels stays on the sequential path while random RGBA data exceeds 1 MiB IDAT.
        final int noisyWidth = 1600;
        final int noisyHeight = 655;
        final BufferedImage noisyImage = new BufferedImage(noisyWidth, noisyHeight, BufferedImage.TYPE_INT_ARGB);
        final int[] noisyPixels = ((DataBufferInt) noisyImage.getRaster().getDataBuffer()).getData();
        final Random rng = new Random(0x51A7E22L);
        for (int i = 0; i < noisyPixels.length; i++) {
            noisyPixels[i] = rng.nextInt();
        }

        final byte[] encodedBytes = FastPngEncoder.encodeArgbToBytes(noisyPixels, noisyWidth, noisyHeight);
        assertTrue(
                encodedBytes.length > FastPngEncoder.MAX_RETAINED_IDAT_BYTES,
                "Test image must force idatStream past the retention cap");
        assertEquals(
                FastPngEncoder.INITIAL_IDAT_BYTES,
                FastPngEncoder.retainedIdatCapacityOnCurrentThread(),
                "Oversized idatStream must shrink back to initial capacity after encodeArgbToBytes");

        final ByteArrayOutputStream streamOut = new ByteArrayOutputStream();
        assertTrue(FastPngEncoder.writeIfSupported(noisyImage, streamOut));
        assertEquals(
                FastPngEncoder.INITIAL_IDAT_BYTES,
                FastPngEncoder.retainedIdatCapacityOnCurrentThread(),
                "Oversized idatStream must shrink back to initial capacity after writeIfSupported");
        assertArrayEquals(encodedBytes, streamOut.toByteArray(), "Sequential byte and stream outputs must match");

        final BufferedImage decodedNoisy = ImageIO.read(new ByteArrayInputStream(encodedBytes));
        assertNotNull(decodedNoisy);
        assertArrayEquals(noisyPixels, decodedNoisy.getRGB(0, 0, noisyWidth, noisyHeight, null, 0, noisyWidth));

        // 20,000x1 RGBA scanline is 80,001 bytes, exceeding the 64 KiB row buffer cap.
        final int wideWidth = 20_000;
        final BufferedImage wideImage = new BufferedImage(wideWidth, 1, BufferedImage.TYPE_INT_ARGB);
        final int[] widePixels = ((DataBufferInt) wideImage.getRaster().getDataBuffer()).getData();
        for (int i = 0; i < widePixels.length; i++) {
            widePixels[i] = rng.nextInt();
        }

        final byte[] wideBytes = FastPngEncoder.encodeArgbToBytes(widePixels, wideWidth, 1);
        assertEquals(
                0,
                FastPngEncoder.retainedEncoderRowBufferLengthOnCurrentThread(),
                "Oversized sequential rowBuffer must shrink after encodeArgbToBytes");

        final ByteArrayOutputStream wideStreamOut = new ByteArrayOutputStream();
        assertTrue(FastPngEncoder.writeIfSupported(wideImage, wideStreamOut));
        assertEquals(
                0,
                FastPngEncoder.retainedEncoderRowBufferLengthOnCurrentThread(),
                "Oversized sequential rowBuffer must shrink after writeIfSupported");
        assertArrayEquals(wideBytes, wideStreamOut.toByteArray(), "Wide sequential outputs must stay bit-identical");

        final BufferedImage decodedWide = ImageIO.read(new ByteArrayInputStream(wideBytes));
        assertNotNull(decodedWide);
        assertArrayEquals(widePixels, decodedWide.getRGB(0, 0, wideWidth, 1, null, 0, wideWidth));
    }

    @Test
    void sequentialStreamIoExceptionStillTrimsOversizedBuffers() throws IOException {
        final Random rng = new Random(0xE880801L);

        final int noisyWidth = 1600;
        final int noisyHeight = 655;
        final BufferedImage noisyImage = new BufferedImage(noisyWidth, noisyHeight, BufferedImage.TYPE_INT_ARGB);
        final int[] noisyPixels = ((DataBufferInt) noisyImage.getRaster().getDataBuffer()).getData();
        for (int i = 0; i < noisyPixels.length; i++) {
            noisyPixels[i] = rng.nextInt();
        }

        final OutputStream failingStream = new OutputStream() {
            private int written;

            @Override
            public void write(final int b) throws IOException {
                written++;
                if (written > 16) {
                    throw new IOException("simulated stream failure");
                }
            }

            @Override
            public void write(final byte[] b, final int off, final int len) throws IOException {
                written += len;
                if (written > 16) {
                    throw new IOException("simulated stream failure");
                }
            }
        };

        assertThrows(IOException.class, () -> FastPngEncoder.writeIfSupported(noisyImage, failingStream));
        assertEquals(
                FastPngEncoder.INITIAL_IDAT_BYTES,
                FastPngEncoder.retainedIdatCapacityOnCurrentThread(),
                "IOException during writeSequentialPng must still trim oversized idatStream");

        final int wideWidth = 20_000;
        final BufferedImage wideImage = new BufferedImage(wideWidth, 1, BufferedImage.TYPE_INT_ARGB);
        final int[] widePixels = ((DataBufferInt) wideImage.getRaster().getDataBuffer()).getData();
        for (int i = 0; i < widePixels.length; i++) {
            widePixels[i] = rng.nextInt();
        }
        assertThrows(IOException.class, () -> FastPngEncoder.writeIfSupported(wideImage, failingStream));
        assertEquals(
                0,
                FastPngEncoder.retainedEncoderRowBufferLengthOnCurrentThread(),
                "IOException during writeSequentialPng must still trim oversized rowBuffer");

        // Follow-up encode on the same thread remains bit-identical after exception cleanup.
        final byte[] expected = FastPngEncoder.encodeArgbToBytes(widePixels, wideWidth, 1);
        final ByteArrayOutputStream followUp = new ByteArrayOutputStream();
        assertTrue(FastPngEncoder.writeIfSupported(wideImage, followUp));
        assertArrayEquals(expected, followUp.toByteArray());
    }

    @Test
    void scratchHoldersDoNotRetainDeflaterInstances() {
        for (final Class<?> nested : FastPngEncoder.class.getDeclaredClasses()) {
            if ("EncoderScratch".equals(nested.getSimpleName())
                    || "RawDeflaterScratch".equals(nested.getSimpleName())) {
                for (final Field field : nested.getDeclaredFields()) {
                    assertFalse(
                            Deflater.class.isAssignableFrom(field.getType()),
                            nested.getSimpleName() + " must not retain a Deflater field: " + field.getName());
                }
            }
        }
    }

    private static void assertSubimageRejected(final BufferedImage image, final String label) throws IOException {
        assertFalse(FastPngEncoder.isLosslessSupported(image), "isLosslessSupported: " + label);
        assertNull(FastPngEncoder.encodeLosslessIfSupported(image), "encodeLosslessIfSupported: " + label);

        final ByteArrayOutputStream losslessOut = new ByteArrayOutputStream();
        assertFalse(FastPngEncoder.writeLosslessIfSupported(image, losslessOut), "writeLosslessIfSupported: " + label);
        assertEquals(0, losslessOut.size(), "no bytes written on fallback: " + label);

        if (image.getType() == BufferedImage.TYPE_INT_ARGB) {
            final ByteArrayOutputStream argbOut = new ByteArrayOutputStream();
            assertFalse(FastPngEncoder.writeIfSupported(image, argbOut), "writeIfSupported: " + label);
            assertEquals(0, argbOut.size(), "no bytes written on writeIfSupported fallback: " + label);
            assertNull(FastPngEncoder.extractIntArgbData(image), "extractIntArgbData: " + label);
        }
    }
}
