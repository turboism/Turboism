package dev.turboism.adapter.cubism.optimization.modelopen;

import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.runtime.exec.RuntimeThreads;
import java.awt.Transparency;
import java.awt.color.ColorSpace;
import java.awt.image.BufferedImage;
import java.awt.image.ComponentColorModel;
import java.awt.image.ComponentSampleModel;
import java.awt.image.DataBuffer;
import java.awt.image.DataBufferByte;
import java.awt.image.DataBufferInt;
import java.awt.image.SinglePixelPackedSampleModel;
import java.awt.image.WritableRaster;
import java.lang.ref.SoftReference;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Package-private collaborator handling sRGB premultiplied RGBA pixel layout validation and
 * serial/parallel band packing for {@link DirectTextureUploadBridge}.
 */
final class DirectTextureRgbaPacker {

    static final int MAX_POOLED_BUFFER_BYTES = 67_108_864;
    static final long PARALLEL_PIXEL_THRESHOLD = 262_144L;
    static final int MIN_PARALLEL_ROWS = 64;

    private static final int MAX_POOLED_BUFFERS = 2;
    private static final Object POOL_LOCK = new Object();
    private static final ArrayDeque<ByteBuffer> DIRECT_BUFFER_POOL = new ArrayDeque<>(MAX_POOLED_BUFFERS);
    private static long pooledDirectBytes;
    private static final AtomicLong POOL_RELEASE_GENERATION = new AtomicLong();
    private static final Object FALLBACK_LOCK = new Object();
    private static SoftReference<ByteBuffer> transientFallbackBuffer;
    private static final AtomicLong OVERSIZED_DIRECT_ALLOCATIONS = new AtomicLong();
    private static final AtomicLong FALLBACK_BUFFER_REUSES = new AtomicLong();

    private static final int BYTES_PER_PIXEL = 4;
    private static final int CHANNEL_COUNT = 4;
    private static final int MAX_CHANNEL_VALUE = 255;
    private static final int SHIFT_ALPHA = 24;
    private static final int SHIFT_RED = 16;
    private static final int SHIFT_GREEN = 8;
    private static final int CHANNEL_MASK = 0xFF;
    private static final int[] RGBA_BITS = {8, 8, 8, 8};
    private static final int[] EXPECTED_ABGR_BAND_OFFSETS = {3, 2, 1, 0};
    private static final int ZERO_OFFSET = 0;
    private static final int MAX_DIMENSION = 16_384;
    private static final long MAX_TOTAL_PIXELS = (long) MAX_DIMENSION * MAX_DIMENSION;
    private static final int OFFSET_GREEN = 1;
    private static final int OFFSET_BLUE = 2;
    private static final int OFFSET_ALPHA = 3;
    private static final int MIN_ROWS_PER_SLICE = 16;
    private static final int SINGLE_CHUNK = 1;
    private static final int MIN_PARALLEL_CHUNKS = 2;
    private static final int MAX_PACK_WORKERS = 4;
    private static final int PACK_QUEUE_CAPACITY = 64;
    private static final String PACK_WORKER_PREFIX = RuntimeThreads.THREAD_NAME_PREFIX + "-tex-pack";

    private static final byte[][] PREMUL_LUT = buildPremulLut();
    private static final ThreadLocal<byte[]> ROW_SCRATCH = new ThreadLocal<>();
    private static final AtomicLong PARALLEL_BAND_PACKS = new AtomicLong();

    private DirectTextureRgbaPacker() {}

