package dev.turboism.adapter.cubism.optimization.psd;

import dev.turboism.adapter.cubism.optimization.OptimizationAtlasHostNames;
import dev.turboism.core.reflect.HostClassCache;
import dev.turboism.core.reflect.HostHandleBinder;
import dev.turboism.core.reflect.ReflectCaches;
import dev.turboism.core.runtime.work.FatalErrors;
import java.awt.image.BufferedImage;
import java.awt.image.ComponentSampleModel;
import java.awt.image.DataBuffer;
import java.awt.image.DataBufferByte;
import java.awt.image.DataBufferInt;
import java.awt.image.SampleModel;
import java.awt.image.SinglePixelPackedSampleModel;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.reflect.Array;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.util.Arrays;

/**
 * Accelerates Cubism PSD layer channel extraction, PackBits RLE encoding, and RLE packet
 * serialization with single-pass raster reads and zero-allocation encoding.
 *
 * <p>Eliminates per-pixel {@link java.awt.Color} allocations, per-chunk {@code byte[]} copies,
 * and shared mutable static array races in {@code com.live2d.graphics.psd.layer.b} and
 * {@code com.live2d.graphics.psd.d.c} while preserving bit-identical output.</p>
 */
public final class PsdExportEncodeBridge {

    private static final int RGB_CHANNEL_COUNT = 3;
    private static final int RGBA_CHANNEL_COUNT = 4;
    private static final int RED_CHANNEL_INDEX = 0;
    private static final int GREEN_CHANNEL_INDEX = 1;
    private static final int BLUE_CHANNEL_INDEX = 2;
    private static final int ALPHA_CHANNEL_INDEX = 3;
    private static final int RLE_COMPRESSION_FLAG = 1;
    private static final int PACKBITS_CHUNK_SIZE = 128;
    private static final int INITIAL_HEADER_CAPACITY = 256;
    private static final int HEADER_ESTIMATE_MULTIPLIER = 2;
    private static final int CHUNK_HEADER_SAFETY_MARGIN = 2;
    private static final int HEADER_GROW_SHIFT = 1;
    private static final int REPEAT_PACKET_BYTES = 2;
    private static final int LITERAL_EXTRA_BYTES = 2;
    private static final int SINGLE_BYTE_LENGTH = 1;
    private static final int RED_SHIFT = 16;
    private static final int GREEN_SHIFT = 8;
    private static final int ALPHA_SHIFT = 24;
    private static final byte OPAQUE_ALPHA = (byte) 0xFF;

    private static final int SINGLE_BANK = 1;
    private static final int ZERO_OFFSET = 0;
    private static final int BYTES_PER_ABGR_PIXEL = 4;
    private static final int BYTES_PER_BGR_PIXEL = 3;
    private static final int ABGR_BAND_R = 3;
    private static final int ABGR_BAND_G = 2;
    private static final int ABGR_BAND_B = 1;
    private static final int ABGR_BAND_A = 0;
    private static final int BGR_BAND_R = 2;
    private static final int BGR_BAND_G = 1;
    private static final int BGR_BAND_B = 0;

    private static final String LAYER_CLASS = OptimizationAtlasHostNames.LAYER_CLASS;
    private static final String RESULT_CLASS = OptimizationAtlasHostNames.RESULT_CLASS;
    private static final String WRITER_CLASS = OptimizationAtlasHostNames.WRITER_CLASS;
    private static final String LAYER_CHANNELS_FIELD = OptimizationAtlasHostNames.LAYER_CHANNELS_FIELD;
    private static final String LAYER_COMPRESSION_FIELD = OptimizationAtlasHostNames.LAYER_COMPRESSION_FIELD;
    private static final String LAYER_RLE_INFO_FIELD = OptimizationAtlasHostNames.LAYER_RLE_INFO_FIELD;
    private static final String RLE_HEADERS_FIELD = OptimizationAtlasHostNames.RLE_HEADERS_FIELD;
    private static final String RLE_SCANLINE_LENGTHS_FIELD = OptimizationAtlasHostNames.RLE_SCANLINE_LENGTHS_FIELD;
    private static final String WRITER_POS_FIELD = OptimizationAtlasHostNames.WRITER_POS_FIELD;
    private static final String WRITER_BUF_FIELD = OptimizationAtlasHostNames.WRITER_BUF_FIELD;
    private static final int UINT16_BYTES = 2;
    private static final int HIGH_BYTE_SHIFT = 8;

