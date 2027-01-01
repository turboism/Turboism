package dev.turboism.core.io.png;

import static dev.turboism.core.io.png.PngChunkWriter.EMPTY_BYTES;
import static dev.turboism.core.io.png.PngChunkWriter.drainDeflater;
import static dev.turboism.core.io.png.PngPixelSources.scanlineBytes;

import dev.turboism.core.io.png.PngChunkWriter.ChunkedByteBuffer;
import dev.turboism.core.io.png.PngChunkWriter.PngByteSink;
import dev.turboism.runtime.exec.RuntimeThreads;
import java.io.IOException;
import java.lang.ref.SoftReference;
import java.time.Duration;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.zip.Adler32;
import java.util.zip.CRC32;
import java.util.zip.Deflater;

/**
 * Sequential and parallel strip zlib compression, bounded {@link Deflater} pooling, and
 * thread-local scratch buffers for {@link FastPngEncoder}.
 */
final class PngStripCompressor {

    static final int SCRATCH_BUFFER_BYTES = 64 * 1024;
    static final int INITIAL_IDAT_BYTES = 256 * 1024;
    static final int MAX_RETAINED_IDAT_BYTES = 1024 * 1024;
    static final int MAX_RETAINED_ROW_BUFFER_BYTES = SCRATCH_BUFFER_BYTES;
    static final int IDAT_OVERFLOW_CHUNK_BYTES = INITIAL_IDAT_BYTES;
    static final int MAX_STRIP_WORKERS = 8;
    static final int MIN_STRIP_WORKERS = 1;
    // Strips outnumber lane workers, so a slow strip cannot idle a worker.
    // The layout depends only on image height, so every host writes the same bytes.
    static final int STRIPS_PER_WORKER = 4;
    static final int TARGET_STRIP_COUNT = STRIPS_PER_WORKER * MAX_STRIP_WORKERS;
    static final int DEFLATER_POOL_CAPACITY = stripWorkerCount();

    private static final int DEFLATE_LEVEL = Deflater.BEST_SPEED;
    private static final boolean DEFLATE_RAW = true;
    private static final int INITIAL_STRIP_BYTES = 64 * 1024;
    private static final int STRIP_OVERFLOW_CHUNK_BYTES = INITIAL_STRIP_BYTES;
    private static final long PARALLEL_ENCODE_PIXEL_THRESHOLD = 1_048_576L;
    private static final int MIN_STRIP_ROWS = 32;
    private static final int MIN_PARALLEL_STRIPS = 2;
    private static final int STRIP_QUEUE_CAPACITY = 1024;
    private static final Duration STRIP_IDLE_KEEP_ALIVE = Duration.ofSeconds(30L);
    private static final int INTERRUPT_CHECK_ROW_MASK = 63;
    private static final int INTERRUPTED_IDAT_LENGTH = -1;
    private static final String STRIP_WORKER_PREFIX = RuntimeThreads.THREAD_NAME_PREFIX + "-png-strip";

    private static final ArrayBlockingQueue<Deflater> ZLIB_DEFLATER_POOL =
            new ArrayBlockingQueue<>(DEFLATER_POOL_CAPACITY);
    private static final ArrayBlockingQueue<Deflater> RAW_DEFLATER_POOL =
            new ArrayBlockingQueue<>(DEFLATER_POOL_CAPACITY);
    private static final ThreadLocal<SoftReference<EncoderScratch>> SCRATCH = new ThreadLocal<>();
    private static final ThreadLocal<SoftReference<RawDeflaterScratch>> RAW_SCRATCH = new ThreadLocal<>();
    private static final ThreadLocal<Boolean> ON_STRIP_WORKER = ThreadLocal.withInitial(() -> Boolean.FALSE);
    static final ThreadPoolExecutor STRIP_LANE = createStripLane();

    private PngStripCompressor() {}

    static int stripWorkerCount() {
        return Math.max(
                MIN_STRIP_WORKERS,
                Math.min(MAX_STRIP_WORKERS, Runtime.getRuntime().availableProcessors()));
    }

