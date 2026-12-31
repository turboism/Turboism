package dev.turboism.sdk.io;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.io.OutputStream;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;

final class LosslessPngEncoderTest {

    @Test
    void encodeArgbDelegatesToProviderAndFallsBackToImageIoWithExactPixelParity() throws Exception {
        final int fullWidth = 11;
        final int fullHeight = 9;
        final int[] argb = new int[fullWidth * fullHeight];
        for (int y = 0; y < fullHeight; y++) {
            for (int x = 0; x < fullWidth; x++) {
                final int a = (x == 0 && y == 0) ? 0 : ((x * 29 + y * 43) & 0xFF);
                final int r = (x * 23 + 17) & 0xFF;
                final int g = (y * 31 + 11) & 0xFF;
                final int b = ((x + y) * 19 + 5) & 0xFF;
                argb[y * fullWidth + x] = (a << 24) | (r << 16) | (g << 8) | b;
            }
        }

        final int cropX = 3;
        final int cropY = 2;
        final int cropW = 6;
        final int cropH = 5;
        final int offset = cropY * fullWidth + cropX;

        final byte[] sentinel = new byte[] {(byte) 0x89, 0x50, 0x4E, 0x47};
        final AtomicBoolean providerCalled = new AtomicBoolean();
        final LosslessPngEncoder.Provider customProvider = new LosslessPngEncoder.Provider() {
            @Override
            public byte[] encodeArgb(
                    final int[] pixels,
                    final int actualOffset,
                    final int actualStride,
                    final int width,
                    final int height) {
                providerCalled.set(true);
                assertEquals(offset, actualOffset);
                assertEquals(fullWidth, actualStride);
                assertEquals(cropW, width);
                assertEquals(cropH, height);
                return sentinel;
            }

            @Override
            public boolean writeArgb(final int[] pixels, final int width, final int height, final OutputStream output)
                    throws IOException {
                output.write(sentinel);
                return true;
            }

            @Override
            public boolean writeRgb(final int[] pixels, final int width, final int height, final OutputStream output)
                    throws IOException {
                output.write(sentinel);
                return true;
            }
        };

        assertArrayEquals(
                sentinel, LosslessPngEncoder.encodeArgb(argb, offset, fullWidth, cropW, cropH, customProvider));
        assertTrue(providerCalled.get());

        // Fallback when provider is null or returns null or throws a non-fatal exception.
        final byte[] nullProviderBytes = LosslessPngEncoder.encodeArgb(argb, offset, fullWidth, cropW, cropH, null);
        final byte[] declinedProviderBytes =
                LosslessPngEncoder.encodeArgb(argb, offset, fullWidth, cropW, cropH, decliningProvider());
        final byte[] failingProviderBytes = LosslessPngEncoder.encodeArgb(
                argb, offset, fullWidth, cropW, cropH, throwingProvider(new IllegalStateException("boom")));

        assertDecodedCropMatches(nullProviderBytes, argb, offset, fullWidth, cropW, cropH);
        assertDecodedCropMatches(declinedProviderBytes, argb, offset, fullWidth, cropW, cropH);
        assertDecodedCropMatches(failingProviderBytes, argb, offset, fullWidth, cropW, cropH);

        // Full-frame convenience overload.
        final byte[] fullBytes = LosslessPngEncoder.encodeArgb(argb, fullWidth, fullHeight);
        assertDecodedCropMatches(fullBytes, argb, 0, fullWidth, fullWidth, fullHeight);
    }