    static boolean isPackableLayout(
            final BufferedImage src, final int srcW, final int srcH, final int dstW, final int dstH) {
        if (srcW <= 0 || srcH <= 0 || dstW < srcW || dstH < srcH) {
            return false;
        }
        final long dstPixels = (long) dstW * dstH;
        if (dstPixels <= 0L || dstPixels > MAX_TOTAL_PIXELS) {
            return false;
        }
        final int type = src.getType();
        if (type != BufferedImage.TYPE_INT_ARGB
                && type != BufferedImage.TYPE_4BYTE_ABGR
                && type != BufferedImage.TYPE_INT_ARGB_PRE) {
            return false;
        }
        if (src.getColorModel() == null || !src.getColorModel().getColorSpace().isCS_sRGB()) {
            return false;
        }
        final WritableRaster raster = src.getRaster();
        if (raster == null) {
            return false;
        }
        if (type == BufferedImage.TYPE_4BYTE_ABGR) {
            return raster.getSampleModel() instanceof ComponentSampleModel csm
                    && csm.getPixelStride() == BYTES_PER_PIXEL
                    && Arrays.equals(csm.getBandOffsets(), EXPECTED_ABGR_BAND_OFFSETS)
                    && raster.getDataBuffer() instanceof DataBufferByte db
                    && db.getNumBanks() == 1;
        }
        return raster.getSampleModel() instanceof SinglePixelPackedSampleModel
                && raster.getDataBuffer() instanceof DataBufferInt db
                && db.getNumBanks() == 1;
    }

    static boolean packRgbaPremultipliedBand(
            final BufferedImage src,
            final int dstWidth,
            final int dstHeight,
            final int yStart,
            final int bandRows,
            final boolean flipY,
            final ByteBuffer outBuffer,
            final ExecutorService executor,
            final boolean allowParallel) {
        if (src == null || outBuffer == null || yStart < 0 || bandRows <= 0 || yStart + bandRows > dstHeight) {
            return false;
        }
        final int srcW = src.getWidth();
        final int srcH = src.getHeight();
        if (!isPackableLayout(src, srcW, srcH, dstWidth, dstHeight)) {
            return false;
        }
        final long requiredLong = (long) dstWidth * bandRows * BYTES_PER_PIXEL;
        if (requiredLong > Integer.MAX_VALUE || outBuffer.capacity() < (int) requiredLong) {
            return false;
        }
        final int requiredBytes = (int) requiredLong;
        final int imageType = src.getType();
        final WritableRaster raster = src.getRaster();
        final int transX = raster.getSampleModelTranslateX();
        final int transY = raster.getSampleModelTranslateY();

        outBuffer.clear();
        if (imageType == BufferedImage.TYPE_INT_ARGB || imageType == BufferedImage.TYPE_INT_ARGB_PRE) {
            if (!(raster.getSampleModel() instanceof SinglePixelPackedSampleModel sppsm)
                    || !(raster.getDataBuffer() instanceof DataBufferInt dbInt)
                    || dbInt.getNumBanks() != 1) {
                return false;
            }
            final int stride = sppsm.getScanlineStride();
            final int baseOffset = dbInt.getOffset() - transY * stride - transX;
            final int[] pixels = dbInt.getData();
            final boolean alreadyPremultiplied = imageType == BufferedImage.TYPE_INT_ARGB_PRE;
            packBand(
                    dstWidth,
                    yStart,
                    bandRows,
                    outBuffer,
                    executor,
                    allowParallel,
                    (sliceYStart, sliceRows, targetSlice, cancelled) -> packIntArgbBand(
                            pixels,
                            baseOffset,
                            stride,
                            srcW,
                            srcH,
                            dstWidth,
                            sliceYStart,
                            sliceRows,
                            flipY,
                            alreadyPremultiplied,
                            targetSlice,
                            cancelled));
        } else if (imageType == BufferedImage.TYPE_4BYTE_ABGR) {
            if (!(raster.getSampleModel() instanceof ComponentSampleModel csm)
                    || csm.getPixelStride() != BYTES_PER_PIXEL
                    || !Arrays.equals(csm.getBandOffsets(), EXPECTED_ABGR_BAND_OFFSETS)
                    || !(raster.getDataBuffer() instanceof DataBufferByte dbByte)
                    || dbByte.getNumBanks() != 1) {
                return false;
            }
            final int stride = csm.getScanlineStride();
            final int baseOffset = dbByte.getOffset() - transY * stride - transX * BYTES_PER_PIXEL;
            final byte[] pixels = dbByte.getData();
            packBand(
                    dstWidth,
                    yStart,
                    bandRows,
                    outBuffer,
                    executor,
                    allowParallel,
                    (sliceYStart, sliceRows, targetSlice, cancelled) -> packByteAbgrBand(
                            pixels,
                            baseOffset,
                            stride,
                            srcW,
                            srcH,
                            dstWidth,
                            sliceYStart,
                            sliceRows,
                            flipY,
                            targetSlice,
                            cancelled));
        } else {
            return false;
        }
        outBuffer.flip();
        if (outBuffer.limit() != requiredBytes) {
            return false;
        }
        return true;
    }

