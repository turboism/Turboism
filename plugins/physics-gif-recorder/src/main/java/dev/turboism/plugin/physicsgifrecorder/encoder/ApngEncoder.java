package dev.turboism.plugin.physicsgifrecorder.encoder;

import java.awt.Color;
import java.awt.image.BufferedImage;
import java.awt.image.ComponentSampleModel;
import java.awt.image.DataBufferByte;
import java.awt.image.DataBufferInt;
import java.awt.image.IndexColorModel;
import java.awt.image.SinglePixelPackedSampleModel;
import java.awt.image.WritableRaster;
import java.io.BufferedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.zip.CRC32;
import java.util.zip.Deflater;

/**
 * Streams an animated PNG without any external encoder.
 *
 * <p>Animated PNG is the second export format because it needs no optimizer and no extra program:
 * the whole animation is written here, frame by frame, and the frame count is patched into the
 * animation control chunk when the last frame lands. Every frame covers the full canvas with blend
 * op SOURCE and dispose op NONE, which keeps the writer simple and the output unambiguous.</p>
 *
 * <p>Frames must all have the same size. Call {@link #close()} exactly once; it patches the frame
 * count and writes the trailing chunk.</p>
 */
public final class ApngEncoder implements AutoCloseable {

    private static final byte[] PNG_SIGNATURE = {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1A, '\n'};
    private static final byte[] TYPE_IHDR = {'I', 'H', 'D', 'R'};
    private static final byte[] TYPE_ACTL = {'a', 'c', 'T', 'L'};
    private static final byte[] TYPE_FCTL = {'f', 'c', 'T', 'L'};
    private static final byte[] TYPE_IDAT = {'I', 'D', 'A', 'T'};
    private static final byte[] TYPE_FDAT = {'f', 'd', 'A', 'T'};
    private static final byte[] TYPE_IEND = {'I', 'E', 'N', 'D'};
    private static final byte[] EMPTY_DATA = new byte[0];
    private static final int CHANNEL_COUNT = 4;
    private static final int BIT_DEPTH = 8;
    private static final int COLOR_TYPE_RGBA = 6;
    private static final int COMPRESSION_DEFLATE = 0;
    private static final int FILTER_ADAPTIVE = 0;
    private static final int INTERLACE_NONE = 0;
    private static final int DISPOSE_OP_NONE = 0;
    private static final int BLEND_OP_SOURCE = 0;
    private static final int DEFAULT_DELAY_DENOMINATOR = 1000;
    private static final int FILTER_TYPE_NONE = 0;
    private static final int CHUNK_OVERHEAD = 12;
    private static final int ACTL_SEQUENCE_LENGTH = 8;
    private static final int FCTL_LENGTH = 26;
    private static final int INDEX_COLOR_TABLE_SIZE = 256;
    private static final int BUFFER_FLOOR_BYTES = 1 << 16;
    private static final int DEFLATE_LEVEL = Deflater.BEST_SPEED;
    private static final int IHDR_LENGTH = 13;
    private static final int CHUNK_TYPE_IHDR = ('I' << 24) | ('H' << 16) | ('D' << 8) | 'R';
    private static final int CHUNK_TYPE_PLTE = ('P' << 24) | ('L' << 16) | ('T' << 8) | 'E';
    private static final int CHUNK_TYPE_IDAT = ('I' << 24) | ('D' << 16) | ('A' << 8) | 'T';
    private static final int CHUNK_TYPE_IEND = ('I' << 24) | ('E' << 16) | ('N' << 8) | 'D';
    private static final int CHUNK_TYPE_TRNS = ('t' << 24) | ('R' << 16) | ('N' << 8) | 'S';
    private static final int CHUNK_TYPE_ACTL = ('a' << 24) | ('c' << 16) | ('T' << 8) | 'L';
    private static final int CHUNK_TYPE_FCTL = ('f' << 24) | ('c' << 16) | ('T' << 8) | 'L';
    private static final int CHUNK_TYPE_FDAT = ('f' << 24) | ('d' << 16) | ('A' << 8) | 'T';
    private static final int CRITICAL_CHUNK_BIT = 0x20000000;

    private final Path destination;
    private final int width;
    private final int height;
    private final int rawLength;
    private final DataOutputStream output;
    private final CRC32 crc = new CRC32();
    private final byte[] frameControlBuffer = new byte[FCTL_LENGTH];
    private final byte[] sequencePrefix = new byte[4];
    private final long animationControlDataOffset;
    /** Bytes written so far, so the frame-count patch lands on the animation chunk data. */
    private long position;