    @Test
    void writeArgbAndWriteRgbSupportProviderDelegationFallbackAndPartialWriteGuard() throws Exception {
        final int width = 5;
        final int height = 4;
        final int[] argb = new int[width * height];
        final int[] rgb = new int[width * height];
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                final int r = (x * 40) & 0xFF;
                final int g = (y * 50) & 0xFF;
                final int b = 0x99;
                argb[y * width + x] = (((0x40 * (y + 1) - 1) & 0xFF) << 24) | (r << 16) | (g << 8) | b;
                rgb[y * width + x] = (r << 16) | (g << 8) | b;
            }
        }

        final ByteArrayOutputStream argbOut = new ByteArrayOutputStream();
        LosslessPngEncoder.writeArgb(argb, width, height, argbOut, decliningProvider());
        assertDecodedCropMatches(argbOut.toByteArray(), argb, 0, width, width, height);

        final ByteArrayOutputStream rgbOut = new ByteArrayOutputStream();
        LosslessPngEncoder.writeRgb(rgb, width, height, rgbOut, decliningProvider());
        final BufferedImage decodedRgb = ImageIO.read(new ByteArrayInputStream(rgbOut.toByteArray()));
        assertNotNull(decodedRgb);
        assertEquals(width, decodedRgb.getWidth());
        assertEquals(height, decodedRgb.getHeight());
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                assertEquals(0xFF000000 | rgb[y * width + x], decodedRgb.getRGB(x, y));
            }
        }

        // If a provider writes partial bytes and then returns false, do not silently append ImageIO bytes.
        final LosslessPngEncoder.Provider partialProvider = new LosslessPngEncoder.Provider() {
            @Override
            public byte[] encodeArgb(
                    final int[] pixels, final int offset, final int scanlineStride, final int w, final int h) {
                return null;
            }

            @Override
            public boolean writeArgb(final int[] pixels, final int w, final int h, final OutputStream output)
                    throws IOException {
                output.write(42);
                return false;
            }

            @Override
            public boolean writeRgb(final int[] pixels, final int w, final int h, final OutputStream output)
                    throws IOException {
                output.write(42);
                return false;
            }
        };
        assertThrows(
                IOException.class,
                () -> LosslessPngEncoder.writeArgb(argb, width, height, new ByteArrayOutputStream(), partialProvider));
        assertThrows(
                IOException.class,
                () -> LosslessPngEncoder.writeRgb(rgb, width, height, new ByteArrayOutputStream(), partialProvider));

        // InterruptedIOException must propagate instead of falling back.
        assertThrows(
                InterruptedIOException.class,
                () -> LosslessPngEncoder.writeArgb(
                        argb,
                        width,
                        height,
                        new ByteArrayOutputStream(),
                        throwingProvider(new InterruptedIOException("cancelled"))));
    }

    @Test
    void validatesArgbRegionBounds() {
        final int[] pixels = new int[16];
        assertThrows(NullPointerException.class, () -> LosslessPngEncoder.encodeArgb(null, 0, 4, 4, 4));
        assertThrows(IllegalArgumentException.class, () -> LosslessPngEncoder.encodeArgb(pixels, 0, 4, 0, 4));
        assertThrows(IllegalArgumentException.class, () -> LosslessPngEncoder.encodeArgb(pixels, -1, 4, 4, 4));
        assertThrows(IllegalArgumentException.class, () -> LosslessPngEncoder.encodeArgb(pixels, 0, 3, 4, 4));
        assertThrows(IllegalArgumentException.class, () -> LosslessPngEncoder.encodeArgb(pixels, 1, 4, 4, 4));
    }

    private static LosslessPngEncoder.Provider decliningProvider() {
        return new LosslessPngEncoder.Provider() {
            @Override
            public byte[] encodeArgb(
                    final int[] argb, final int offset, final int scanlineStride, final int width, final int height) {
                return null;
            }

            @Override
            public boolean writeArgb(final int[] argb, final int width, final int height, final OutputStream output) {
                return false;
            }

            @Override
            public boolean writeRgb(final int[] rgb, final int width, final int height, final OutputStream output) {
                return false;
            }
        };
    }

    private static LosslessPngEncoder.Provider throwingProvider(final Exception failure) {
        return new LosslessPngEncoder.Provider() {
            @Override
            public byte[] encodeArgb(
                    final int[] argb, final int offset, final int scanlineStride, final int width, final int height)
                    throws IOException {
                if (failure instanceof IOException io) {
                    throw io;
                }
                throw (RuntimeException) failure;
            }

            @Override
            public boolean writeArgb(final int[] argb, final int width, final int height, final OutputStream output)
                    throws IOException {
                if (failure instanceof IOException io) {
                    throw io;
                }
                throw (RuntimeException) failure;
            }

            @Override
            public boolean writeRgb(final int[] rgb, final int width, final int height, final OutputStream output)
                    throws IOException {
                if (failure instanceof IOException io) {
                    throw io;
                }
                throw (RuntimeException) failure;
            }
        };
    }

    private static void assertDecodedCropMatches(
            final byte[] pngBytes,
            final int[] sourceArgb,
            final int offset,
            final int stride,
            final int width,
            final int height)
            throws IOException {
        final BufferedImage decoded = ImageIO.read(new ByteArrayInputStream(pngBytes));
        assertNotNull(decoded);
        assertEquals(width, decoded.getWidth());
        assertEquals(height, decoded.getHeight());
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                assertEquals(
                        sourceArgb[offset + y * stride + x], decoded.getRGB(x, y), "mismatch at (" + x + "," + y + ")");
            }
        }
    }
}