    static boolean shouldEncodeParallel(final int width, final int height) {
        return (long) width * height >= PARALLEL_ENCODE_PIXEL_THRESHOLD
                && height >= MIN_STRIP_ROWS * MIN_PARALLEL_STRIPS
                && Runtime.getRuntime().availableProcessors() > 1;
    }

    /**
     * Returns the scanline count per strip for the given image height.
     *
     * <p>Targets {@link #TARGET_STRIP_COUNT} strips, so the lane keeps every worker busy. Never
     * shrinks a strip below {@link #MIN_STRIP_ROWS}, where flush overhead would outweigh the win.</p>
     */
    static int defaultStripRows(final int height) {
        return Math.max(MIN_STRIP_ROWS, (height + TARGET_STRIP_COUNT - 1) / TARGET_STRIP_COUNT);
    }

    /**
     * Compresses every scanline into the caller-owned IDAT buffer and returns the payload length.
     *
     * <p>Leaves {@code scratch.crc} holding the CRC-32 of the written payload bytes.</p>
     */
    static int deflateRowsIntoIdat(
            final EncoderScratch scratch,
            final int width,
            final int height,
            final int bytesPerPixel,
            final FastPngEncoder.StripRowEncoderFactory stripRowEncoderFactory,
            final boolean checkInterrupt) {
        final int rowBytes = scanlineBytes(width, bytesPerPixel);
        final byte[] row = scratch.ensureRowBuffer(rowBytes);
        final CRC32 crc = scratch.crc;
        final byte[] ioBuf = scratch.deflateOut;
        final ChunkedByteBuffer idatBuffer = scratch.idatBuffer;

        idatBuffer.reset();
        crc.reset();

        final Deflater deflater = acquireZlibDeflater();
        try {
            if (checkInterrupt && Thread.currentThread().isInterrupted()) {
                return INTERRUPTED_IDAT_LENGTH;
            }
            final FastPngEncoder.RowEncoder rowEncoder = stripRowEncoderFactory.create(0, height);
            for (int y = 0; y < height; y++) {
                if (checkInterrupt
                        && (y & INTERRUPT_CHECK_ROW_MASK) == 0
                        && Thread.currentThread().isInterrupted()) {
                    return INTERRUPTED_IDAT_LENGTH;
                }
                rowEncoder.encodeRow(y, row);
                deflater.setInput(row, 0, rowBytes);
                drainDeflater(deflater, ioBuf, idatBuffer, crc, false);
            }
            if (checkInterrupt && Thread.currentThread().isInterrupted()) {
                return INTERRUPTED_IDAT_LENGTH;
            }
            deflater.finish();
            while (!deflater.finished()) {
                drainDeflater(deflater, ioBuf, idatBuffer, crc, true);
            }
            return idatBuffer.size();
        } finally {
            releaseZlibDeflater(deflater);
        }
    }