    private static final Object HANDLES_LOCK = new Object();
    private static final ReflectCaches.PerClassLoaderCache<Handles> HANDLES_BY_LOADER = ReflectCaches.perClassLoader();
    private static volatile Handles lastHandles;

    private PsdExportEncodeBridge() {}

    /**
     * Extracts planar RGB/RGBA channels in one raster pass and encodes PackBits RLE metadata for
     * {@code com.live2d.graphics.psd.layer.b.<init>(BufferedImage, int)}.
     *
     * @param layer newly constructed host PSD layer image instance
     * @param image source layer image
     * @param channelCount requested channel count ({@code 3} for RGB or {@code 4} for RGBA)
     * @return {@code true} when channels and RLE metadata were populated; {@code false} to fall back
     */
    public static boolean tryInitializeLayerChannels(
            final Object layer, final BufferedImage image, final int channelCount) {
        if (layer == null
                || image == null
                || (channelCount != RGB_CHANNEL_COUNT && channelCount != RGBA_CHANNEL_COUNT)) {
            return false;
        }
        final int width = image.getWidth();
        final int height = image.getHeight();
        if (width <= 0 || height <= 0) {
            return false;
        }
        final long pixelCountLong = (long) width * height;
        if (pixelCountLong > Integer.MAX_VALUE) {
            return false;
        }
        final Handles handles = resolveHandles(layer.getClass().getClassLoader());
        if (handles == null) {
            return false;
        }
        try {
            final int pixelCount = (int) pixelCountLong;
            final byte[][] channels = new byte[channelCount][];
            final byte[] red = new byte[pixelCount];
            final byte[] green = new byte[pixelCount];
            final byte[] blue = new byte[pixelCount];
            final byte[] alpha = channelCount == RGBA_CHANNEL_COUNT ? new byte[pixelCount] : null;
            channels[RED_CHANNEL_INDEX] = red;
            channels[GREEN_CHANNEL_INDEX] = green;
            channels[BLUE_CHANNEL_INDEX] = blue;
            if (alpha != null) {
                channels[ALPHA_CHANNEL_INDEX] = alpha;
            }
            extractChannels(image, width, height, red, green, blue, alpha);

            final int[] compression = new int[channelCount];
            Arrays.fill(compression, RLE_COMPRESSION_FLAG);
            final Object[] rleInfos = (Object[]) Array.newInstance(handles.resultClass, channelCount);
            for (int ch = 0; ch < channelCount; ch++) {
                final RleEncoded encoded = encodePackBits(channels[ch], width);
                rleInfos[ch] = handles.newResult.invoke(encoded.scanlineLengths, encoded.headers);
            }

            handles.layerCompression.set(layer, compression);
            handles.layerRleInfo.set(layer, rleInfos);
            handles.layerChannels.set(layer, channels);
            return true;
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            return false;
        }
    }

    /**
     * Encodes PackBits RLE scanline lengths and packet headers for
     * {@code com.live2d.graphics.psd.d.c.b(byte[], int)} without chunk copies or static array races.
     *
     * @param codec host {@code com.live2d.graphics.psd.d.c} singleton instance
     * @param data planar channel bytes
     * @param width image width in pixels
     * @return host {@code c$a} metadata instance, or {@code null} to fall back
     */
    public static Object tryEncodeRle(final Object codec, final byte[] data, final int width) {
        if (codec == null || data == null || width <= 0 || data.length == 0 || data.length % width != 0) {
            return null;
        }
        final Handles handles = resolveHandles(codec.getClass().getClassLoader());
        if (handles == null) {
            return null;
        }
        try {
            final RleEncoded encoded = encodePackBits(data, width);
            return handles.newResult.invoke(encoded.scanlineLengths, encoded.headers);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            return null;
        }
    }

