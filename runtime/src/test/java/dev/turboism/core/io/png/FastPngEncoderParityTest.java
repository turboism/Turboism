package dev.turboism.core.io.png;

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
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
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

        final WritableRaster smaller = parent.getRaster().createWritableChild(0, 0, 4, 4, 0, 0, null);
        final BufferedImage mismatchedRasterSize = new BufferedImage(8, 8, BufferedImage.TYPE_INT_ARGB) {
            @Override
            public WritableRaster getRaster() {
                return smaller;
            }
        };
        assertSubimageRejected(mismatchedRasterSize, "raster dimensions smaller than image");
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
        int checked = 0;
        for (final Class<?> nested : PngStripCompressor.class.getDeclaredClasses()) {
            if ("EncoderScratch".equals(nested.getSimpleName())
                    || "RawDeflaterScratch".equals(nested.getSimpleName())) {
                checked++;
                for (final Field field : nested.getDeclaredFields()) {
                    assertFalse(
                            Deflater.class.isAssignableFrom(field.getType()),
                            nested.getSimpleName() + " must not retain a Deflater field: " + field.getName());
                }
            }
        }
        assertEquals(2, checked, "Expected both EncoderScratch and RawDeflaterScratch to be verified");
    }

    @Test
    void sequentialEncodesReuseBoundedZlibDeflaterPoolAndStayBitIdentical() throws Exception {
        final int width = 128;
        final int height = 64;
        final int[] pixels = new int[width * height];
        final Random rng = new Random(0xD3F1A7E1L);
        for (int i = 0; i < pixels.length; i++) {
            pixels[i] = rng.nextInt();
        }

        final byte[] reference = FastPngEncoder.encodeArgbToBytes(pixels, width, height);
        assertTrue(FastPngEncoder.pooledZlibDeflaterCount() >= 1, "Sequential encode must populate zlib deflater pool");
        assertTrue(
                FastPngEncoder.pooledZlibDeflaterCount() <= FastPngEncoder.DEFLATER_POOL_CAPACITY,
                "Zlib deflater pool must not exceed capacity");

        for (int iteration = 0; iteration < 5; iteration++) {
            assertArrayEquals(
                    reference,
                    FastPngEncoder.encodeArgbToBytes(pixels, width, height),
                    "Repeated sequential encode must stay bit-identical on iteration " + iteration);
        }

        // Exception during row encoding must reset/release the Deflater without corrupting subsequent encodes.
        final int[] truncated = Arrays.copyOf(pixels, width);
        assertThrows(
                ArrayIndexOutOfBoundsException.class, () -> FastPngEncoder.encodeArgbToBytes(truncated, width, height));
        assertArrayEquals(
                reference,
                FastPngEncoder.encodeArgbToBytes(pixels, width, height),
                "Sequential encode after rowEncoder exception must stay bit-identical");

        // Concurrent callers exceeding pool capacity must keep output bit-identical and pool size bounded.
        final int callers = Math.max(16, FastPngEncoder.DEFLATER_POOL_CAPACITY * 2);
        final ExecutorService executor = Executors.newFixedThreadPool(callers);
        final CyclicBarrier startGate = new CyclicBarrier(callers);
        try {
            final List<Future<byte[]>> futures = new ArrayList<>(callers);
            for (int i = 0; i < callers; i++) {
                futures.add(executor.submit(() -> {
                    startGate.await();
                    return FastPngEncoder.encodeArgbToBytes(pixels, width, height);
                }));
            }
            for (final Future<byte[]> future : futures) {
                assertArrayEquals(reference, future.get(), "Concurrent sequential encodes must stay bit-identical");
            }
        } finally {
            executor.shutdownNow();
        }

        final int pooledAfterBurst = FastPngEncoder.pooledZlibDeflaterCount();
        assertTrue(pooledAfterBurst >= 1, "Zlib deflater pool must retain reusable instances after burst");
        assertTrue(
                pooledAfterBurst <= FastPngEncoder.DEFLATER_POOL_CAPACITY,
                "Zlib deflater pool must stay capped at DEFLATER_POOL_CAPACITY");
    }

    @Test
    void releaseZlibDeflaterEndsExcessAndFailedResetInstances() {
        for (int i = 0; i < FastPngEncoder.DEFLATER_POOL_CAPACITY; i++) {
            FastPngEncoder.releaseZlibDeflater(new Deflater(Deflater.BEST_SPEED));
        }
        assertEquals(FastPngEncoder.DEFLATER_POOL_CAPACITY, FastPngEncoder.pooledZlibDeflaterCount());

        final AtomicInteger excessResets = new AtomicInteger();
        final AtomicInteger excessEnds = new AtomicInteger();
        final Deflater excess = new Deflater(Deflater.BEST_SPEED) {
            @Override
            public void reset() {
                excessResets.incrementAndGet();
                super.reset();
            }

            @Override
            public void end() {
                excessEnds.incrementAndGet();
                super.end();
            }
        };
        FastPngEncoder.releaseZlibDeflater(excess);
        assertEquals(1, excessResets.get(), "Excess deflater must be reset before pool offer");
        assertEquals(1, excessEnds.get(), "Excess deflater must be ended when pool is full");
        assertEquals(FastPngEncoder.DEFLATER_POOL_CAPACITY, FastPngEncoder.pooledZlibDeflaterCount());

        final AtomicInteger failedEnds = new AtomicInteger();
        final Deflater failingReset = new Deflater(Deflater.BEST_SPEED) {
            @Override
            public void reset() {
                throw new IllegalStateException("simulated reset failure");
            }

            @Override
            public void end() {
                failedEnds.incrementAndGet();
                super.end();
            }
        };
        assertThrows(IllegalStateException.class, () -> FastPngEncoder.releaseZlibDeflater(failingReset));
        assertEquals(1, failedEnds.get(), "Deflater must be ended when reset() throws");
        assertEquals(FastPngEncoder.DEFLATER_POOL_CAPACITY, FastPngEncoder.pooledZlibDeflaterCount());
    }

    @Test
    void sequentialStreamEncodeMatchesBytesAcrossOverflowChunksAndHonorsInterrupt() throws IOException {
        final int width = 800;
        final int height = 400;
        final int[] pixels = new int[width * height];
        final Random rng = new Random(0xC404C3D1L);
        for (int i = 0; i < pixels.length; i++) {
            pixels[i] = rng.nextInt();
        }

        final byte[] expected = FastPngEncoder.encodeArgbToBytes(pixels, width, height, false, false);
        assertTrue(expected.length > FastPngEncoder.INITIAL_IDAT_BYTES, "Test payload must span multiple IDAT chunks");

        final ByteArrayOutputStream streamed = new ByteArrayOutputStream();
        assertTrue(FastPngEncoder.encodeArgbToStreamSequential(pixels, width, height, streamed, true));
        assertArrayEquals(expected, streamed.toByteArray());
        assertEquals(FastPngEncoder.INITIAL_IDAT_BYTES, FastPngEncoder.retainedIdatCapacityOnCurrentThread());

        final ByteArrayOutputStream abortedOut = new ByteArrayOutputStream();
        Thread.currentThread().interrupt();
        try {
            assertFalse(FastPngEncoder.encodeArgbToStreamSequential(pixels, width, height, abortedOut, true));
            assertTrue(Thread.currentThread().isInterrupted());
            assertEquals(0, abortedOut.size());
        } finally {
            Thread.interrupted();
        }
    }

    @Test
    void stridedArgbCropMatchesImageIoAndPreservesZeroAlphaRgb() throws IOException {
        final int fullWidth = 37;
        final int fullHeight = 29;
        final int[] pixels = new int[fullWidth * fullHeight];
        final Random rng = new Random(0x57A1D3D1L);
        for (int i = 0; i < pixels.length; i++) {
            pixels[i] = rng.nextInt();
        }
        // Explicitly include zero-alpha non-zero-RGB, semi-transparent, and opaque edge pixels.
        pixels[3 * fullWidth + 5] = 0x00123456;
        pixels[3 * fullWidth + 6] = 0x80ABCDEF;
        pixels[3 * fullWidth + 7] = 0xFF654321;

        final int[][] crops = {
            {0, 0, fullWidth, fullHeight},
            {5, 3, 17, 13},
            {0, 0, 11, 9},
            {fullWidth - 8, fullHeight - 7, 8, 7},
            {4, 10, 15, 1},
        };
        for (final int[] crop : crops) {
            final int x = crop[0];
            final int y = crop[1];
            final int w = crop[2];
            final int h = crop[3];
            final int offset = y * fullWidth + x;

            final byte[] fastBytes = FastPngEncoder.encodeArgbToBytes(pixels, offset, fullWidth, w, h);
            final BufferedImage expectedImg = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
            expectedImg.setRGB(0, 0, w, h, pixels, offset, fullWidth);
            final ByteArrayOutputStream refOut = new ByteArrayOutputStream();
            assertTrue(ImageIO.write(expectedImg, "png", refOut));

            final BufferedImage fastDecoded = ImageIO.read(new ByteArrayInputStream(fastBytes));
            final BufferedImage refDecoded = ImageIO.read(new ByteArrayInputStream(refOut.toByteArray()));
            assertEquals(w, fastDecoded.getWidth());
            assertEquals(h, fastDecoded.getHeight());
            for (int row = 0; row < h; row++) {
                for (int col = 0; col < w; col++) {
                    assertEquals(
                            refDecoded.getRGB(col, row),
                            fastDecoded.getRGB(col, row),
                            "crop (" + x + "," + y + "," + w + "," + h + ") mismatch at (" + col + "," + row + ")");
                }
            }
        }

        assertThrows(
                IllegalArgumentException.class, () -> FastPngEncoder.encodeArgbToBytes(pixels, -1, fullWidth, 4, 4));
        assertThrows(IllegalArgumentException.class, () -> FastPngEncoder.encodeArgbToBytes(pixels, 0, 3, 4, 4));
        assertThrows(
                IllegalArgumentException.class,
                () -> FastPngEncoder.encodeArgbToBytes(pixels, pixels.length - 2, fullWidth, 4, 1));
    }

    @Test
    void runtimeServiceLoaderBindsLosslessPngEncoderToFastPngEncoder() throws IOException {
        final int width = 16;
        final int height = 12;
        final int[] pixels = new int[width * height];
        for (int i = 0; i < pixels.length; i++) {
            pixels[i] = ((i * 17 & 0xFF) << 24) | ((i * 31 & 0xFF) << 16) | ((i * 47 & 0xFF) << 8) | (i & 0xFF);
        }

        final byte[] viaSdkCrop = dev.turboism.sdk.io.LosslessPngEncoder.encodeArgb(pixels, 2 * width + 3, width, 9, 7);
        final byte[] viaFastCrop = FastPngEncoder.encodeArgbToBytes(pixels, 2 * width + 3, width, 9, 7);
        assertArrayEquals(viaFastCrop, viaSdkCrop, "SDK LosslessPngEncoder must delegate to FastPngEncoder in runtime");

        final ByteArrayOutputStream sdkArgbStream = new ByteArrayOutputStream();
        dev.turboism.sdk.io.LosslessPngEncoder.writeArgb(pixels, width, height, sdkArgbStream);
        final ByteArrayOutputStream fastArgbStream = new ByteArrayOutputStream();
        FastPngEncoder.encodeArgbToStream(pixels, width, height, fastArgbStream);
        assertArrayEquals(fastArgbStream.toByteArray(), sdkArgbStream.toByteArray());

        final ByteArrayOutputStream sdkRgbStream = new ByteArrayOutputStream();
        dev.turboism.sdk.io.LosslessPngEncoder.writeRgb(pixels, width, height, sdkRgbStream);
        final ByteArrayOutputStream fastRgbStream = new ByteArrayOutputStream();
        FastPngEncoder.encodeIntRgbToStream(pixels, width, height, fastRgbStream);
        assertArrayEquals(fastRgbStream.toByteArray(), sdkRgbStream.toByteArray());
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