    /**
     * Compresses each strip on the shared strip lane and returns the strips in scanline order.
     *
     * <p>Falls back to inline compression for a single strip and for callers already on the strip
     * lane. A nested request must never wait on the lane it occupies.</p>
     */
    static CompressedStrip[] compressStrips(
            final int width,
            final int height,
            final int bytesPerPixel,
            final FastPngEncoder.StripRowEncoderFactory stripRowEncoderFactory,
            final int stripRows,
            final int[] parallelStripBounds,
            final boolean checkInterrupt) {
        final int rowBytes = scanlineBytes(width, bytesPerPixel);
        final int stripCount =
                parallelStripBounds != null ? parallelStripBounds.length - 1 : (height + stripRows - 1) / stripRows;
        final CompressedStrip[] strips = new CompressedStrip[stripCount];
        if (stripCount == 1 || Boolean.TRUE.equals(ON_STRIP_WORKER.get())) {
            for (int stripIndex = 0; stripIndex < stripCount; stripIndex++) {
                if (checkInterrupt && Thread.currentThread().isInterrupted()) {
                    return null;
                }
                final CompressedStrip strip = compressStripAt(
                        stripIndex,
                        stripCount,
                        height,
                        rowBytes,
                        stripRowEncoderFactory,
                        stripRows,
                        parallelStripBounds);
                if (strip == null) {
                    if (checkInterrupt) {
                        return null;
                    }
                    throw new IllegalStateException("Interrupted while compressing PNG strip");
                }
                strips[stripIndex] = strip;
            }
            return strips;
        }

        if (checkInterrupt && Thread.currentThread().isInterrupted()) {
            return null;
        }
        final Future<?>[] futures = new Future<?>[stripCount];
        for (int index = 0; index < stripCount; index++) {
            if (checkInterrupt && Thread.currentThread().isInterrupted()) {
                cancelStrips(futures);
                return null;
            }
            final int stripIndex = index;
            try {
                futures[index] = STRIP_LANE.submit(() -> {
                    try {
                        strips[stripIndex] = compressStripAt(
                                stripIndex,
                                stripCount,
                                height,
                                rowBytes,
                                stripRowEncoderFactory,
                                stripRows,
                                parallelStripBounds);
                    } finally {
                        // Clears any cancellation interrupt flag before returning this pooled worker to STRIP_LANE.
                        Thread.interrupted();
                    }
                });
            } catch (RejectedExecutionException saturated) {
                final CompressedStrip strip = compressStripAt(
                        stripIndex,
                        stripCount,
                        height,
                        rowBytes,
                        stripRowEncoderFactory,
                        stripRows,
                        parallelStripBounds);
                if (strip == null) {
                    cancelStrips(futures);
                    if (checkInterrupt) {
                        return null;
                    }
                    throw new IllegalStateException("Interrupted while compressing PNG strip");
                }
                strips[stripIndex] = strip;
            }
        }
        if (!awaitStrips(futures, checkInterrupt)) {
            return null;
        }
        for (final CompressedStrip strip : strips) {
            if (strip == null) {
                if (checkInterrupt) {
                    return null;
                }
                throw new IllegalStateException("PNG strip compression interrupted");
            }
        }
        return strips;
    }

    private static CompressedStrip compressStripAt(
            final int stripIndex,
            final int stripCount,
            final int height,
            final int rowBytes,
            final FastPngEncoder.StripRowEncoderFactory stripRowEncoderFactory,
            final int stripRows,
            final int[] parallelStripBounds) {
        final int yStart = parallelStripBounds != null ? parallelStripBounds[stripIndex] : stripIndex * stripRows;
        final int yEnd = parallelStripBounds != null
                ? parallelStripBounds[stripIndex + 1]
                : Math.min(height, yStart + stripRows);
        return compressStrip(yStart, yEnd, rowBytes, stripRowEncoderFactory, stripIndex == stripCount - 1);
    }