    private FrameCompressionContext sequentialContext;
    private int[] indexedPalette;
    private IndexColorModel lastIndexColorModel;
    private int sequence;
    private int frameCount;
    private boolean closed;

    /**
     * Encodes a sequence of lossless PNG frame files directly into a true-color RGBA animated PNG.
     *
     * <p>Unlike {@link #write(Path, Path, int)}, this entry point never passes through 256-color GIF
     * quantization. When {@code transparentBackground} is {@code true} and the target size matches
     * the captured dimensions, every RGBA pixel is preserved bit-for-bit.</p>
     *
     * @param pngFrames ordered staged PNG frame files, never {@code null} or empty
     * @param destination file to write, never {@code null}
     * @param delayMillis per-frame delay in milliseconds
     * @param targetWidth requested output width in pixels, at least 1
     * @param targetHeight requested output height in pixels, at least 1
     * @param transparentBackground {@code true} to keep alpha, {@code false} to flatten onto
     *     {@code backgroundColor}
     * @param backgroundColor matte color when {@code transparentBackground} is {@code false}
     * @throws IOException when a frame cannot be read or the destination cannot be written
     * @throws InterruptedException when the calling thread is interrupted between frames
     */
    public static void writeFrames(
            final List<Path> pngFrames,
            final Path destination,
            final int delayMillis,
            final int targetWidth,
            final int targetHeight,
            final boolean transparentBackground,
            final Color backgroundColor)
            throws IOException, InterruptedException {
        writeFrames(
                pngFrames,
                destination,
                delayMillis,
                targetWidth,
                targetHeight,
                transparentBackground,
                backgroundColor,
                null);
    }

    /**
     * Encodes a sequence of lossless PNG frame files directly into a true-color RGBA animated PNG,
     * reporting frame progress synchronously to {@code progress} when provided.
     *
     * @param pngFrames ordered staged PNG frame files, never {@code null} or empty
     * @param destination file to write, never {@code null}
     * @param delayMillis per-frame delay in milliseconds
     * @param targetWidth requested output width in pixels, at least 1
     * @param targetHeight requested output height in pixels, at least 1
     * @param transparentBackground {@code true} to keep alpha, {@code false} to flatten onto
     *     {@code backgroundColor}
     * @param backgroundColor matte color when {@code transparentBackground} is {@code false}
     * @param progress optional progress listener invoked synchronously after each frame
     * @throws IOException when a frame cannot be read or the destination cannot be written
     * @throws InterruptedException when the calling thread is interrupted between frames
     */
    public static void writeFrames(
            final List<Path> pngFrames,
            final Path destination,
            final int delayMillis,
            final int targetWidth,
            final int targetHeight,
            final boolean transparentBackground,
            final Color backgroundColor,
            final ExportProgressListener progress)
            throws IOException, InterruptedException {
        Objects.requireNonNull(pngFrames, "pngFrames");
        Objects.requireNonNull(destination, "destination");
        if (pngFrames.isEmpty()) {
            throw new IOException("recorded animation has no frames");
        }
        final int total = pngFrames.size();
        final int poolCapacity = OrderedParallelFramePipeline.defaultWorkerCount(total);
        try (var encoder = new ApngEncoder(destination, targetWidth, targetHeight);
                var compressionPool =
                        new FrameCompressionContextPool(targetWidth, targetHeight, encoder.rawLength, poolCapacity)) {
            OrderedParallelFramePipeline.processInOrder(
                    pngFrames,
                    (index, framePath) -> {
                        if (transparentBackground) {
                            final byte[] passthrough = tryExtractPassthroughIdat(framePath, targetWidth, targetHeight);
                            if (passthrough != null) {
                                return passthrough;
                            }
                        }
                        final BufferedImage decoded = FrameImageProcessor.readPng(framePath);
                        final BufferedImage prepared = FrameImageProcessor.prepare(
                                decoded, targetWidth, targetHeight, transparentBackground, backgroundColor);
                        return compressFrameWithPool(prepared, targetWidth, targetHeight, compressionPool);
                    },
                    (index, compressed) -> {
                        encoder.appendCompressed(compressed, delayMillis);
                        if (progress != null) {
                            progress.onProgress(ExportProgressListener.Phase.ENCODING, index + 1, total);
                        }
                    });
        }
    }