    static long parallelBandPackCount() {
        return PARALLEL_BAND_PACKS.get();
    }

    private static void packBand(
            final int dstW,
            final int yStart,
            final int bandRows,
            final ByteBuffer outBuffer,
            final ExecutorService executor,
            final boolean allowParallel,
            final RowRangePacker packer) {
        final int chunkCount = resolveParallelChunkCount(dstW, bandRows, allowParallel);
        if (chunkCount < MIN_PARALLEL_CHUNKS) {
            packer.pack(yStart, bandRows, outBuffer, null);
            return;
        }
        final ExecutorService pool = executor != null ? executor : PackPoolHolder.EXECUTOR;
        if (packBandInParallel(dstW, yStart, bandRows, outBuffer, pool, chunkCount, packer)) {
            PARALLEL_BAND_PACKS.incrementAndGet();
            return;
        }
        outBuffer.clear();
        packer.pack(yStart, bandRows, outBuffer, null);
    }

    private static int resolveParallelChunkCount(final int dstW, final int bandRows, final boolean allowParallel) {
        if (!allowParallel
                || bandRows < MIN_PARALLEL_ROWS
                || Thread.currentThread().isInterrupted()) {
            return SINGLE_CHUNK;
        }
        final long bandPixels = (long) dstW * bandRows;
        if (bandPixels < PARALLEL_PIXEL_THRESHOLD) {
            return SINGLE_CHUNK;
        }
        final int maxParallelism =
                Math.min(MAX_PACK_WORKERS, Runtime.getRuntime().availableProcessors());
        if (maxParallelism < MIN_PARALLEL_CHUNKS) {
            return SINGLE_CHUNK;
        }
        final int rowBoundedChunks = bandRows / MIN_ROWS_PER_SLICE;
        return Math.min(maxParallelism, rowBoundedChunks);
    }

    /**
     * Dispatches disjoint destination row slices across worker threads and packs the final slice on
     * the calling thread, leaving {@code outBuffer.position()} at the band end on success.
     */
    private static boolean packBandInParallel(
            final int dstW,
            final int yStart,
            final int bandRows,
            final ByteBuffer outBuffer,
            final ExecutorService pool,
            final int chunkCount,
            final RowRangePacker packer) {
        final int dstRowBytes = dstW * BYTES_PER_PIXEL;
        final int baseRows = bandRows / chunkCount;
        final int remainderRows = bandRows % chunkCount;
        final AtomicBoolean cancelled = new AtomicBoolean(false);
        final AtomicReference<Throwable> workerFailure = new AtomicReference<>();
        final List<Future<?>> futures = new ArrayList<>(chunkCount - SINGLE_CHUNK);

        int rowOffset = ZERO_OFFSET;
        try {
            for (int chunk = ZERO_OFFSET; chunk < chunkCount - SINGLE_CHUNK; chunk++) {
                final int chunkRows = baseRows + (chunk < remainderRows ? SINGLE_CHUNK : ZERO_OFFSET);
                final int chunkYStart = yStart + rowOffset;
                final int startByte = rowOffset * dstRowBytes;
                final int endByte = (rowOffset + chunkRows) * dstRowBytes;
                // Duplicate gives each worker isolated position and limit over disjoint buffer memory.
                final ByteBuffer slice = outBuffer.duplicate();
                slice.limit(endByte).position(startByte);
                rowOffset += chunkRows;
                futures.add(pool.submit(() -> {
                    if (cancelled.get()) {
                        return;
                    }
                    try {
                        packer.pack(chunkYStart, chunkRows, slice, cancelled);
                    } catch (final Throwable failure) {
                        FatalErrors.rethrowIfFatal(failure);
                        cancelled.set(true);
                        workerFailure.compareAndSet(null, failure);
                    }
                }));
            }
        } catch (final RejectedExecutionException rejected) {
            cancelAndDrain(futures, cancelled);
            rethrowFatalWorkerFailure(workerFailure);
            return false;
        }

        final int callerRows = bandRows - rowOffset;
        final int callerYStart = yStart + rowOffset;
        final int callerStartByte = rowOffset * dstRowBytes;
        final int callerEndByte = bandRows * dstRowBytes;
        final ByteBuffer callerSlice = outBuffer.duplicate();
        callerSlice.limit(callerEndByte).position(callerStartByte);
        try {
            packer.pack(callerYStart, callerRows, callerSlice, cancelled);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            cancelled.set(true);
            cancelAndDrain(futures, cancelled);
            rethrowFatalWorkerFailure(workerFailure);
            return false;
        }

        boolean interrupted = false;
        for (final Future<?> future : futures) {
            try {
                future.get();
            } catch (final InterruptedException e) {
                interrupted = true;
                cancelAndDrain(futures, cancelled);
                break;
            } catch (final ExecutionException e) {
                workerFailure.compareAndSet(null, e.getCause());
                cancelAndDrain(futures, cancelled);
                break;
            }
        }
        if (interrupted) {
            Thread.currentThread().interrupt();
            rethrowFatalWorkerFailure(workerFailure);
            return false;
        }
        final Throwable failure = workerFailure.get();
        if (failure != null) {
            FatalErrors.rethrowIfFatal(failure);
            return false;
        }
        if (cancelled.get()) {
            return false;
        }
        outBuffer.position(callerEndByte);
        return true;
    }