    /**
     * Compresses one scanline strip into a raw deflate segment with its own Adler-32 and CRC-32.
     */
    private static CompressedStrip compressStrip(
            final int yStart,
            final int yEnd,
            final int rowBytes,
            final FastPngEncoder.StripRowEncoderFactory stripRowEncoderFactory,
            final boolean isLastStrip) {
        if (Thread.currentThread().isInterrupted()) {
            return null;
        }
        final RawDeflaterScratch scratch = acquireRawDeflaterScratch();
        try {
            final Adler32 adler = scratch.adler;
            final CRC32 crc = scratch.crc;
            final byte[] row = scratch.ensureRowBuffer(rowBytes);
            final byte[] ioBuf = scratch.deflateOut;
            final ChunkedByteBuffer stripOut = new ChunkedByteBuffer(INITIAL_STRIP_BYTES, STRIP_OVERFLOW_CHUNK_BYTES);

            adler.reset();
            crc.reset();

            final FastPngEncoder.RowEncoder rowEncoder = stripRowEncoderFactory.create(yStart, yEnd);
            final Deflater deflater = acquireRawDeflater();
            try {
                for (int y = yStart; y < yEnd; y++) {
                    if (((y - yStart) & INTERRUPT_CHECK_ROW_MASK) == 0
                            && Thread.currentThread().isInterrupted()) {
                        return null;
                    }
                    rowEncoder.encodeRow(y, row);
                    adler.update(row, 0, rowBytes);
                    deflater.setInput(row, 0, rowBytes);
                    drainDeflater(deflater, ioBuf, stripOut, crc, false);
                }
                if (Thread.currentThread().isInterrupted()) {
                    return null;
                }

                if (isLastStrip) {
                    deflater.finish();
                    while (!deflater.finished()) {
                        if (Thread.currentThread().isInterrupted()) {
                            return null;
                        }
                        drainDeflater(deflater, ioBuf, stripOut, crc, true);
                    }
                } else {
                    int written;
                    do {
                        if (Thread.currentThread().isInterrupted()) {
                            return null;
                        }
                        written = deflater.deflate(ioBuf, 0, ioBuf.length, Deflater.SYNC_FLUSH);
                        if (written > 0) {
                            stripOut.write(ioBuf, 0, written);
                            crc.update(ioBuf, 0, written);
                        }
                    } while (written == ioBuf.length);
                }
            } finally {
                releaseRawDeflater(deflater);
            }

            final long uncompressedLength = (long) (yEnd - yStart) * rowBytes;
            return new CompressedStrip(stripOut, stripOut.size(), adler.getValue(), crc.getValue(), uncompressedLength);
        } finally {
            scratch.trimRowBuffer();
        }
    }

    private static boolean awaitStrips(final Future<?>[] futures, final boolean checkInterrupt) {
        try {
            for (final Future<?> future : futures) {
                if (future != null) {
                    future.get();
                }
            }
            return true;
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            cancelStrips(futures);
            if (checkInterrupt) {
                return false;
            }
            throw new IllegalStateException("Interrupted while compressing PNG strips", interrupted);
        } catch (ExecutionException failure) {
            cancelStrips(futures);
            final Throwable cause = failure.getCause();
            if (cause instanceof RuntimeException runtime) {
                throw runtime;
            }
            if (cause instanceof Error error) {
                throw error;
            }
            throw new IllegalStateException("PNG strip compression failed", cause);
        }
    }

    private static void cancelStrips(final Future<?>[] futures) {
        for (final Future<?> future : futures) {
            if (future != null && !future.isDone()) {
                future.cancel(true);
            }
        }
    }

    static EncoderScratch acquireEncoderScratch() {
        final SoftReference<EncoderScratch> ref = SCRATCH.get();
        EncoderScratch scratch = ref != null ? ref.get() : null;
        if (scratch == null) {
            scratch = new EncoderScratch();
            SCRATCH.set(new SoftReference<>(scratch));
        }
        return scratch;
    }

    private static RawDeflaterScratch acquireRawDeflaterScratch() {
        final SoftReference<RawDeflaterScratch> ref = RAW_SCRATCH.get();
        RawDeflaterScratch scratch = ref != null ? ref.get() : null;
        if (scratch == null) {
            scratch = new RawDeflaterScratch();
            RAW_SCRATCH.set(new SoftReference<>(scratch));
        }
        return scratch;
    }

    static Deflater acquireZlibDeflater() {
        final Deflater pooled = ZLIB_DEFLATER_POOL.poll();
        return pooled != null ? pooled : new Deflater(DEFLATE_LEVEL);
    }

    static void releaseZlibDeflater(final Deflater deflater) {
        releaseDeflater(deflater, ZLIB_DEFLATER_POOL);
    }

    static Deflater acquireRawDeflater() {
        final Deflater pooled = RAW_DEFLATER_POOL.poll();
        return pooled != null ? pooled : new Deflater(DEFLATE_LEVEL, DEFLATE_RAW);
    }

    static void releaseRawDeflater(final Deflater deflater) {
        releaseDeflater(deflater, RAW_DEFLATER_POOL);
    }