    /**
     * Rewrites a recorded GIF as an animated PNG.
     *
     * <p>The recorder always captures into an intermediate GIF, so both formats share one capture
     * path and only the export step differs. Frames keep the captured size and gain the given delay.</p>
     *
     * @param source recorded GIF
     * @param destination file to write
     * @param delayMillis per-frame delay
     * @throws IOException when either file cannot be read or written
     */
    public static void write(final Path source, final Path destination, final int delayMillis) throws IOException {
        try (var input = javax.imageio.ImageIO.createImageInputStream(source.toFile())) {
            final var reader =
                    javax.imageio.ImageIO.getImageReadersByFormatName("gif").next();
            try {
                reader.setInput(input);
                final int frames = reader.getNumImages(true);
                if (frames <= 0) throw new IOException("recorded animation has no frames");
                final BufferedImage first = reader.read(0);
                try (var encoder = new ApngEncoder(destination, first.getWidth(), first.getHeight())) {
                    encoder.append(first, delayMillis);
                    for (int index = 1; index < frames; index++) {
                        encoder.append(reader.read(index), delayMillis);
                    }
                }
            } finally {
                reader.dispose();
            }
        }
    }

    /**
     * Opens the file and writes the header plus a zero frame count.
     *
     * @param destination file to write; an existing file is truncated
     * @param width frame width in pixels
     * @param height frame height in pixels
     * @throws IOException when the file cannot be created
     */
    public ApngEncoder(final Path destination, final int width, final int height) throws IOException {
        if (width <= 0 || height <= 0) throw new IllegalArgumentException("frame size must be positive");
        this.destination = destination;
        this.width = width;
        this.height = height;
        this.rawLength = rawScanlineLength(width, height);
        initFrameControlBuffer();
        final OutputStream file = new BufferedOutputStream(Files.newOutputStream(destination), BUFFER_FLOOR_BYTES);
        this.output = new DataOutputStream(file);
        boolean initialized = false;
        IOException initFailure = null;
        try {
            output.write(PNG_SIGNATURE);
            position = PNG_SIGNATURE.length;
            writeHeader();
            // The patch target is the animation chunk's data, which starts after its length and type.
            animationControlDataOffset = position + 4L + TYPE_ACTL.length;
            writeChunk(TYPE_ACTL, animationControl(0));
            initialized = true;
        } catch (IOException failure) {
            initFailure = failure;
            throw failure;
        } finally {
            if (!initialized) {
                try {
                    output.close();
                } catch (IOException closeFailure) {
                    if (initFailure != null) {
                        initFailure.addSuppressed(closeFailure);
                    } else {
                        throw closeFailure;
                    }
                }
            }
        }
    }

    /**
     * Appends one frame.
     *
     * @param frame pixels to append; must match the declared size
     * @param delayMillis how long the frame stays visible
     * @throws IOException when the frame cannot be written
     */
    public void append(final BufferedImage frame, final int delayMillis) throws IOException {
        if (closed) throw new IllegalStateException("animated PNG is already closed");
        if (frame.getWidth() != width || frame.getHeight() != height) {
            throw new IOException("frame size changed during recording");
        }
        final FrameCompressionContext context = ensureSequentialContext();
        final int compressedLength = compressFrame(frame, context);
        appendCompressed(context.compressedBuffer.buffer(), compressedLength, delayMillis);
    }

    private void appendCompressed(final byte[] compressed, final int delayMillis) throws IOException {
        if (closed) throw new IllegalStateException("animated PNG is already closed");
        appendCompressed(compressed, compressed.length, delayMillis);
    }

    private void appendCompressed(final byte[] compressed, final int compressedLength, final int delayMillis)
            throws IOException {
        final byte[] control = frameControl(sequence++, delayMillis);
        writeChunk(TYPE_FCTL, control);
        if (frameCount == 0) {
            writeChunk(TYPE_IDAT, compressed, 0, compressedLength);
        } else {
            writeFrameDataChunk(sequence++, compressed, compressedLength);
        }
        frameCount++;
    }

    private static byte[] tryExtractPassthroughIdat(final Path framePath, final int targetWidth, final int targetHeight)
            throws IOException {
        final byte[] png = Files.readAllBytes(framePath);
        return extractPassthroughIdat(png, targetWidth, targetHeight);
    }

