package dev.turboism.adapter.cubism.optimization;

import dev.turboism.sdk.io.LosslessPngEncoder;
import java.io.IOException;
import java.io.OutputStream;

/**
 * Runtime {@link LosslessPngEncoder.Provider} backed by {@link FastPngEncoder}.
 */
public final class FastLosslessPngEncoderProvider implements LosslessPngEncoder.Provider {

    /** Creates the service provider instance for {@link java.util.ServiceLoader}. */
    public FastLosslessPngEncoderProvider() {}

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
}