    /**
     * Writes PackBits RLE packets directly into the host writer backing buffer for
     * {@code com.live2d.graphics.psd.layer.b.a(byte[], int, com.live2d.graphics.psd.d.b)}.
     *
     * @param layer host PSD layer image instance
     * @param channel planar channel bytes
     * @param channelIndex target channel slot
     * @param writer host {@code com.live2d.graphics.psd.d.b} byte writer
     * @return {@code true} when packets were written directly; {@code false} to fall back
     */
    public static boolean tryWriteRleChannel(
            final Object layer, final byte[] channel, final int channelIndex, final Object writer) {
        if (layer == null || channel == null || writer == null || channelIndex < 0) {
            return false;
        }
        final Handles handles = resolveHandles(layer.getClass().getClassLoader());
        if (handles == null) {
            return false;
        }
        try {
            final Object[] rleInfos = (Object[]) handles.layerRleInfo.get(layer);
            if (rleInfos == null || channelIndex >= rleInfos.length) {
                return false;
            }
            final Object rleInfo = rleInfos[channelIndex];
            if (rleInfo == null) {
                return false;
            }
            final int[] headers = (int[]) handles.rleHeaders.get(rleInfo);
            final byte[] out = (byte[]) handles.writerBuffer.get(writer);
            final int startPos = handles.writerPos.getInt(writer);
            if (headers == null || out == null || startPos < 0) {
                return false;
            }

            int srcCheck = 0;
            int outBytesRequired = 0;
            for (final int header : headers) {
                final int runLen = Math.abs(header) + 1;
                if (srcCheck + runLen > channel.length) {
                    return false;
                }
                outBytesRequired += header < 0 ? REPEAT_PACKET_BYTES : (runLen + 1);
                srcCheck += runLen;
            }
            if (startPos + outBytesRequired > out.length) {
                return false;
            }

            int srcPos = 0;
            int outPos = startPos;
            for (final int header : headers) {
                final int runLen = Math.abs(header) + 1;
                if (header < 0) {
                    out[outPos++] = (byte) header;
                    out[outPos++] = channel[srcPos];
                } else {
                    out[outPos++] = (byte) header;
                    System.arraycopy(channel, srcPos, out, outPos, runLen);
                    outPos += runLen;
                }
                srcPos += runLen;
            }
            handles.writerPos.setInt(writer, outPos);
            return true;
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            return false;
        }
    }