    static byte[] extractPassthroughIdat(final byte[] png, final int targetWidth, final int targetHeight) {
        if (png == null || png.length < PNG_SIGNATURE.length + CHUNK_OVERHEAD + IHDR_LENGTH + CHUNK_OVERHEAD) {
            return null;
        }
        for (int i = 0; i < PNG_SIGNATURE.length; i++) {
            if (png[i] != PNG_SIGNATURE[i]) {
                return null;
            }
        }
        int offset = PNG_SIGNATURE.length;
        boolean seenIhdr = false;
        boolean seenIdat = false;
        boolean idatFinished = false;
        boolean seenIend = false;
        int idatCount = 0;
        int firstIdatChunkOffset = -1;
        int firstIdatDataOffset = -1;
        int firstIdatLength = 0;
        int totalIdatLength = 0;

        while (offset <= png.length - CHUNK_OVERHEAD) {
            final int chunkLength = readInt(png, offset);
            if (chunkLength < 0) {
                return null;
            }
            final int dataOffset = offset + 8;
            final long nextOffsetLong = (long) dataOffset + chunkLength + 4L;
            if (nextOffsetLong > png.length) {
                return null;
            }
            final int chunkType = readInt(png, offset + 4);
            if (!seenIhdr) {
                if (chunkType != CHUNK_TYPE_IHDR || chunkLength != IHDR_LENGTH) {
                    return null;
                }
                if (readInt(png, dataOffset) != targetWidth
                        || readInt(png, dataOffset + 4) != targetHeight
                        || (png[dataOffset + 8] & 0xFF) != BIT_DEPTH
                        || (png[dataOffset + 9] & 0xFF) != COLOR_TYPE_RGBA
                        || (png[dataOffset + 10] & 0xFF) != COMPRESSION_DEFLATE
                        || (png[dataOffset + 11] & 0xFF) != FILTER_ADAPTIVE
                        || (png[dataOffset + 12] & 0xFF) != INTERLACE_NONE) {
                    return null;
                }
                seenIhdr = true;
            } else if (chunkType == CHUNK_TYPE_IDAT) {
                if (idatFinished) {
                    return null;
                }
                if (chunkLength > Integer.MAX_VALUE - totalIdatLength) {
                    return null;
                }
                if (idatCount == 0) {
                    firstIdatChunkOffset = offset;
                    firstIdatDataOffset = dataOffset;
                    firstIdatLength = chunkLength;
                }
                seenIdat = true;
                idatCount++;
                totalIdatLength += chunkLength;
            } else if (chunkType == CHUNK_TYPE_IEND) {
                if (chunkLength != 0 || nextOffsetLong != png.length) {
                    return null;
                }
                seenIend = true;
                break;
            } else if (chunkType == CHUNK_TYPE_IHDR
                    || chunkType == CHUNK_TYPE_PLTE
                    || chunkType == CHUNK_TYPE_TRNS
                    || chunkType == CHUNK_TYPE_ACTL
                    || chunkType == CHUNK_TYPE_FCTL
                    || chunkType == CHUNK_TYPE_FDAT
                    || (chunkType & CRITICAL_CHUNK_BIT) == 0) {
                return null;
            } else if (seenIdat) {
                idatFinished = true;
            }
            offset = (int) nextOffsetLong;
        }

        if (!seenIhdr || !seenIend || totalIdatLength <= 0) {
            return null;
        }
        if (idatCount == 1) {
            return Arrays.copyOfRange(png, firstIdatDataOffset, firstIdatDataOffset + firstIdatLength);
        }
        final byte[] combined = new byte[totalIdatLength];
        int copyOffset = firstIdatChunkOffset;
        int dstOffset = 0;
        int remaining = idatCount;
        while (remaining > 0) {
            final int chunkLength = readInt(png, copyOffset);
            System.arraycopy(png, copyOffset + 8, combined, dstOffset, chunkLength);
            dstOffset += chunkLength;
            copyOffset += CHUNK_OVERHEAD + chunkLength;
            remaining--;
        }
        return combined;
    }

