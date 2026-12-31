package dev.turboism.core.io.png;

import dev.turboism.sdk.cubism.model.CubismExportTexture;
import dev.turboism.sdk.io.LosslessPngEncoder;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.io.OutputStream;
import java.util.Objects;

/**
 * Runtime {@link CubismExportTexture.PngEncoder} and {@link LosslessPngEncoder.Provider} SPI
 * implementation backed by {@link FastPngEncoder}.
 *
 * <p>Registered via {@code META-INF/services} on the runtime classpath so both runtime command
 * exports and plugins (such as MCP and Physics GIF Recorder) running inside the Turboism host
 * automatically encode lossless PNGs without copying or exposing implementation-internal classes.</p>
 */
public final class FastExportTexturePngEncoder implements CubismExportTexture.PngEncoder, LosslessPngEncoder.Provider {

    /** Public no-arg constructor required by {@link java.util.ServiceLoader}. */
    public FastExportTexturePngEncoder() {}

    @Override
    public byte[] encodeArgb(
            final int[] argb, final int offset, final int scanlineStride, final int width, final int height)
            throws IOException {
        return FastPngEncoder.encodeArgbToBytes(argb, offset, scanlineStride, width, height);
    }

    @Override
    public boolean writeArgb(final int[] argb, final int width, final int height, final OutputStream output)
            throws IOException {
        FastPngEncoder.encodeArgbToStream(argb, width, height, output);
        return true;
    }

    @Override
    public boolean writeRgb(final int[] rgb, final int width, final int height, final OutputStream output)
            throws IOException {
        FastPngEncoder.encodeIntRgbToStream(rgb, width, height, output);
        return true;
    }

    @Override
    public byte[] encodeArgbToBytes(
            final int[] argb, final int width, final int height, final boolean allowParallelStrips) throws IOException {
        Objects.requireNonNull(argb, "argb");
        final boolean checkInterrupt = !allowParallelStrips;
        final byte[] encoded =
                FastPngEncoder.encodeArgbToBytes(argb, width, height, allowParallelStrips, checkInterrupt);
        if (encoded == null) {
            throw new InterruptedIOException("PNG texture encoding interrupted");
        }
        return encoded;
    }

    @Override
    public void encodeArgbToStream(
            final int[] argb,
            final int width,
            final int height,
            final boolean allowParallelStrips,
            final OutputStream output)
            throws IOException {
        Objects.requireNonNull(argb, "argb");
        Objects.requireNonNull(output, "output");
        if (allowParallelStrips) {
            FastPngEncoder.encodeArgbToStream(argb, width, height, output);
            return;
        }
        final byte[] encoded = FastPngEncoder.encodeArgbToBytes(argb, width, height, false, true);
        if (encoded == null) {
            throw new InterruptedIOException("PNG texture encoding interrupted");
        }
        output.write(encoded);
    }
}