    /**
     * Stops queued tasks and awaits running workers uninterruptibly so no worker writes to a pooled
     * buffer after serial fallback or buffer return begins.
     */
    private static void cancelAndDrain(final List<Future<?>> futures, final AtomicBoolean cancelled) {
        cancelled.set(true);
        for (final Future<?> future : futures) {
            future.cancel(false);
        }
        boolean interrupted = false;
        for (final Future<?> future : futures) {
            if (future.isCancelled()) {
                continue;
            }
            while (true) {
                try {
                    future.get();
                    break;
                } catch (final InterruptedException e) {
                    interrupted = true;
                } catch (final ExecutionException | CancellationException ignored) {
                    break;
                }
            }
        }
        if (interrupted) {
            Thread.currentThread().interrupt();
        }
    }

    private static void rethrowFatalWorkerFailure(final AtomicReference<Throwable> workerFailure) {
        final Throwable failure = workerFailure.get();
        if (failure != null) {
            FatalErrors.rethrowIfFatal(failure);
        }
    }

    private static void packIntArgbBand(
            final int[] pixels,
            final int baseOffset,
            final int stride,
            final int srcW,
            final int srcH,
            final int dstW,
            final int yStart,
            final int bandRows,
            final boolean flipY,
            final boolean alreadyPremultiplied,
            final ByteBuffer outBuffer,
            final AtomicBoolean cancelled) {
        final int dstRowBytes = dstW * BYTES_PER_PIXEL;
        final byte[] row = borrowRowScratch(dstRowBytes);
        final int imageEnd = Math.min(yStart + bandRows, srcH);
        for (int dstY = yStart; dstY < imageEnd; dstY++) {
            if (cancelled != null && cancelled.get()) {
                return;
            }
            final int srcY = flipY ? (srcH - 1 - dstY) : dstY;
            final int rowStart = baseOffset + srcY * stride;
            int outIdx = 0;
            for (int x = 0; x < srcW; x++) {
                final int argb = pixels[rowStart + x];
                final int a = argb >>> SHIFT_ALPHA;
                if (a == 0) {
                    row[outIdx] = 0;
                    row[outIdx + OFFSET_GREEN] = 0;
                    row[outIdx + OFFSET_BLUE] = 0;
                    row[outIdx + OFFSET_ALPHA] = 0;
                    outIdx += BYTES_PER_PIXEL;
                } else if (a == MAX_CHANNEL_VALUE || alreadyPremultiplied) {
                    row[outIdx] = (byte) (argb >>> SHIFT_RED);
                    row[outIdx + OFFSET_GREEN] = (byte) (argb >>> SHIFT_GREEN);
                    row[outIdx + OFFSET_BLUE] = (byte) argb;
                    row[outIdx + OFFSET_ALPHA] = (byte) a;
                    outIdx += BYTES_PER_PIXEL;
                } else {
                    final byte[] lut = PREMUL_LUT[a];
                    row[outIdx] = lut[(argb >>> SHIFT_RED) & CHANNEL_MASK];
                    row[outIdx + OFFSET_GREEN] = lut[(argb >>> SHIFT_GREEN) & CHANNEL_MASK];
                    row[outIdx + OFFSET_BLUE] = lut[argb & CHANNEL_MASK];
                    row[outIdx + OFFSET_ALPHA] = (byte) a;
                    outIdx += BYTES_PER_PIXEL;
                }
            }
            if (dstW > srcW) {
                Arrays.fill(row, outIdx, dstRowBytes, (byte) 0);
            }
            outBuffer.put(row, 0, dstRowBytes);
        }
        final int imageRowsWritten = Math.max(0, imageEnd - yStart);
        final int zeroRowCount = bandRows - imageRowsWritten;
        if (zeroRowCount > 0) {
            writeZeroRows(outBuffer, row, dstRowBytes, zeroRowCount, cancelled);
        }
    }