    /**
     * Serializes all PSD layer channels directly into one exact-sized {@code byte[]} for
     * {@code com.live2d.graphics.psd.layer.b.f()}, eliminating per-scanline {@code ByteBuffer} and
     * per-packet {@code byte[]} allocations.
     *
     * @param layer host PSD layer image instance
     * @return serialized PSD channel data bytes, or {@code null} to fall back
     */
    public static byte[] trySerializeLayer(final Object layer) {
        if (layer == null) {
            return null;
        }
        final Handles handles = resolveHandles(layer.getClass().getClassLoader());
        if (handles == null) {
            return null;
        }
        try {
            final byte[][] channels = (byte[][]) handles.layerChannels.get(layer);
            final int[] compression = (int[]) handles.layerCompression.get(layer);
            final Object[] rleInfos = (Object[]) handles.layerRleInfo.get(layer);
            if (channels == null
                    || compression == null
                    || rleInfos == null
                    || channels.length != compression.length
                    || channels.length != rleInfos.length) {
                return null;
            }
            final int channelCount = channels.length;
            final int[][] allScanlineLengths = new int[channelCount][];
            final int[][] allHeaders = new int[channelCount][];
            long totalBytesLong = 0L;
            for (int ch = 0; ch < channelCount; ch++) {
                final byte[] channel = channels[ch];
                if (channel == null) {
                    return null;
                }
                totalBytesLong += UINT16_BYTES;
                final Object rleInfo = rleInfos[ch];
                if (rleInfo == null) {
                    totalBytesLong += channel.length;
                } else {
                    final int[] scanLens = (int[]) handles.rleScanlineLengths.get(rleInfo);
                    final int[] headers = (int[]) handles.rleHeaders.get(rleInfo);
                    if (scanLens == null || headers == null) {
                        return null;
                    }
                    allScanlineLengths[ch] = scanLens;
                    allHeaders[ch] = headers;
                    totalBytesLong += (long) scanLens.length * UINT16_BYTES;
                    for (final int len : scanLens) {
                        if (len < 0) {
                            return null;
                        }
                        totalBytesLong += len;
                    }
                }
            }
            if (totalBytesLong > Integer.MAX_VALUE) {
                return null;
            }
            final int totalBytes = (int) totalBytesLong;
            final byte[] out = new byte[totalBytes];
            int pos = 0;
            for (int ch = 0; ch < channelCount; ch++) {
                final int comp = compression[ch];
                out[pos++] = (byte) (comp >>> HIGH_BYTE_SHIFT);
                out[pos++] = (byte) comp;
                final byte[] channel = channels[ch];
                final int[] scanLens = allScanlineLengths[ch];
                if (scanLens == null) {
                    System.arraycopy(channel, 0, out, pos, channel.length);
                    pos += channel.length;
                } else {
                    for (final int len : scanLens) {
                        out[pos++] = (byte) (len >>> HIGH_BYTE_SHIFT);
                        out[pos++] = (byte) len;
                    }
                    final int[] headers = allHeaders[ch];
                    int srcPos = 0;
                    for (final int header : headers) {
                        final int runLen = Math.abs(header) + 1;
                        if (srcPos + runLen > channel.length) {
                            return null;
                        }
                        if (header < 0) {
                            if (pos + REPEAT_PACKET_BYTES > totalBytes) {
                                return null;
                            }
                            out[pos++] = (byte) header;
                            out[pos++] = channel[srcPos];
                        } else {
                            if (pos + runLen + 1 > totalBytes) {
                                return null;
                            }
                            out[pos++] = (byte) header;
                            System.arraycopy(channel, srcPos, out, pos, runLen);
                            pos += runLen;
                        }
                        srcPos += runLen;
                    }
                }
            }
            if (pos != totalBytes) {
                return null;
            }
            return out;
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            return null;
        }
    }

    /**
     * Computes exact PackBits RLE scanline lengths and packet headers matching
     * {@code com.live2d.graphics.psd.d.c.b(byte[], int)}.
     */
    static RleEncoded encodePackBits(final byte[] data, final int width) {
        final int height = data.length / width;
        final int[] scanlineLengths = new int[height];
        final int fullChunksPerRow = width / PACKBITS_CHUNK_SIZE;
        final int tailChunkLen = width % PACKBITS_CHUNK_SIZE;
        final int estimatedHeaders =
                Math.max(INITIAL_HEADER_CAPACITY, height * (fullChunksPerRow + 1) * HEADER_ESTIMATE_MULTIPLIER);
        int[] headers = new int[estimatedHeaders];
        int headerCount = 0;
        int offset = 0;

        for (int row = 0; row < height; row++) {
            int rowEncodedBytes = 0;
            for (int c = 0; c <= fullChunksPerRow; c++) {
                final int chunkLen = c < fullChunksPerRow ? PACKBITS_CHUNK_SIZE : tailChunkLen;
                if (chunkLen == 0) {
                    continue;
                }
                final int requiredCapacity = headerCount + chunkLen + CHUNK_HEADER_SAFETY_MARGIN;
                if (requiredCapacity > headers.length) {
                    headers = ensureHeaderCapacity(headers, requiredCapacity);
                }
                if (chunkLen == SINGLE_BYTE_LENGTH) {
                    headers[headerCount++] = 0;
                    rowEncodedBytes += REPEAT_PACKET_BYTES;
                    offset += SINGLE_BYTE_LENGTH;
                    continue;
                }
                int repCount = 0;
                int litCount = 0;
                int encodedBytes = 0;
                byte prev = data[offset];
                final int lastIndex = chunkLen - 1;
                for (int i = 1; i < chunkLen; i++) {
                    final byte cur = data[offset + i];
                    if (prev == cur) {
                        if (litCount > 0) {
                            headers[headerCount++] = (byte) litCount;
                            encodedBytes += litCount + LITERAL_EXTRA_BYTES;
                            litCount = 0;
                            if (i == lastIndex) {
                                repCount = -1;
                            }
                        } else {
                            repCount++;
                        }
                    } else {
                        if (repCount > 0) {
                            headers[headerCount++] = (byte) (-repCount);
                            encodedBytes += REPEAT_PACKET_BYTES;
                            repCount = 0;
                            if (i == lastIndex) {
                                litCount++;
                            }
                        } else {
                            litCount++;
                            if (i == lastIndex) {
                                litCount++;
                            }
                        }
                    }
                    prev = cur;
                }
                if (repCount == -1) {
                    headers[headerCount++] = 0;
                    encodedBytes += REPEAT_PACKET_BYTES;
                } else if (repCount == 1) {
                    headers[headerCount++] = -1;
                    encodedBytes += REPEAT_PACKET_BYTES;
                } else if (repCount > 1) {
                    headers[headerCount++] = (byte) (-repCount);
                    encodedBytes += REPEAT_PACKET_BYTES;
                }
                if (litCount > 0) {
                    headers[headerCount++] = (byte) (litCount - 1);
                    encodedBytes += litCount + 1;
                }
                rowEncodedBytes += encodedBytes;
                offset += chunkLen;
            }
            scanlineLengths[row] = rowEncodedBytes;
        }
        return new RleEncoded(scanlineLengths, Arrays.copyOf(headers, headerCount));
    }