    private static byte[] compressFrameWithPool(
            final BufferedImage frame,
            final int expectedWidth,
            final int expectedHeight,
            final FrameCompressionContextPool pool)
            throws IOException {
        if (frame.getWidth() != expectedWidth || frame.getHeight() != expectedHeight) {
            throw new IOException("frame size changed during recording");
        }
        final FrameCompressionContext context = pool.acquire();
        try {
            if (!extractIntScanlinesInto(frame, expectedWidth, expectedHeight, context.rawScanlines)
                    && !extractAbgrByteScanlinesInto(frame, expectedWidth, expectedHeight, context.rawScanlines)) {
                extractFallbackScanlinesInto(
                        frame,
                        expectedWidth,
                        expectedHeight,
                        context.rawScanlines,
                        context.ensureRowBuffer(expectedWidth));
            }
            final int compressedLength = context.deflateScanlines();
            return Arrays.copyOf(context.compressedBuffer.buffer(), compressedLength);
        } finally {
            pool.release(context);
        }
    }

    static boolean extractAbgrByteScanlinesInto(
            final BufferedImage frame, final int width, final int height, final byte[] target) {
        if (frame.getType() != BufferedImage.TYPE_4BYTE_ABGR) {
            return false;
        }
        final WritableRaster raster = frame.getRaster();
        if (raster.getMinX() != 0 || raster.getMinY() != 0) {
            return false;
        }
        if (!(raster.getDataBuffer() instanceof DataBufferByte dataBuffer) || dataBuffer.getNumBanks() != 1) {
            return false;
        }
        if (!(raster.getSampleModel() instanceof ComponentSampleModel sampleModel)
                || sampleModel.getNumBands() != CHANNEL_COUNT
                || sampleModel.getPixelStride() != CHANNEL_COUNT) {
            return false;
        }
        final int[] bankIndices = sampleModel.getBankIndices();
        final int[] bandOffsets = sampleModel.getBandOffsets();
        if (bankIndices.length != CHANNEL_COUNT
                || bankIndices[0] != 0
                || bankIndices[1] != 0
                || bankIndices[2] != 0
                || bankIndices[3] != 0
                || bandOffsets.length != CHANNEL_COUNT
                || bandOffsets[0] != 3
                || bandOffsets[1] != 2
                || bandOffsets[2] != 1
                || bandOffsets[3] != 0) {
            return false;
        }
        final int scanlineStride = sampleModel.getScanlineStride();
        final int rowByteLength = Math.multiplyExact(width, CHANNEL_COUNT);
        final int baseX = -raster.getSampleModelTranslateX();
        final int baseY = -raster.getSampleModelTranslateY();
        if (scanlineStride < rowByteLength || baseX < 0 || baseY < 0) {
            return false;
        }
        final byte[] data = dataBuffer.getData();
        final long start = (long) dataBuffer.getOffset() + (long) baseY * scanlineStride + (long) baseX * CHANNEL_COUNT;
        final long end = start + (long) (height - 1) * scanlineStride + rowByteLength;
        if (start < 0 || end > data.length) {
            return false;
        }
        int srcRowOffset = (int) start;
        int dstOffset = 0;
        for (int y = 0; y < height; y++) {
            target[dstOffset++] = (byte) FILTER_TYPE_NONE;
            int src = srcRowOffset;
            final int srcEnd = srcRowOffset + rowByteLength;
            while (src < srcEnd) {
                final byte a = data[src];
                final byte b = data[src + 1];
                final byte g = data[src + 2];
                final byte r = data[src + 3];
                target[dstOffset++] = r;
                target[dstOffset++] = g;
                target[dstOffset++] = b;
                target[dstOffset++] = a;
                src += CHANNEL_COUNT;
            }
            srcRowOffset += scanlineStride;
        }
        return true;
    }

    private static void extractFallbackScanlinesInto(
            final BufferedImage frame, final int width, final int height, final byte[] target, final int[] rowBuffer) {
        int dstOffset = 0;
        for (int y = 0; y < height; y++) {
            frame.getRGB(0, y, width, 1, rowBuffer, 0, width);
            target[dstOffset++] = (byte) FILTER_TYPE_NONE;
            for (int x = 0; x < width; x++) {
                final int argb = rowBuffer[x];
                target[dstOffset++] = (byte) (argb >> 16);
                target[dstOffset++] = (byte) (argb >> 8);
                target[dstOffset++] = (byte) argb;
                target[dstOffset++] = (byte) (argb >>> 24);
            }
        }
    }

    private static int rawScanlineLength(final int width, final int height) {
        return Math.multiplyExact(Math.addExact(Math.multiplyExact(width, CHANNEL_COUNT), 1), height);
    }