    private static void packByteAbgrBand(
            final byte[] pixels,
            final int baseOffset,
            final int stride,
            final int srcW,
            final int srcH,
            final int dstW,
            final int yStart,
            final int bandRows,
            final boolean flipY,
            final ByteBuffer outBuffer,
            final AtomicBoolean cancelled) {
        final int dstRowBytes = dstW * BYTES_PER_PIXEL;
        final byte[] row = borrowRowScratch(dstRowBytes);
        final int imageEnd = Math.min(yStart + bandRows, srcH);
        for (int dstY = yStart; dstY < imageEnd; dstY++) {
            if (cancelled != null && cancelled.get()) {
                return;
            }
            final int srcY = flipY ? (srcH - 1 - dstY) : dstY;
            int srcIdx = baseOffset + srcY * stride;
            int outIdx = 0;
            for (int x = 0; x < srcW; x++) {
                final int a = pixels[srcIdx++] & CHANNEL_MASK;
                final int b = pixels[srcIdx++] & CHANNEL_MASK;
                final int g = pixels[srcIdx++] & CHANNEL_MASK;
                final int r = pixels[srcIdx++] & CHANNEL_MASK;
                if (a == 0) {
                    row[outIdx] = 0;
                    row[outIdx + OFFSET_GREEN] = 0;
                    row[outIdx + OFFSET_BLUE] = 0;
                    row[outIdx + OFFSET_ALPHA] = 0;
                    outIdx += BYTES_PER_PIXEL;
                } else if (a == MAX_CHANNEL_VALUE) {
                    row[outIdx] = (byte) r;
                    row[outIdx + OFFSET_GREEN] = (byte) g;
                    row[outIdx + OFFSET_BLUE] = (byte) b;
                    row[outIdx + OFFSET_ALPHA] = (byte) a;
                    outIdx += BYTES_PER_PIXEL;
                } else {
                    final byte[] lut = PREMUL_LUT[a];
                    row[outIdx] = lut[r];
                    row[outIdx + OFFSET_GREEN] = lut[g];
                    row[outIdx + OFFSET_BLUE] = lut[b];
                    row[outIdx + OFFSET_ALPHA] = (byte) a;
                    outIdx += BYTES_PER_PIXEL;
                }
            }
            if (dstW > srcW) {
                Arrays.fill(row, outIdx, dstRowBytes, (byte) 0);
            }
            outBuffer.put(row, 0, dstRowBytes);
        }
        final int imageRowsWritten = Math.max(0, imageEnd - yStart);
        final int zeroRowCount = bandRows - imageRowsWritten;
        if (zeroRowCount > 0) {
            writeZeroRows(outBuffer, row, dstRowBytes, zeroRowCount, cancelled);
        }
    }