    private static void releaseDeflater(final Deflater deflater, final ArrayBlockingQueue<Deflater> pool) {
        boolean returned = false;
        try {
            deflater.reset();
            returned = pool.offer(deflater);
        } finally {
            if (!returned) {
                deflater.end();
            }
        }
    }

    static int pooledZlibDeflaterCount() {
        return ZLIB_DEFLATER_POOL.size();
    }

    static int pooledRawDeflaterCount() {
        return RAW_DEFLATER_POOL.size();
    }

    static boolean hasEncoderScratchOnCurrentThread() {
        return SCRATCH.get() != null;
    }

    static int retainedIdatCapacityOnCurrentThread() {
        final SoftReference<EncoderScratch> ref = SCRATCH.get();
        final EncoderScratch scratch = ref != null ? ref.get() : null;
        return scratch != null ? scratch.idatBuffer.retainedCapacity() : -1;
    }

    static int retainedEncoderRowBufferLengthOnCurrentThread() {
        final SoftReference<EncoderScratch> ref = SCRATCH.get();
        final EncoderScratch scratch = ref != null ? ref.get() : null;
        return scratch != null ? scratch.rowBuffer.length : -1;
    }

    static long stripLaneTaskCount() {
        return STRIP_LANE.getTaskCount();
    }

    static int retainedRawRowBufferLengthOnCurrentThread() {
        final SoftReference<RawDeflaterScratch> ref = RAW_SCRATCH.get();
        final RawDeflaterScratch scratch = ref != null ? ref.get() : null;
        return scratch != null ? scratch.rowBuffer.length : -1;
    }

    private static ThreadPoolExecutor createStripLane() {
        return RuntimeThreads.boundedElasticLane(
                DEFLATER_POOL_CAPACITY,
                STRIP_QUEUE_CAPACITY,
                STRIP_IDLE_KEEP_ALIVE,
                RuntimeThreads.daemonThreads(STRIP_WORKER_PREFIX, () -> ON_STRIP_WORKER.set(Boolean.TRUE)));
    }

    static final class EncoderScratch {
        final CRC32 crc = new CRC32();
        final byte[] deflateOut = new byte[SCRATCH_BUFFER_BYTES];
        final ChunkedByteBuffer idatBuffer = new ChunkedByteBuffer(INITIAL_IDAT_BYTES, IDAT_OVERFLOW_CHUNK_BYTES);
        byte[] rowBuffer = EMPTY_BYTES;

        byte[] ensureRowBuffer(final int size) {
            if (rowBuffer.length < size) {
                rowBuffer = new byte[size];
            }
            return rowBuffer;
        }

        void trimAfterEncode() {
            idatBuffer.resetAndTrim();
            if (rowBuffer.length > MAX_RETAINED_ROW_BUFFER_BYTES) {
                rowBuffer = EMPTY_BYTES;
            }
        }
    }

    static final class RawDeflaterScratch {
        final Adler32 adler = new Adler32();
        final CRC32 crc = new CRC32();
        final byte[] deflateOut = new byte[SCRATCH_BUFFER_BYTES];
        byte[] rowBuffer = EMPTY_BYTES;

        byte[] ensureRowBuffer(final int size) {
            if (rowBuffer.length < size) {
                rowBuffer = new byte[size];
            }
            return rowBuffer;
        }

        void trimRowBuffer() {
            if (rowBuffer.length > MAX_RETAINED_ROW_BUFFER_BYTES) {
                rowBuffer = EMPTY_BYTES;
            }
        }
    }

    static final class CompressedStrip {
        final ChunkedByteBuffer payload;
        final int length;
        final long adler32;
        final long crc32;
        final long uncompressedLength;

        CompressedStrip(
                final ChunkedByteBuffer payload,
                final int length,
                final long adler32,
                final long crc32,
                final long uncompressedLength) {
            this.payload = payload;
            this.length = length;
            this.adler32 = adler32;
            this.crc32 = crc32;
            this.uncompressedLength = uncompressedLength;
        }

        void writeToAndRelease(final PngByteSink sink) throws IOException {
            payload.writeToAndRelease(sink);
            payload.releaseAll();
        }
    }
}