    private static int[] ensureHeaderCapacity(final int[] headers, final int required) {
        if (required <= headers.length) {
            return headers;
        }
        final int nextLength = Math.max(required, headers.length << HEADER_GROW_SHIFT);
        return Arrays.copyOf(headers, nextLength);
    }

    static void extractChannels(
            final BufferedImage image,
            final int width,
            final int height,
            final byte[] red,
            final byte[] green,
            final byte[] blue,
            final byte[] alpha) {
        final int pixelCount = width * height;
        if (isCompactIntImage(image, BufferedImage.TYPE_INT_ARGB, width)) {
            final int[] src = ((DataBufferInt) image.getRaster().getDataBuffer()).getData();
            if (alpha != null) {
                for (int i = 0; i < pixelCount; i++) {
                    final int argb = src[i];
                    red[i] = (byte) (argb >>> RED_SHIFT);
                    green[i] = (byte) (argb >>> GREEN_SHIFT);
                    blue[i] = (byte) argb;
                    alpha[i] = (byte) (argb >>> ALPHA_SHIFT);
                }
            } else {
                for (int i = 0; i < pixelCount; i++) {
                    final int argb = src[i];
                    red[i] = (byte) (argb >>> RED_SHIFT);
                    green[i] = (byte) (argb >>> GREEN_SHIFT);
                    blue[i] = (byte) argb;
                }
            }
            return;
        }
        if (isCompactIntImage(image, BufferedImage.TYPE_INT_RGB, width)) {
            final int[] src = ((DataBufferInt) image.getRaster().getDataBuffer()).getData();
            for (int i = 0; i < pixelCount; i++) {
                final int rgb = src[i];
                red[i] = (byte) (rgb >>> RED_SHIFT);
                green[i] = (byte) (rgb >>> GREEN_SHIFT);
                blue[i] = (byte) rgb;
            }
            if (alpha != null) {
                Arrays.fill(alpha, OPAQUE_ALPHA);
            }
            return;
        }
        if (isCompact4ByteAbgr(image, width)) {
            final byte[] src = ((DataBufferByte) image.getRaster().getDataBuffer()).getData();
            if (alpha != null) {
                for (int i = 0, p = 0; i < pixelCount; i++, p += BYTES_PER_ABGR_PIXEL) {
                    alpha[i] = src[p + ABGR_BAND_A];
                    blue[i] = src[p + ABGR_BAND_B];
                    green[i] = src[p + ABGR_BAND_G];
                    red[i] = src[p + ABGR_BAND_R];
                }
            } else {
                for (int i = 0, p = 0; i < pixelCount; i++, p += BYTES_PER_ABGR_PIXEL) {
                    blue[i] = src[p + ABGR_BAND_B];
                    green[i] = src[p + ABGR_BAND_G];
                    red[i] = src[p + ABGR_BAND_R];
                }
            }
            return;
        }
        if (isCompact3ByteBgr(image, width)) {
            final byte[] src = ((DataBufferByte) image.getRaster().getDataBuffer()).getData();
            for (int i = 0, p = 0; i < pixelCount; i++, p += BYTES_PER_BGR_PIXEL) {
                blue[i] = src[p + BGR_BAND_B];
                green[i] = src[p + BGR_BAND_G];
                red[i] = src[p + BGR_BAND_R];
            }
            if (alpha != null) {
                Arrays.fill(alpha, OPAQUE_ALPHA);
            }
            return;
        }
        final int[] row = new int[width];
        for (int y = 0; y < height; y++) {
            image.getRGB(0, y, width, 1, row, 0, width);
            final int rowOffset = y * width;
            if (alpha != null) {
                for (int x = 0; x < width; x++) {
                    final int argb = row[x];
                    final int dst = rowOffset + x;
                    red[dst] = (byte) (argb >>> RED_SHIFT);
                    green[dst] = (byte) (argb >>> GREEN_SHIFT);
                    blue[dst] = (byte) argb;
                    alpha[dst] = (byte) (argb >>> ALPHA_SHIFT);
                }
            } else {
                for (int x = 0; x < width; x++) {
                    final int argb = row[x];
                    final int dst = rowOffset + x;
                    red[dst] = (byte) (argb >>> RED_SHIFT);
                    green[dst] = (byte) (argb >>> GREEN_SHIFT);
                    blue[dst] = (byte) argb;
                }
            }
        }
    }