    private static void writeZeroRows(
            final ByteBuffer outBuffer,
            final byte[] zeroRow,
            final int dstRowBytes,
            final int zeroRowCount,
            final AtomicBoolean cancelled) {
        Arrays.fill(zeroRow, 0, dstRowBytes, (byte) 0);
        for (int i = 0; i < zeroRowCount; i++) {
            if (cancelled != null && cancelled.get()) {
                return;
            }
            outBuffer.put(zeroRow, 0, dstRowBytes);
        }
    }

    private static byte[] borrowRowScratch(final int minBytes) {
        byte[] row = ROW_SCRATCH.get();
        if (row == null || row.length < minBytes) {
            row = new byte[minBytes];
            ROW_SCRATCH.set(row);
        }
        return row;
    }

    private static byte[][] buildPremulLut() {
        final ComponentColorModel premulModel = new ComponentColorModel(
                ColorSpace.getInstance(ColorSpace.CS_sRGB),
                RGBA_BITS,
                true,
                true,
                Transparency.TRANSLUCENT,
                DataBuffer.TYPE_BYTE);
        final byte[][] table = new byte[MAX_CHANNEL_VALUE + 1][MAX_CHANNEL_VALUE + 1];
        final byte[] encoded = new byte[CHANNEL_COUNT];
        for (int a = 0; a <= MAX_CHANNEL_VALUE; a++) {
            final int alphaBits = a << SHIFT_ALPHA;
            for (int c = 0; c <= MAX_CHANNEL_VALUE; c++) {
                premulModel.getDataElements(alphaBits | (c << SHIFT_RED), encoded);
                table[a][c] = encoded[0];
            }
        }
        return table;
    }

    static long poolReleaseGeneration() {
        return POOL_RELEASE_GENERATION.get();
    }

    static void clearTransientFallbackBuffer() {
        synchronized (FALLBACK_LOCK) {
            POOL_RELEASE_GENERATION.incrementAndGet();
            transientFallbackBuffer = null;
        }
    }

    static void clearDirectBufferPool() {
        final long releasedBytes;
        synchronized (POOL_LOCK) {
            POOL_RELEASE_GENERATION.incrementAndGet();
            DIRECT_BUFFER_POOL.clear();
            releasedBytes = pooledDirectBytes;
            pooledDirectBytes = 0L;
        }
        if (releasedBytes > 0L) {
            ModelOpenMemoryBudget.shared().releaseDirectPool(releasedBytes);
        }
    }

    static ByteBuffer borrowDirectBuffer(final int requiredBytes) {
        if (requiredBytes <= MAX_POOLED_BUFFER_BYTES) {
            ByteBuffer reused = null;
            long releasedBytes = 0L;
            synchronized (POOL_LOCK) {
                ByteBuffer best = null;
                for (final ByteBuffer candidate : DIRECT_BUFFER_POOL) {
                    if (candidate.capacity() >= requiredBytes
                            && (best == null || candidate.capacity() < best.capacity())) {
                        best = candidate;
                    }
                }
                if (best != null) {
                    DIRECT_BUFFER_POOL.remove(best);
                    releasedBytes = best.capacity();
                    pooledDirectBytes = Math.max(0L, pooledDirectBytes - releasedBytes);
                    reused = best;
                } else if (!DIRECT_BUFFER_POOL.isEmpty()) {
                    final ByteBuffer evicted = DIRECT_BUFFER_POOL.pollFirst();
                    if (evicted != null) {
                        releasedBytes = evicted.capacity();
                        pooledDirectBytes = Math.max(0L, pooledDirectBytes - releasedBytes);
                    }
                }
            }
            if (releasedBytes > 0L) {
                ModelOpenMemoryBudget.shared().releaseDirectPool(releasedBytes);
            }
            if (reused != null) {
                return reused;
            }
            return ByteBuffer.allocateDirect(requiredBytes).order(ByteOrder.nativeOrder());
        }
        return borrowOversizedFallbackBuffer(requiredBytes);
    }

    static void returnDirectBuffers(final List<ByteBuffer> buffers, final long expectedPoolGeneration) {
        if (buffers == null) {
            return;
        }
        for (final ByteBuffer buffer : buffers) {
            returnDirectBuffer(buffer, expectedPoolGeneration);
        }
    }