    private static boolean extractIntScanlinesInto(
            final BufferedImage frame, final int width, final int height, final byte[] target) {
        final int type = frame.getType();
        if (type != BufferedImage.TYPE_INT_ARGB && type != BufferedImage.TYPE_INT_RGB) {
            return false;
        }
        final WritableRaster raster = frame.getRaster();
        if (raster.getMinX() != 0 || raster.getMinY() != 0) {
            return false;
        }
        if (!(raster.getDataBuffer() instanceof DataBufferInt dataBuffer) || dataBuffer.getNumBanks() != 1) {
            return false;
        }
        if (!(raster.getSampleModel() instanceof SinglePixelPackedSampleModel sampleModel)) {
            return false;
        }
        final int scanlineStride = sampleModel.getScanlineStride();
        final int baseX = -raster.getSampleModelTranslateX();
        final int baseY = -raster.getSampleModelTranslateY();
        if (scanlineStride < width || baseX < 0 || baseY < 0) {
            return false;
        }
        final int[] data = dataBuffer.getData();
        final long start = (long) dataBuffer.getOffset() + (long) baseY * scanlineStride + baseX;
        final long end = start + (long) (height - 1) * scanlineStride + width;
        if (start < 0 || end > data.length) {
            return false;
        }
        int srcOffset = (int) start;
        int dstOffset = 0;
        if (type == BufferedImage.TYPE_INT_ARGB) {
            for (int y = 0; y < height; y++) {
                target[dstOffset++] = (byte) FILTER_TYPE_NONE;
                for (int x = 0; x < width; x++) {
                    final int argb = data[srcOffset + x];
                    target[dstOffset++] = (byte) (argb >> 16);
                    target[dstOffset++] = (byte) (argb >> 8);
                    target[dstOffset++] = (byte) argb;
                    target[dstOffset++] = (byte) (argb >>> 24);
                }
                srcOffset += scanlineStride;
            }
        } else {
            for (int y = 0; y < height; y++) {
                target[dstOffset++] = (byte) FILTER_TYPE_NONE;
                for (int x = 0; x < width; x++) {
                    final int rgb = data[srcOffset + x];
                    target[dstOffset++] = (byte) (rgb >> 16);
                    target[dstOffset++] = (byte) (rgb >> 8);
                    target[dstOffset++] = (byte) rgb;
                    target[dstOffset++] = (byte) 0xFF;
                }
                srcOffset += scanlineStride;
            }
        }
        return true;
    }

    /**
     * Writes the real frame count over the placeholder and appends the trailing chunk.
     *
     * @throws IOException when the file cannot be finished
     */
    @Override
    public void close() throws IOException {
        if (closed) return;
        closed = true;
        try (output) {
            writeChunk(TYPE_IEND, EMPTY_DATA);
            output.flush();
        } finally {
            if (sequentialContext != null) {
                sequentialContext.close();
            }
        }
        // Patch after the stream closes: one writer owns the file at a time.
        patchAnimationControl();
    }

    /**
     * Writes the final frame count into the animation chunk and refreshes that chunk's checksum.
     *
     * @throws IOException when the file cannot be reopened for the patch
     */
    private void patchAnimationControl() throws IOException {
        final byte[] data = animationControl(frameCount);
        crc.reset();
        crc.update(TYPE_ACTL);
        crc.update(data);
        try (var file = new java.io.RandomAccessFile(destination.toFile(), "rw")) {
            file.seek(animationControlDataOffset);
            file.write(data);
            file.writeInt((int) crc.getValue());
        }
    }

    private void writeHeader() throws IOException {
        final byte[] header = new byte[13];
        writeInt(header, 0, width);
        writeInt(header, 4, height);
        header[8] = (byte) BIT_DEPTH;
        header[9] = (byte) COLOR_TYPE_RGBA;
        header[10] = (byte) COMPRESSION_DEFLATE;
        header[11] = (byte) FILTER_ADAPTIVE;
        header[12] = (byte) INTERLACE_NONE;
        writeChunk(TYPE_IHDR, header);
    }

    private byte[] animationControl(final int frames) {
        final byte[] data = new byte[ACTL_SEQUENCE_LENGTH];
        writeInt(data, 0, frames);
        writeInt(data, 4, 0);
        return data;
    }