    private static boolean isCompactIntImage(final BufferedImage image, final int expectedType, final int width) {
        if (image.getType() != expectedType) {
            return false;
        }
        final DataBuffer buffer = image.getRaster().getDataBuffer();
        if (!(buffer instanceof DataBufferInt)
                || buffer.getNumBanks() != SINGLE_BANK
                || buffer.getOffset() != ZERO_OFFSET) {
            return false;
        }
        final SampleModel model = image.getRaster().getSampleModel();
        return model instanceof SinglePixelPackedSampleModel sppsm && sppsm.getScanlineStride() == width;
    }

    private static boolean isCompact4ByteAbgr(final BufferedImage image, final int width) {
        if (image.getType() != BufferedImage.TYPE_4BYTE_ABGR) {
            return false;
        }
        final DataBuffer buffer = image.getRaster().getDataBuffer();
        if (!(buffer instanceof DataBufferByte)
                || buffer.getNumBanks() != SINGLE_BANK
                || buffer.getOffset() != ZERO_OFFSET) {
            return false;
        }
        final SampleModel model = image.getRaster().getSampleModel();
        if (!(model instanceof ComponentSampleModel csm)) {
            return false;
        }
        final int[] offsets = csm.getBandOffsets();
        return csm.getPixelStride() == BYTES_PER_ABGR_PIXEL
                && csm.getScanlineStride() == width * BYTES_PER_ABGR_PIXEL
                && offsets.length == BYTES_PER_ABGR_PIXEL
                && offsets[0] == ABGR_BAND_R
                && offsets[1] == ABGR_BAND_G
                && offsets[2] == ABGR_BAND_B
                && offsets[3] == ABGR_BAND_A;
    }

    private static boolean isCompact3ByteBgr(final BufferedImage image, final int width) {
        if (image.getType() != BufferedImage.TYPE_3BYTE_BGR) {
            return false;
        }
        final DataBuffer buffer = image.getRaster().getDataBuffer();
        if (!(buffer instanceof DataBufferByte)
                || buffer.getNumBanks() != SINGLE_BANK
                || buffer.getOffset() != ZERO_OFFSET) {
            return false;
        }
        final SampleModel model = image.getRaster().getSampleModel();
        if (!(model instanceof ComponentSampleModel csm)) {
            return false;
        }
        final int[] offsets = csm.getBandOffsets();
        return csm.getPixelStride() == BYTES_PER_BGR_PIXEL
                && csm.getScanlineStride() == width * BYTES_PER_BGR_PIXEL
                && offsets.length == BYTES_PER_BGR_PIXEL
                && offsets[0] == BGR_BAND_R
                && offsets[1] == BGR_BAND_G
                && offsets[2] == BGR_BAND_B;
    }

