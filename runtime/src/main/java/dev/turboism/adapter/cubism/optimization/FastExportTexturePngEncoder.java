package dev.turboism.adapter.cubism.optimization;

import dev.turboism.sdk.cubism.model.CubismExportTexture;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.io.OutputStream;
import java.util.Objects;

/**
 * Runtime {@link CubismExportTexture.PngEncoder} SPI implementation backed by
 * {@link FastPngEncoder}.
 *
 * <p>Registered via {@code META-INF/services} on the runtime classpath so both runtime command
 * exports and plugins (such as MCP) running inside the Turboism host automatically encode
 * {@link CubismExportTexture} instances without copying or exposing the backing pixel array.</p>
 */
public final class FastExportTexturePngEncoder implements CubismExportTexture.PngEncoder {

    /** Public no-arg constructor required by {@link java.util.ServiceLoader}. */
    public FastExportTexturePngEncoder() {}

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