    private void initFrameControlBuffer() {
        writeInt(frameControlBuffer, 4, width);
        writeInt(frameControlBuffer, 8, height);
        writeInt(frameControlBuffer, 12, 0);
        writeInt(frameControlBuffer, 16, 0);
        frameControlBuffer[22] = (byte) (DEFAULT_DELAY_DENOMINATOR >> 8);
        frameControlBuffer[23] = (byte) DEFAULT_DELAY_DENOMINATOR;
        frameControlBuffer[24] = (byte) DISPOSE_OP_NONE;
        frameControlBuffer[25] = (byte) BLEND_OP_SOURCE;
    }

    private byte[] frameControl(final int sequenceNumber, final int delayMillis) {
        writeInt(frameControlBuffer, 0, sequenceNumber);
        final int delay = Math.max(0, delayMillis);
        frameControlBuffer[20] = (byte) (delay >> 8);
        frameControlBuffer[21] = (byte) delay;
        return frameControlBuffer;
    }

    private FrameCompressionContext ensureSequentialContext() {
        if (sequentialContext == null) {
            sequentialContext = new FrameCompressionContext(rawLength);
        }
        return sequentialContext;
    }

    /** Encodes one frame as filter type NONE scanlines into the reusable deflate buffer. */
    private int compressFrame(final BufferedImage frame, final FrameCompressionContext context) {
        extractScanlines(frame, context);
        return context.deflateScanlines();
    }

    private void extractScanlines(final BufferedImage frame, final FrameCompressionContext context) {
        if (extractIndexedByteScanlines(frame, context.rawScanlines)) {
            return;
        }
        if (extractIntScanlinesInto(frame, width, height, context.rawScanlines)) {
            return;
        }
        if (extractAbgrByteScanlinesInto(frame, width, height, context.rawScanlines)) {
            return;
        }
        extractFallbackScanlinesInto(frame, width, height, context.rawScanlines, context.ensureRowBuffer(width));
    }

    private boolean extractIndexedByteScanlines(final BufferedImage frame, final byte[] target) {
        if (!(frame.getColorModel() instanceof IndexColorModel indexColorModel)) {
            return false;
        }
        final WritableRaster raster = frame.getRaster();
        if (raster.getMinX() != 0 || raster.getMinY() != 0) {
            return false;
        }
        if (!(raster.getDataBuffer() instanceof DataBufferByte dataBuffer) || dataBuffer.getNumBanks() != 1) {
            return false;
        }
        if (!(raster.getSampleModel() instanceof ComponentSampleModel sampleModel)
                || sampleModel.getNumBands() != 1
                || sampleModel.getPixelStride() != 1
                || sampleModel.getBankIndices()[0] != 0) {
            return false;
        }
        final int scanlineStride = sampleModel.getScanlineStride();
        final int baseX = -raster.getSampleModelTranslateX();
        final int baseY = -raster.getSampleModelTranslateY();
        if (scanlineStride < width || baseX < 0 || baseY < 0) {
            return false;
        }
        final byte[] data = dataBuffer.getData();
        final long start =
                (long) dataBuffer.getOffset() + sampleModel.getBandOffsets()[0] + (long) baseY * scanlineStride + baseX;
        final long end = start + (long) (height - 1) * scanlineStride + width;
        if (start < 0 || end > data.length) {
            return false;
        }
        final int[] palette = paletteLookup(indexColorModel);
        int srcOffset = (int) start;
        int dstOffset = 0;
        for (int y = 0; y < height; y++) {
            target[dstOffset++] = (byte) FILTER_TYPE_NONE;
            for (int x = 0; x < width; x++) {
                final int argb = palette[data[srcOffset + x] & 0xFF];
                target[dstOffset++] = (byte) (argb >> 16);
                target[dstOffset++] = (byte) (argb >> 8);
                target[dstOffset++] = (byte) argb;
                target[dstOffset++] = (byte) (argb >>> 24);
            }
            srcOffset += scanlineStride;
        }
        return true;
    }

    private int[] paletteLookup(final IndexColorModel colorModel) {
        if (indexedPalette == null) {
            indexedPalette = new int[INDEX_COLOR_TABLE_SIZE];
        }
        if (!colorModel.equals(lastIndexColorModel)) {
            for (int index = 0; index < INDEX_COLOR_TABLE_SIZE; index++) {
                indexedPalette[index] = colorModel.getRGB(index);
            }
            lastIndexColorModel = colorModel;
        }
        return indexedPalette;
    }