    private static Handles resolveHandles(final ClassLoader loader) {
        if (loader == null) {
            return null;
        }
        final Handles cached = lastHandles;
        if (cached != null && cached.loader == loader) {
            return cached;
        }
        final Handles found = HANDLES_BY_LOADER.getOrNull(loader);
        if (found != null) {
            lastHandles = found;
            return found;
        }
        synchronized (HANDLES_LOCK) {
            final Handles retry = HANDLES_BY_LOADER.getOrNull(loader);
            if (retry != null) {
                lastHandles = retry;
                return retry;
            }
            try {
                final Class<?> layerClass = HostClassCache.load(loader, LAYER_CLASS, false);
                final Class<?> resultClass = HostClassCache.load(loader, RESULT_CLASS, false);
                final Class<?> writerClass = HostClassCache.load(loader, WRITER_CLASS, false);

                final Field layerChannels = HostHandleBinder.declaredField(layerClass, LAYER_CHANNELS_FIELD);
                final Field layerCompression = HostHandleBinder.declaredField(layerClass, LAYER_COMPRESSION_FIELD);
                final Field layerRleInfo = HostHandleBinder.declaredField(layerClass, LAYER_RLE_INFO_FIELD);
                final Field rleHeaders = HostHandleBinder.declaredField(resultClass, RLE_HEADERS_FIELD);
                final Field rleScanlineLengths =
                        HostHandleBinder.declaredField(resultClass, RLE_SCANLINE_LENGTHS_FIELD);
                final Field writerPos = HostHandleBinder.declaredField(writerClass, WRITER_POS_FIELD);
                final Field writerBuffer = HostHandleBinder.declaredField(writerClass, WRITER_BUF_FIELD);

                layerChannels.setAccessible(true);
                layerCompression.setAccessible(true);
                layerRleInfo.setAccessible(true);
                rleHeaders.setAccessible(true);
                rleScanlineLengths.setAccessible(true);
                writerPos.setAccessible(true);
                writerBuffer.setAccessible(true);

                final Constructor<?> resultCtor =
                        HostHandleBinder.declaredConstructorMember(resultClass, int[].class, int[].class);
                resultCtor.setAccessible(true);
                final MethodHandle newResult = MethodHandles.lookup().unreflectConstructor(resultCtor);

                final Handles created = new Handles(
                        loader,
                        resultClass,
                        layerChannels,
                        layerCompression,
                        layerRleInfo,
                        rleHeaders,
                        rleScanlineLengths,
                        writerPos,
                        writerBuffer,
                        newResult);
                HANDLES_BY_LOADER.putIfAbsent(loader, created);
                lastHandles = created;
                return created;
            } catch (final Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                return null;
            }
        }
    }

    record RleEncoded(int[] scanlineLengths, int[] headers) {}

    private static final class Handles {
        final ClassLoader loader;
        final Class<?> resultClass;
        final Field layerChannels;
        final Field layerCompression;
        final Field layerRleInfo;
        final Field rleHeaders;
        final Field rleScanlineLengths;
        final Field writerPos;
        final Field writerBuffer;
        final MethodHandle newResult;

        Handles(
                final ClassLoader loader,
                final Class<?> resultClass,
                final Field layerChannels,
                final Field layerCompression,
                final Field layerRleInfo,
                final Field rleHeaders,
                final Field rleScanlineLengths,
                final Field writerPos,
                final Field writerBuffer,
                final MethodHandle newResult) {
            this.loader = loader;
            this.resultClass = resultClass;
            this.layerChannels = layerChannels;
            this.layerCompression = layerCompression;
            this.layerRleInfo = layerRleInfo;
            this.rleHeaders = rleHeaders;
            this.rleScanlineLengths = rleScanlineLengths;
            this.writerPos = writerPos;
            this.writerBuffer = writerBuffer;
            this.newResult = newResult;
        }
    }
}