    static void returnDirectBuffer(final ByteBuffer buffer, final long expectedPoolGeneration) {
        if (buffer == null) {
            return;
        }
        buffer.clear();
        if (buffer.capacity() > MAX_POOLED_BUFFER_BYTES) {
            synchronized (FALLBACK_LOCK) {
                if (POOL_RELEASE_GENERATION.get() != expectedPoolGeneration) {
                    return;
                }
                final ByteBuffer current = transientFallbackBuffer == null ? null : transientFallbackBuffer.get();
                if (current == null || current.capacity() < buffer.capacity()) {
                    transientFallbackBuffer = new SoftReference<>(buffer);
                }
            }
            return;
        }
        final ModelOpenMemoryBudget budget = ModelOpenMemoryBudget.shared();
        synchronized (POOL_LOCK) {
            if (POOL_RELEASE_GENERATION.get() != expectedPoolGeneration) {
                return;
            }
            final int capacity = buffer.capacity();
            if (DIRECT_BUFFER_POOL.size() < MAX_POOLED_BUFFERS) {
                if (budget.tryReserveDirectPool(capacity)) {
                    DIRECT_BUFFER_POOL.offerLast(buffer);
                    pooledDirectBytes += capacity;
                }
            } else {
                // Keep larger reusable buffer slots bounded by count and byte limit.
                final ByteBuffer smallest = findSmallestPooled();
                if (smallest != null
                        && smallest.capacity() < capacity
                        && budget.trySwapDirectPool(smallest.capacity(), capacity)) {
                    DIRECT_BUFFER_POOL.remove(smallest);
                    DIRECT_BUFFER_POOL.offerLast(buffer);
                    pooledDirectBytes = Math.max(0L, pooledDirectBytes - smallest.capacity()) + capacity;
                }
            }
        }
    }

    static long oversizedDirectAllocationCount() {
        return OVERSIZED_DIRECT_ALLOCATIONS.get();
    }

    static long fallbackBufferReuseCount() {
        return FALLBACK_BUFFER_REUSES.get();
    }

    static int pooledBufferCount() {
        synchronized (POOL_LOCK) {
            return DIRECT_BUFFER_POOL.size();
        }
    }

    static boolean hasTransientFallbackBuffer() {
        synchronized (FALLBACK_LOCK) {
            return transientFallbackBuffer != null && transientFallbackBuffer.get() != null;
        }
    }

    private static ByteBuffer borrowOversizedFallbackBuffer(final int requiredBytes) {
        synchronized (FALLBACK_LOCK) {
            final SoftReference<ByteBuffer> ref = transientFallbackBuffer;
            if (ref != null) {
                transientFallbackBuffer = null;
                final ByteBuffer existing = ref.get();
                if (existing != null && existing.capacity() >= requiredBytes) {
                    existing.clear();
                    FALLBACK_BUFFER_REUSES.incrementAndGet();
                    return existing;
                }
            }
        }
        OVERSIZED_DIRECT_ALLOCATIONS.incrementAndGet();
        return ByteBuffer.allocateDirect(requiredBytes).order(ByteOrder.nativeOrder());
    }

    private static ByteBuffer findSmallestPooled() {
        ByteBuffer smallest = null;
        for (final ByteBuffer candidate : DIRECT_BUFFER_POOL) {
            if (smallest == null || candidate.capacity() < smallest.capacity()) {
                smallest = candidate;
            }
        }
        return smallest;
    }

    @FunctionalInterface
    private interface RowRangePacker {
        void pack(int dstYStart, int rowCount, ByteBuffer targetSlice, AtomicBoolean cancelled);
    }

    private static final class PackPoolHolder {
        private static final ExecutorService EXECUTOR = createPackPool();

        private PackPoolHolder() {}

        private static ExecutorService createPackPool() {
            final int workers = Math.max(
                    SINGLE_CHUNK,
                    Math.min(MAX_PACK_WORKERS, Runtime.getRuntime().availableProcessors()) - SINGLE_CHUNK);
            return RuntimeThreads.fixedLane(
                    workers,
                    PACK_QUEUE_CAPACITY,
                    RuntimeThreads.daemonThreads(
                            PACK_WORKER_PREFIX, RuntimeThreads.contextClassLoader(DirectTextureRgbaPacker.class)));
        }
    }
}