    private void writeChunk(final byte[] type, final byte[] data) throws IOException {
        writeChunk(type, data, 0, data.length);
    }

    private void writeChunk(final byte[] type, final byte[] data, final int offset, final int length)
            throws IOException {
        position += (long) CHUNK_OVERHEAD + length;
        output.writeInt(length);
        output.write(type);
        output.write(data, offset, length);
        crc.reset();
        crc.update(type);
        crc.update(data, offset, length);
        output.writeInt((int) crc.getValue());
    }

    private void writeFrameDataChunk(final int sequenceNumber, final byte[] data, final int length) throws IOException {
        final int payloadLength = 4 + length;
        position += (long) CHUNK_OVERHEAD + payloadLength;
        writeInt(sequencePrefix, 0, sequenceNumber);
        output.writeInt(payloadLength);
        output.write(TYPE_FDAT);
        output.write(sequencePrefix);
        output.write(data, 0, length);
        crc.reset();
        crc.update(TYPE_FDAT);
        crc.update(sequencePrefix);
        crc.update(data, 0, length);
        output.writeInt((int) crc.getValue());
    }

    private static void writeInt(final byte[] target, final int offset, final int value) {
        target[offset] = (byte) (value >>> 24);
        target[offset + 1] = (byte) (value >>> 16);
        target[offset + 2] = (byte) (value >>> 8);
        target[offset + 3] = (byte) value;
    }

    private static int readInt(final byte[] source, final int offset) {
        return ((source[offset] & 0xFF) << 24)
                | ((source[offset + 1] & 0xFF) << 16)
                | ((source[offset + 2] & 0xFF) << 8)
                | (source[offset + 3] & 0xFF);
    }

    private static final class FrameCompressionContext implements AutoCloseable {

        private final Deflater deflater = new Deflater(DEFLATE_LEVEL);
        private final byte[] rawScanlines;
        private final byte[] deflateBuffer = new byte[BUFFER_FLOOR_BYTES];
        private final ReusableByteArrayOutputStream compressedBuffer;
        private int[] rowBuffer;

        FrameCompressionContext(final int rawLength) {
            this.rawScanlines = new byte[rawLength];
            this.compressedBuffer = new ReusableByteArrayOutputStream(Math.max(BUFFER_FLOOR_BYTES, rawLength / 4));
        }

        int[] ensureRowBuffer(final int width) {
            if (rowBuffer == null || rowBuffer.length < width) {
                rowBuffer = new int[width];
            }
            return rowBuffer;
        }

        int deflateScanlines() {
            deflater.reset();
            deflater.setInput(rawScanlines);
            deflater.finish();
            compressedBuffer.reset();
            while (!deflater.finished()) {
                final int produced = deflater.deflate(deflateBuffer);
                compressedBuffer.write(deflateBuffer, 0, produced);
            }
            return compressedBuffer.size();
        }

        @Override
        public void close() {
            deflater.end();
        }
    }

    private static final class FrameCompressionContextPool implements AutoCloseable {

        private final int rawLength;
        private final ArrayBlockingQueue<FrameCompressionContext> idle;
        private final ConcurrentLinkedQueue<FrameCompressionContext> created = new ConcurrentLinkedQueue<>();

        FrameCompressionContextPool(final int width, final int height, final int rawLength, final int capacity) {
            if (width <= 0 || height <= 0) {
                throw new IllegalArgumentException("frame size must be positive");
            }
            this.rawLength = rawLength;
            this.idle = new ArrayBlockingQueue<>(Math.max(1, capacity));
        }

        FrameCompressionContext acquire() {
            final FrameCompressionContext pooled = idle.poll();
            if (pooled != null) {
                return pooled;
            }
            final FrameCompressionContext context = new FrameCompressionContext(rawLength);
            created.add(context);
            return context;
        }

        void release(final FrameCompressionContext context) {
            if (context == null) {
                return;
            }
            if (!idle.offer(context)) {
                context.close();
            }
        }

        @Override
        public void close() {
            idle.clear();
            FrameCompressionContext context;
            while ((context = created.poll()) != null) {
                context.close();
            }
        }
    }

    private static final class ReusableByteArrayOutputStream extends ByteArrayOutputStream {

        ReusableByteArrayOutputStream(final int initialCapacity) {
            super(initialCapacity);
        }

        byte[] buffer() {
            return buf;
        }
    }
}
