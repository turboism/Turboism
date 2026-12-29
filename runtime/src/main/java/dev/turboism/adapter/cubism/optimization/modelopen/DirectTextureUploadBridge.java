package dev.turboism.adapter.cubism.optimization.modelopen;

import dev.turboism.adapter.cubism.optimization.OptimizationModelHostNames;
import dev.turboism.core.reflect.HostClassCache;
import dev.turboism.core.reflect.HostHandleBinder;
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
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.ref.ReferenceQueue;
import java.lang.ref.SoftReference;
import java.lang.ref.WeakReference;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.nio.Buffer;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.atomic.AtomicReferenceArray;
import java.util.function.IntFunction;

/**
 * Packs sRGB Cubism images directly into bounded pooled direct buffers for JOGL texture upload.
 *
 * <p>Avoids intermediate power-of-two AWT scratch surfaces, {@code Graphics2D.drawImage}, and
 * {@code AWTTextureData} custom pixel conversion while preserving premultiplication and OpenGL state.
 */
public final class DirectTextureUploadBridge {

    static final int GL_TEXTURE_2D = 0x0DE1;
    static final int GL_RGBA = 0x1908;
    static final int GL_RGBA8 = 0x8058;
    static final int GL_UNSIGNED_BYTE = 0x1401;
    static final int GL_TEXTURE_MAG_FILTER = 0x2800;
    static final int GL_TEXTURE_MIN_FILTER = 0x2801;
    static final int GL_TEXTURE_WRAP_S = 0x2802;
    static final int GL_TEXTURE_WRAP_T = 0x2803;
    static final int GL_LINEAR = 0x2601;
    static final int GL_LINEAR_MIPMAP_LINEAR = 0x2703;
    static final int GL_CLAMP = 0x2900;
    static final int GL_CLAMP_TO_EDGE = 0x812F;
    static final int GL_UNPACK_ROW_LENGTH = 0x0CF2;
    static final int GL_UNPACK_SKIP_ROWS = 0x0CF3;
    static final int GL_UNPACK_SKIP_PIXELS = 0x0CF4;
    static final int GL_UNPACK_ALIGNMENT = 0x0CF5;

    private static final int BYTES_PER_PIXEL = 4;
    private static final int CHANNEL_COUNT = 4;
    private static final int MAX_CHANNEL_VALUE = 255;
    private static final int SHIFT_ALPHA = 24;
    private static final int SHIFT_RED = 16;
    private static final int SHIFT_GREEN = 8;
    private static final int CHANNEL_MASK = 0xFF;
    private static final int[] RGBA_BITS = {8, 8, 8, 8};
    private static final int[] EXPECTED_ABGR_BAND_OFFSETS = {3, 2, 1, 0};
    private static final int BORDER_ZERO = 0;
    private static final int UNPACK_ALIGNMENT_ONE = 1;
    private static final int UNPACK_ALIGNMENT_EIGHT = 8;
    private static final int UNPACK_ZERO = 0;
    private static final int TEX_COUNT_ONE = 1;
    private static final int MIP_LEVEL_BASE = 0;
    private static final int ZERO_OFFSET = 0;
    private static final int GL_SCRATCH_LENGTH = 5;
    private static final int SCRATCH_TEX_ID = 0;
    private static final int SCRATCH_UNPACK_ALIGNMENT = 1;
    private static final int SCRATCH_UNPACK_ROW_LENGTH = 2;
    private static final int SCRATCH_UNPACK_SKIP_ROWS = 3;
    private static final int SCRATCH_UNPACK_SKIP_PIXELS = 4;
    private static final int GL_CAPABILITY_CACHE_SLOTS = 4;

    private static final int MAX_DIMENSION = 16_384;
    private static final long MAX_TOTAL_PIXELS = (long) MAX_DIMENSION * MAX_DIMENSION;
    static final int MAX_POOLED_BUFFER_BYTES = 67_108_864;
    static final long MAX_PREPACKED_CACHE_BYTES = 192L * 1024L * 1024L;
    // Direct pre-packed buffers live off-heap (avoiding G1 humongous allocations) and match
    // MAX_POOLED_BUFFER_BYTES so consumed buffers return directly to DIRECT_BUFFER_POOL.
    static final int MAX_SINGLE_PREPACK_BYTES = MAX_POOLED_BUFFER_BYTES;
    static final long PARALLEL_PIXEL_THRESHOLD = 262_144L;
    private static final int HASH_PRIME = 31;
    private static final int HASH_TRUE = 1231;
    private static final int HASH_FALSE = 1237;
    private static final int OFFSET_GREEN = 1;
    private static final int OFFSET_BLUE = 2;
    private static final int OFFSET_ALPHA = 3;
    static final int MIN_PARALLEL_ROWS = 64;
    private static final int MIN_ROWS_PER_SLICE = 16;
    private static final int SINGLE_CHUNK = 1;
    private static final int MIN_PARALLEL_CHUNKS = 2;
    private static final int MAX_PACK_WORKERS = 4;
    private static final int PACK_QUEUE_CAPACITY = 64;
    private static final long NANOS_PER_MILLI = 1_000_000L;
    private static final String PACK_WORKER_PREFIX = RuntimeThreads.THREAD_NAME_PREFIX + "-tex-pack";
    private static final int MAX_POOLED_BUFFERS = 2;
    private static final int RESULT_ARRAY_LENGTH = 3;
    private static final long HANDLED_FLAG = 1L;
    private static final int TEX_ID_SHIFT = 32;
    private static final long NATIVE_FALLBACK_PACKED = 0L;

    private static final String MSG_CREATE_TEXTURE = "create texture";
    private static final String MSG_GENERATE_MIPMAP_GL3 = "generate mipmap (GL3)";
    private static final String EXT_GL_VERSION_1_2 = "GL_VERSION_1_2";
    private static final String GL_PROFILE_CLASS = "com.jogamp.opengl.GLProfile";
    private static final String GL_CLASS = "com.jogamp.opengl.GL";
    private static final String GL3_CLASS = "com.jogamp.opengl.GL3";
    private static final String TEXTURE_DATA_CLASS = "com.jogamp.opengl.util.texture.TextureData";
    private static final String TEXTURE_FLUSHER_CLASS = "com.jogamp.opengl.util.texture.TextureData$Flusher";
    private static final String TEXTURE_IO_CLASS = "com.jogamp.opengl.util.texture.TextureIO";
    private static final String TEXTURE_CLASS = "com.jogamp.opengl.util.texture.Texture";
    private static final String METHOD_GET_GL_PROFILE = "getGLProfile";
    private static final String METHOD_NEW_TEXTURE = "newTexture";
    private static final String METHOD_IS_AUTO_MIPMAP = "isUsingAutoMipmapGeneration";
    private static final String METHOD_IS_GL3 = "isGL3";
    private static final String METHOD_IS_GL2GL3 = "isGL2GL3";
    private static final String METHOD_IS_GL_CORE = "isGLcore";
    private static final String METHOD_IS_GL2 = "isGL2";
    private static final String METHOD_IS_EXTENSION_AVAILABLE = "isExtensionAvailable";
    private static final String METHOD_GET_TEXTURE_OBJECT = "getTextureObject";
    private static final String METHOD_GL_GEN_TEXTURES = "glGenTextures";
    private static final String METHOD_GL_DELETE_TEXTURES = "glDeleteTextures";
    private static final String METHOD_GL_BIND_TEXTURE = "glBindTexture";
    private static final String METHOD_GL_ENABLE = "glEnable";
    private static final String METHOD_GL_GENERATE_MIPMAP = "glGenerateMipmap";
    private static final String METHOD_GL_GET_INTEGERV = "glGetIntegerv";
    private static final String METHOD_GL_PIXEL_STOREI = "glPixelStorei";
    private static final String METHOD_GL_TEX_PARAMETERI = "glTexParameteri";
    private static final String METHOD_GL_TEX_IMAGE_2D = "glTexImage2D";
    private static final String METHOD_GL_TEX_SUB_IMAGE_2D = "glTexSubImage2D";
    private static final String METHOD_ENABLE = "enable";
    private static final String METHOD_BIND = "bind";

    private static final byte[][] PREMUL_LUT = buildPremulLut();
    private static final Object POOL_LOCK = new Object();
    private static final ArrayDeque<ByteBuffer> DIRECT_BUFFER_POOL = new ArrayDeque<>(MAX_POOLED_BUFFERS);
    private static long pooledDirectBytes;
    private static final AtomicLong POOL_RELEASE_GENERATION = new AtomicLong();
    private static final Object FALLBACK_LOCK = new Object();
    private static SoftReference<ByteBuffer> transientFallbackBuffer;
    private static final Object PREPACK_CACHE_LOCK = new Object();
    private static final Map<PrepackKey, PrepackEntry> PREPACK_CACHE = new HashMap<>();
    private static final ReferenceQueue<BufferedImage> PREPACK_REF_QUEUE = new ReferenceQueue<>();
    private static long prepackedCacheBytes;
    private static long prepackCacheGeneration;
    private static final ThreadLocal<byte[]> ROW_SCRATCH = new ThreadLocal<>();
    private static final ThreadLocal<int[]> GL_INT_SCRATCH = ThreadLocal.withInitial(() -> new int[GL_SCRATCH_LENGTH]);
    private static final Object GL_CAPABILITY_CACHE_LOCK = new Object();
    private static final AtomicReferenceArray<GlCapabilities> GL_CAPABILITY_CACHE =
            new AtomicReferenceArray<>(GL_CAPABILITY_CACHE_SLOTS);
    private static int nextGlCapabilitySlot;
    private static final AtomicLong STRIPED_GL3_UPLOADS = new AtomicLong();
    private static final AtomicLong DIRECT_GL3_SINGLE_UPLOADS = new AtomicLong();
    private static final AtomicLong OVERSIZED_DIRECT_ALLOCATIONS = new AtomicLong();
    private static final AtomicLong FALLBACK_BUFFER_REUSES = new AtomicLong();
    private static final AtomicLong PARALLEL_BAND_PACKS = new AtomicLong();
    private static final AtomicLong PREPACK_CACHE_HITS = new AtomicLong();
    private static final AtomicLong PREPACK_OOM_SKIPS = new AtomicLong();
    private static final AtomicInteger ACTIVE_GL_UPLOADS = new AtomicInteger();
    private static final Object GL_UPLOAD_IDLE_LOCK = new Object();

    private static volatile JoglHandles cachedHandles;

    private DirectTextureUploadBridge() {}

    /**
     * Uploads an unpadded image directly via JOGL {@code TextureData}, returning a status-packed
     * handle.
     *
     * <p>Returns {@code 0L} to delegate to the native path for unsupported color models or layouts.
     *
     * @param shader shader utility owner exposing OpenGL error verification
     * @param gl3 active JOGL {@code GL3} instance
     * @param image source AWT image to pack
     * @param mipmap whether mipmaps must be generated
     * @param flipY whether rows are uploaded bottom-to-top
     * @return bit-packed flag and texture ID, or {@code 0L} for native fallback
     */
    public static long tryUploadFlagged(
            final Object shader,
            final Object gl3,
            final BufferedImage image,
            final boolean mipmap,
            final boolean flipY) {
        if (shader == null || gl3 == null || image == null) {
            return NATIVE_FALLBACK_PACKED;
        }
        final int width = image.getWidth();
        final int height = image.getHeight();
        if (!isPackableLayout(image, width, height, width, height)) {
            return NATIVE_FALLBACK_PACKED;
        }
        final JoglHandles handles = resolveHandles(shader, gl3);
        if (handles == null) {
            return NATIVE_FALLBACK_PACKED;
        }
        try {
            final int texId = uploadPackedTexture(handles, shader, gl3, image, width, height, mipmap, flipY);
            return HANDLED_FLAG | ((long) texId << TEX_ID_SHIFT);
        } catch (final RuntimeException glException) {
            throw glException;
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            return NATIVE_FALLBACK_PACKED;
        }
    }

    /**
     * Aligns an image for mipmapping and uploads it via JOGL {@code TextureData}.
     *
     * <p>Writes {@code [texId, paddedWidthOrZero, paddedHeight]} to {@code resultOut} on success.
     *
     * @param shader shader utility owner exposing OpenGL error verification
     * @param gl3 active JOGL {@code GL3} instance
     * @param image source AWT image to pack
     * @param writableImageType Cubism {@code n.a()} buffered type code
     * @param mipmapLevel required power-of-two dimension alignment
     * @param resultOut three-element array receiving texture ID and optional padded dimensions
     * @return {@code true} if uploaded directly, {@code false} to delegate to the native path
     */
    public static boolean tryUploadMipmapAligned(
            final Object shader,
            final Object gl3,
            final BufferedImage image,
            final int writableImageType,
            final int mipmapLevel,
            final int[] resultOut) {
        if (shader == null
                || gl3 == null
                || image == null
                || resultOut == null
                || resultOut.length < RESULT_ARRAY_LENGTH) {
            return false;
        }
        if (mipmapLevel <= 0 || (mipmapLevel & (mipmapLevel - 1)) != 0) {
            return false;
        }
        final int srcW = image.getWidth();
        final int srcH = image.getHeight();
        if (srcW <= 0 || srcH <= 0) {
            return false;
        }
        final int alignedW = alignDimensionUp(srcW, mipmapLevel);
        final int alignedH = alignDimensionUp(srcH, mipmapLevel);
        final boolean padded = alignedW != srcW || alignedH != srcH;
        if (padded
                && writableImageType != BufferedImage.TYPE_INT_ARGB
                && writableImageType != BufferedImage.TYPE_INT_ARGB_PRE) {
            return false;
        }
        if (!isPackableLayout(image, srcW, srcH, alignedW, alignedH)) {
            return false;
        }
        final JoglHandles handles = resolveHandles(shader, gl3);
        if (handles == null) {
            return false;
        }
        try {
            final int texId = uploadPackedTexture(handles, shader, gl3, image, alignedW, alignedH, true, false);
            resultOut[0] = texId;
            resultOut[1] = padded ? alignedW : 0;
            resultOut[2] = alignedH;
            return true;
        } catch (final RuntimeException glException) {
            throw glException;
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            return false;
        }
    }

    /**
     * Rounds {@code size} up to a multiple of power-of-two {@code alignment}.
     *
     * @param size positive pixel dimension
     * @param alignment positive power-of-two alignment
     * @return aligned dimension
     */
    public static int alignDimensionUp(final int size, final int alignment) {
        return (size + alignment - 1) & ~(alignment - 1);
    }

    /**
     * Packs an sRGB image into premultiplied RGBA bytes inside {@code outBuffer} with zero-filled
     * padding.
     *
     * @param src source {@code BufferedImage}
     * @param dstWidth padded target texture width
     * @param dstHeight padded target texture height
     * @param flipY whether source rows are inverted vertically
     * @param outBuffer target RGBA byte buffer with capacity for {@code dstWidth * dstHeight * 4}
     *     bytes
     * @return {@code true} if the source image matches a supported fast packing layout
     */
    public static boolean packRgbaPremultiplied(
            final BufferedImage src,
            final int dstWidth,
            final int dstHeight,
            final boolean flipY,
            final ByteBuffer outBuffer) {
        return packRgbaPremultipliedBand(src, dstWidth, dstHeight, ZERO_OFFSET, dstHeight, flipY, outBuffer);
    }

    /**
     * Packs rows {@code [yStart, yStart + bandRows)} of an sRGB image into premultiplied RGBA bytes
     * inside {@code outBuffer}, matching full-frame padding and vertical flip coordinates.
     *
     * @param src source {@code BufferedImage}
     * @param dstWidth padded target texture width
     * @param dstHeight padded target texture height
     * @param yStart inclusive first destination row to pack
     * @param bandRows number of destination rows to pack in this strip
     * @param flipY whether source rows are inverted vertically
     * @param outBuffer target RGBA byte buffer sized for at least {@code dstWidth * bandRows * 4} bytes
     * @return {@code true} if the source image matches a supported fast packing layout
     */
    static boolean packRgbaPremultipliedBand(
            final BufferedImage src,
            final int dstWidth,
            final int dstHeight,
            final int yStart,
            final int bandRows,
            final boolean flipY,
            final ByteBuffer outBuffer) {
        return packRgbaPremultipliedBand(src, dstWidth, dstHeight, yStart, bandRows, flipY, outBuffer, null, true);
    }

    /**
     * Packs rows {@code [yStart, yStart + bandRows)} with an explicit executor and parallelism switch
     * so tests can verify byte-exact parity and fallback behavior deterministically.
     */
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

    private static boolean isPackableLayout(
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

    private static int uploadPackedTexture(
            final JoglHandles handles,
            final Object shader,
            final Object gl3,
            final BufferedImage image,
            final int dstW,
            final int dstH,
            final boolean mipmap,
            final boolean flipY)
            throws Throwable {
        enterGlUpload();
        try {
            final long poolGeneration = POOL_RELEASE_GENERATION.get();
            final int requiredBytes = dstW * dstH * BYTES_PER_PIXEL;
            final GlCapabilities caps = resolveGlCapabilities(handles, gl3);
            final boolean directGl3 = handles.supportsStripedGl3() && caps.isGl3;
            final ByteBuffer prepacked = tryConsumePrepackedRgba(image, dstW, dstH, flipY);
            if (prepacked != null) {
                if (prepacked.isDirect()) {
                    try {
                        final ByteBuffer view = prepacked.capacity() == requiredBytes
                                ? prepacked
                                : prepacked.slice().order(ByteOrder.nativeOrder());
                        if (directGl3) {
                            return uploadSingleBufferGl3(handles, caps, shader, gl3, dstW, dstH, mipmap, view);
                        }
                        return uploadViaTextureIo(handles, caps, shader, gl3, dstW, dstH, mipmap, view);
                    } finally {
                        returnDirectBuffer(prepacked, poolGeneration);
                    }
                }
                final ByteBuffer pooled = borrowDirectBuffer(requiredBytes);
                try {
                    pooled.clear();
                    pooled.put(prepacked);
                    pooled.flip();
                    final ByteBuffer view = pooled.capacity() == requiredBytes
                            ? pooled
                            : pooled.slice().order(ByteOrder.nativeOrder());
                    if (directGl3) {
                        return uploadSingleBufferGl3(handles, caps, shader, gl3, dstW, dstH, mipmap, view);
                    }
                    return uploadViaTextureIo(handles, caps, shader, gl3, dstW, dstH, mipmap, view);
                } finally {
                    returnDirectBuffer(pooled, poolGeneration);
                }
            }
            if (requiredBytes > MAX_POOLED_BUFFER_BYTES && directGl3) {
                return uploadStripedGl3(handles, caps, shader, gl3, image, dstW, dstH, mipmap, flipY);
            }
            final ByteBuffer pooled = borrowDirectBuffer(requiredBytes);
            try {
                if (!packRgbaPremultiplied(image, dstW, dstH, flipY, pooled)) {
                    throw new IllegalStateException("Unexpected image layout during direct RGBA packing");
                }
                final ByteBuffer view = pooled.capacity() == requiredBytes
                        ? pooled
                        : pooled.slice().order(ByteOrder.nativeOrder());
                if (directGl3) {
                    return uploadSingleBufferGl3(handles, caps, shader, gl3, dstW, dstH, mipmap, view);
                }
                return uploadViaTextureIo(handles, caps, shader, gl3, dstW, dstH, mipmap, view);
            } finally {
                returnDirectBuffer(pooled, poolGeneration);
            }
        } finally {
            exitGlUpload();
        }
    }

    private static int uploadViaTextureIo(
            final JoglHandles handles,
            final GlCapabilities caps,
            final Object shader,
            final Object gl3,
            final int dstW,
            final int dstH,
            final boolean mipmap,
            final ByteBuffer view)
            throws Throwable {
        final Object profile = handles.getGlProfile.invokeExact(gl3);
        final Object textureData = handles.newTextureData.invokeExact(
                profile,
                GL_RGBA8,
                dstW,
                dstH,
                BORDER_ZERO,
                GL_RGBA,
                GL_UNSIGNED_BYTE,
                mipmap,
                false,
                false,
                (Buffer) view,
                (Object) null);
        final Object texture = handles.newTexture.invokeExact(gl3, textureData);
        if (handles.checkGlError != null) {
            handles.checkGlError.invokeExact(shader, gl3, MSG_CREATE_TEXTURE, false);
        }
        final boolean autoMipmap = (boolean) handles.isUsingAutoMipmapGeneration.invokeExact(texture);
        if (mipmap && !autoMipmap && caps.isGl3) {
            final int rawTexObj = (int) handles.getTextureObjectNoArg.invokeExact(texture);
            handles.glBindTexture.invokeExact(gl3, GL_TEXTURE_2D, rawTexObj);
            handles.glGenerateMipmap.invokeExact(gl3, GL_TEXTURE_2D);
            if (handles.checkGlError != null) {
                handles.checkGlError.invokeExact(shader, gl3, MSG_GENERATE_MIPMAP_GL3, false);
            }
        }
        handles.enableTexture.invokeExact(texture, gl3);
        handles.bindTexture.invokeExact(texture, gl3);
        return (int) handles.getTextureObject.invokeExact(texture, gl3);
    }

    private static int uploadSingleBufferGl3(
            final JoglHandles handles,
            final GlCapabilities caps,
            final Object shader,
            final Object gl3,
            final int dstW,
            final int dstH,
            final boolean mipmap,
            final ByteBuffer pixels)
            throws Throwable {
        final int[] scratch = GL_INT_SCRATCH.get();
        handles.glGenTextures.invokeExact(gl3, TEX_COUNT_ONE, scratch, SCRATCH_TEX_ID);
        final int texId = scratch[SCRATCH_TEX_ID];
        if (texId <= 0) {
            throw new IllegalStateException("glGenTextures returned invalid texture id: " + texId);
        }
        try {
            handles.glBindTexture.invokeExact(gl3, GL_TEXTURE_2D, texId);
            readUnpackState(handles, gl3, caps.isGl2Gl3, scratch);
            final int prevAlignment = scratch[SCRATCH_UNPACK_ALIGNMENT];
            final int prevRowLength = caps.isGl2Gl3 ? scratch[SCRATCH_UNPACK_ROW_LENGTH] : UNPACK_ZERO;
            final int prevSkipRows = caps.isGl2Gl3 ? scratch[SCRATCH_UNPACK_SKIP_ROWS] : UNPACK_ZERO;
            final int prevSkipPixels = caps.isGl2Gl3 ? scratch[SCRATCH_UNPACK_SKIP_PIXELS] : UNPACK_ZERO;
            final boolean changeAlignment = needsAlignmentReset(prevAlignment, dstW);
            try {
                applyUploadUnpackState(
                        handles, gl3, changeAlignment, caps.isGl2Gl3, prevRowLength, prevSkipRows, prevSkipPixels);
                handles.glTexImage2D.invokeExact(
                        gl3,
                        GL_TEXTURE_2D,
                        MIP_LEVEL_BASE,
                        GL_RGBA8,
                        dstW,
                        dstH,
                        BORDER_ZERO,
                        GL_RGBA,
                        GL_UNSIGNED_BYTE,
                        (Buffer) pixels);
            } finally {
                restoreUnpackState(
                        handles,
                        gl3,
                        changeAlignment,
                        prevAlignment,
                        caps.isGl2Gl3,
                        prevRowLength,
                        prevSkipRows,
                        prevSkipPixels);
            }
            finalizeDirectGl3Texture(handles, caps, shader, gl3, texId, mipmap);
            DIRECT_GL3_SINGLE_UPLOADS.incrementAndGet();
            return texId;
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            cleanupFailedTexture(handles, gl3, scratch, texId, failure);
            throw failure;
        }
    }

    private static void finalizeDirectGl3Texture(
            final JoglHandles handles,
            final GlCapabilities caps,
            final Object shader,
            final Object gl3,
            final int texId,
            final boolean mipmap)
            throws Throwable {
        final int minFilter = mipmap ? GL_LINEAR_MIPMAP_LINEAR : GL_LINEAR;
        handles.glTexParameteri.invokeExact(gl3, GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, minFilter);
        handles.glTexParameteri.invokeExact(gl3, GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR);
        handles.glTexParameteri.invokeExact(gl3, GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, caps.wrapMode);
        handles.glTexParameteri.invokeExact(gl3, GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, caps.wrapMode);
        if (handles.checkGlError != null) {
            handles.checkGlError.invokeExact(shader, gl3, MSG_CREATE_TEXTURE, false);
        }
        if (mipmap) {
            handles.glGenerateMipmap.invokeExact(gl3, GL_TEXTURE_2D);
            if (handles.checkGlError != null) {
                handles.checkGlError.invokeExact(shader, gl3, MSG_GENERATE_MIPMAP_GL3, false);
            }
        }
        // Match JOGL Texture.enable(gl) / bind(gl): enable only outside core profile, leave texture bound.
        if (!caps.isGlCore && handles.glEnable != null) {
            handles.glEnable.invokeExact(gl3, GL_TEXTURE_2D);
        }
        handles.glBindTexture.invokeExact(gl3, GL_TEXTURE_2D, texId);
    }

    private static int uploadStripedGl3(
            final JoglHandles handles,
            final GlCapabilities caps,
            final Object shader,
            final Object gl3,
            final BufferedImage image,
            final int dstW,
            final int dstH,
            final boolean mipmap,
            final boolean flipY)
            throws Throwable {
        final int rowBytes = dstW * BYTES_PER_PIXEL;
        final int stripRows = Math.max(1, MAX_POOLED_BUFFER_BYTES / rowBytes);
        final int maxBandRows = Math.min(dstH, stripRows);
        final int stripBufferBytes = maxBandRows * rowBytes;
        final int[] scratch = GL_INT_SCRATCH.get();
        handles.glGenTextures.invokeExact(gl3, TEX_COUNT_ONE, scratch, SCRATCH_TEX_ID);
        final int texId = scratch[SCRATCH_TEX_ID];
        if (texId <= 0) {
            throw new IllegalStateException("glGenTextures returned invalid texture id: " + texId);
        }
        try {
            handles.glBindTexture.invokeExact(gl3, GL_TEXTURE_2D, texId);
            handles.glTexImage2D.invokeExact(
                    gl3,
                    GL_TEXTURE_2D,
                    MIP_LEVEL_BASE,
                    GL_RGBA8,
                    dstW,
                    dstH,
                    BORDER_ZERO,
                    GL_RGBA,
                    GL_UNSIGNED_BYTE,
                    (Buffer) null);
            uploadStripedBandsWithSavedUnpackState(
                    handles, caps, gl3, image, dstW, dstH, stripRows, stripBufferBytes, flipY, scratch);
            finalizeDirectGl3Texture(handles, caps, shader, gl3, texId, mipmap);
            STRIPED_GL3_UPLOADS.incrementAndGet();
            return texId;
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            cleanupFailedTexture(handles, gl3, scratch, texId, failure);
            throw failure;
        }
    }

    private static void uploadStripedBandsWithSavedUnpackState(
            final JoglHandles handles,
            final GlCapabilities caps,
            final Object gl3,
            final BufferedImage image,
            final int dstW,
            final int dstH,
            final int stripRows,
            final int stripBufferBytes,
            final boolean flipY,
            final int[] scratch)
            throws Throwable {
        readUnpackState(handles, gl3, caps.isGl2Gl3, scratch);
        final int prevAlignment = scratch[SCRATCH_UNPACK_ALIGNMENT];
        final int prevRowLength = caps.isGl2Gl3 ? scratch[SCRATCH_UNPACK_ROW_LENGTH] : UNPACK_ZERO;
        final int prevSkipRows = caps.isGl2Gl3 ? scratch[SCRATCH_UNPACK_SKIP_ROWS] : UNPACK_ZERO;
        final int prevSkipPixels = caps.isGl2Gl3 ? scratch[SCRATCH_UNPACK_SKIP_PIXELS] : UNPACK_ZERO;
        final boolean changeAlignment = needsAlignmentReset(prevAlignment, dstW);
        final long poolGeneration = POOL_RELEASE_GENERATION.get();
        final ByteBuffer stripBuffer = borrowDirectBuffer(stripBufferBytes);
        try {
            applyUploadUnpackState(
                    handles, gl3, changeAlignment, caps.isGl2Gl3, prevRowLength, prevSkipRows, prevSkipPixels);
            for (int y = 0; y < dstH; y += stripRows) {
                final int bandRows = Math.min(stripRows, dstH - y);
                if (!packRgbaPremultipliedBand(image, dstW, dstH, y, bandRows, flipY, stripBuffer)) {
                    throw new IllegalStateException("Unexpected image layout during striped RGBA packing");
                }
                final ByteBuffer view = stripBuffer.limit() == stripBuffer.capacity()
                        ? stripBuffer
                        : stripBuffer.slice().order(ByteOrder.nativeOrder());
                handles.glTexSubImage2D.invokeExact(
                        gl3,
                        GL_TEXTURE_2D,
                        MIP_LEVEL_BASE,
                        ZERO_OFFSET,
                        y,
                        dstW,
                        bandRows,
                        GL_RGBA,
                        GL_UNSIGNED_BYTE,
                        (Buffer) view);
            }
        } finally {
            returnDirectBuffer(stripBuffer, poolGeneration);
            restoreUnpackState(
                    handles,
                    gl3,
                    changeAlignment,
                    prevAlignment,
                    caps.isGl2Gl3,
                    prevRowLength,
                    prevSkipRows,
                    prevSkipPixels);
        }
    }

    private static void readUnpackState(
            final JoglHandles handles, final Object gl3, final boolean isGl2Gl3, final int[] scratch) throws Throwable {
        handles.glGetIntegerv.invokeExact(gl3, GL_UNPACK_ALIGNMENT, scratch, SCRATCH_UNPACK_ALIGNMENT);
        if (isGl2Gl3) {
            handles.glGetIntegerv.invokeExact(gl3, GL_UNPACK_ROW_LENGTH, scratch, SCRATCH_UNPACK_ROW_LENGTH);
            handles.glGetIntegerv.invokeExact(gl3, GL_UNPACK_SKIP_ROWS, scratch, SCRATCH_UNPACK_SKIP_ROWS);
            handles.glGetIntegerv.invokeExact(gl3, GL_UNPACK_SKIP_PIXELS, scratch, SCRATCH_UNPACK_SKIP_PIXELS);
        }
    }

    private static boolean needsAlignmentReset(final int prevAlignment, final int dstW) {
        return prevAlignment == UNPACK_ALIGNMENT_EIGHT && (dstW & 1) != 0;
    }

    private static void applyUploadUnpackState(
            final JoglHandles handles,
            final Object gl3,
            final boolean changeAlignment,
            final boolean isGl2Gl3,
            final int prevRowLength,
            final int prevSkipRows,
            final int prevSkipPixels)
            throws Throwable {
        if (changeAlignment) {
            handles.glPixelStorei.invokeExact(gl3, GL_UNPACK_ALIGNMENT, UNPACK_ALIGNMENT_ONE);
        }
        if (isGl2Gl3) {
            if (prevRowLength != UNPACK_ZERO) {
                handles.glPixelStorei.invokeExact(gl3, GL_UNPACK_ROW_LENGTH, UNPACK_ZERO);
            }
            if (prevSkipRows != UNPACK_ZERO) {
                handles.glPixelStorei.invokeExact(gl3, GL_UNPACK_SKIP_ROWS, UNPACK_ZERO);
            }
            if (prevSkipPixels != UNPACK_ZERO) {
                handles.glPixelStorei.invokeExact(gl3, GL_UNPACK_SKIP_PIXELS, UNPACK_ZERO);
            }
        }
    }

    private static void restoreUnpackState(
            final JoglHandles handles,
            final Object gl3,
            final boolean changeAlignment,
            final int prevAlignment,
            final boolean isGl2Gl3,
            final int prevRowLength,
            final int prevSkipRows,
            final int prevSkipPixels) {
        try {
            if (changeAlignment) {
                handles.glPixelStorei.invokeExact(gl3, GL_UNPACK_ALIGNMENT, prevAlignment);
            }
            if (isGl2Gl3) {
                if (prevRowLength != UNPACK_ZERO) {
                    handles.glPixelStorei.invokeExact(gl3, GL_UNPACK_ROW_LENGTH, prevRowLength);
                }
                if (prevSkipRows != UNPACK_ZERO) {
                    handles.glPixelStorei.invokeExact(gl3, GL_UNPACK_SKIP_ROWS, prevSkipRows);
                }
                if (prevSkipPixels != UNPACK_ZERO) {
                    handles.glPixelStorei.invokeExact(gl3, GL_UNPACK_SKIP_PIXELS, prevSkipPixels);
                }
            }
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
        }
    }

    private static void cleanupFailedTexture(
            final JoglHandles handles,
            final Object gl3,
            final int[] scratch,
            final int texId,
            final Throwable rootCause) {
        try {
            handles.glBindTexture.invokeExact(gl3, GL_TEXTURE_2D, UNPACK_ZERO);
        } catch (final Throwable suppressed) {
            FatalErrors.rethrowIfFatal(suppressed);
            rootCause.addSuppressed(suppressed);
        }
        try {
            scratch[SCRATCH_TEX_ID] = texId;
            handles.glDeleteTextures.invokeExact(gl3, TEX_COUNT_ONE, scratch, SCRATCH_TEX_ID);
        } catch (final Throwable suppressed) {
            FatalErrors.rethrowIfFatal(suppressed);
            rootCause.addSuppressed(suppressed);
        }
    }

    /**
     * Reports whether any thread is currently packing or uploading a texture to OpenGL.
     *
     * @return {@code true} while at least one GL texture upload is active
     */
    public static boolean hasActiveGlUpload() {
        return ACTIVE_GL_UPLOADS.get() > 0;
    }

    /**
     * Waits up to {@code maxWaitMillis} for active GL texture uploads to finish so low-priority
     * background work yields CPU and memory bandwidth to the GL thread.
     *
     * @param maxWaitMillis maximum wait duration in milliseconds
     * @return {@code true} if no GL upload is active on return, {@code false} if timed out or interrupted
     */
    public static boolean awaitGlUploadIdle(final long maxWaitMillis) {
        if (maxWaitMillis <= 0L || ACTIVE_GL_UPLOADS.get() <= 0) {
            return ACTIVE_GL_UPLOADS.get() <= 0;
        }
        final long deadlineNanos = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(maxWaitMillis);
        synchronized (GL_UPLOAD_IDLE_LOCK) {
            while (ACTIVE_GL_UPLOADS.get() > 0) {
                final long remainingNanos = deadlineNanos - System.nanoTime();
                if (remainingNanos <= 0L) {
                    return false;
                }
                final long waitMillis = remainingNanos / NANOS_PER_MILLI;
                final int waitNanos = (int) (remainingNanos % NANOS_PER_MILLI);
                try {
                    // ast-grep-ignore: no-sleep-polling-loop (deadline-bounded GL upload idle wait)
                    GL_UPLOAD_IDLE_LOCK.wait(waitMillis, waitNanos);
                } catch (final InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    return false;
                }
            }
            return true;
        }
    }

    static void enterGlUpload() {
        ACTIVE_GL_UPLOADS.incrementAndGet();
    }

    static void exitGlUpload() {
        if (ACTIVE_GL_UPLOADS.decrementAndGet() <= 0) {
            synchronized (GL_UPLOAD_IDLE_LOCK) {
                GL_UPLOAD_IDLE_LOCK.notifyAll();
            }
        }
    }

    /**
     * Packs an active texture image into premultiplied RGBA bytes off the GL thread and caches it
     * within the bounded pre-pack budget for single-use GL upload consumption.
     *
     * @param image decoded source image
     * @param dstW target texture width including mipmap padding
     * @param dstH target texture height including mipmap padding
     * @param flipY whether rows must be vertically inverted
     */
    public static void offerPrepackedRgba(
            final BufferedImage image, final int dstW, final int dstH, final boolean flipY) {
        offerPrepackedRgba(
                image,
                dstW,
                dstH,
                flipY,
                ModelOpenFlowBridge.NO_LOAD_SESSION,
                0L,
                DirectTextureUploadBridge::borrowDirectBuffer);
    }

    /**
     * Packs an active texture image into premultiplied RGBA bytes off the GL thread while verifying
     * that {@code loadSessionId} remains active at entry, reservation, and cache commit checkpoints.
     *
     * @param image decoded source image
     * @param dstW target texture width including mipmap padding
     * @param dstH target texture height including mipmap padding
     * @param flipY whether rows must be vertically inverted
     * @param loadSessionId active load session generation, or {@link ModelOpenFlowBridge#NO_LOAD_SESSION}
     */
    public static void offerPrepackedRgba(
            final BufferedImage image, final int dstW, final int dstH, final boolean flipY, final long loadSessionId) {
        offerPrepackedRgba(image, dstW, dstH, flipY, loadSessionId, 0L, DirectTextureUploadBridge::borrowDirectBuffer);
    }

    static boolean offerPrepackedRgba(
            final BufferedImage image,
            final int dstW,
            final int dstH,
            final boolean flipY,
            final long loadSessionId,
            final long inheritedDecodeBytes) {
        return offerPrepackedRgba(
                image,
                dstW,
                dstH,
                flipY,
                loadSessionId,
                inheritedDecodeBytes,
                DirectTextureUploadBridge::borrowDirectBuffer);
    }

    static void offerPrepackedRgba(
            final BufferedImage image,
            final int dstW,
            final int dstH,
            final boolean flipY,
            final IntFunction<ByteBuffer> bufferSupplier) {
        offerPrepackedRgba(image, dstW, dstH, flipY, ModelOpenFlowBridge.NO_LOAD_SESSION, 0L, bufferSupplier);
    }

    static boolean offerPrepackedRgba(
            final BufferedImage image,
            final int dstW,
            final int dstH,
            final boolean flipY,
            final long loadSessionId,
            final long inheritedDecodeBytes,
            final IntFunction<ByteBuffer> bufferSupplier) {
        if (image == null
                || dstW <= 0
                || dstH <= 0
                || bufferSupplier == null
                || !ModelOpenFlowBridge.isLoadSessionActive(loadSessionId)) {
            return false;
        }
        final int srcW = image.getWidth();
        final int srcH = image.getHeight();
        if (!isPackableLayout(image, srcW, srcH, dstW, dstH)) {
            return false;
        }
        final long requiredLong = (long) dstW * dstH * BYTES_PER_PIXEL;
        if (requiredLong <= 0L || requiredLong > MAX_SINGLE_PREPACK_BYTES) {
            return false;
        }
        final int requiredBytes = (int) requiredLong;
        final PrepackKey lookupKey = new PrepackKey(image, dstW, dstH, flipY, null);
        final ModelOpenMemoryBudget budget = ModelOpenMemoryBudget.shared();
        final List<ByteBuffer> staleBeforeReserve;
        final long reservedGeneration;
        final long poolGeneration;
        boolean reserved = false;
        boolean transferredDecodeBudget = false;
        synchronized (PREPACK_CACHE_LOCK) {
            staleBeforeReserve = expungeStalePrepackEntries(budget);
            poolGeneration = POOL_RELEASE_GENERATION.get();
            if (ModelOpenFlowBridge.isLoadSessionActive(loadSessionId)
                    && !PREPACK_CACHE.containsKey(lookupKey)
                    && prepackedCacheBytes + requiredBytes <= MAX_PREPACKED_CACHE_BYTES) {
                final boolean budgetAcquired = inheritedDecodeBytes > 0L
                        ? budget.transferDecodeToPrepack(inheritedDecodeBytes, requiredBytes, loadSessionId)
                        : budget.tryReserveTexturePrepack(requiredBytes, loadSessionId);
                if (budgetAcquired) {
                    prepackedCacheBytes += requiredBytes;
                    reservedGeneration = prepackCacheGeneration;
                    reserved = true;
                    transferredDecodeBudget = inheritedDecodeBytes > 0L;
                } else {
                    reservedGeneration = 0L;
                }
            } else {
                reservedGeneration = 0L;
            }
        }
        returnDirectBuffers(staleBeforeReserve, poolGeneration);
        if (!reserved) {
            return false;
        }

        ByteBuffer buffer = null;
        boolean committed = false;
        try {
            if (!ModelOpenFlowBridge.isLoadSessionActive(loadSessionId)) {
                return transferredDecodeBudget;
            }
            buffer = bufferSupplier.apply(requiredBytes);
            if (buffer == null || !ModelOpenFlowBridge.isLoadSessionActive(loadSessionId)) {
                return transferredDecodeBudget;
            }
            if (!packRgbaPremultipliedBand(image, dstW, dstH, ZERO_OFFSET, dstH, flipY, buffer, null, false)) {
                return transferredDecodeBudget;
            }
            List<ByteBuffer> staleOnCommit = null;
            final long commitPoolGeneration;
            synchronized (PREPACK_CACHE_LOCK) {
                commitPoolGeneration = POOL_RELEASE_GENERATION.get();
                if (ModelOpenFlowBridge.isLoadSessionActive(loadSessionId)
                        && prepackCacheGeneration == reservedGeneration) {
                    staleOnCommit = expungeStalePrepackEntries(budget);
                    if (!PREPACK_CACHE.containsKey(lookupKey)) {
                        PREPACK_CACHE.put(
                                new PrepackKey(image, dstW, dstH, flipY, PREPACK_REF_QUEUE),
                                new PrepackEntry(buffer, requiredBytes));
                        committed = true;
                    }
                }
            }
            returnDirectBuffers(staleOnCommit, commitPoolGeneration);
            return transferredDecodeBudget;
        } catch (final OutOfMemoryError ignored) {
            PREPACK_OOM_SKIPS.incrementAndGet();
            return transferredDecodeBudget;
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            return transferredDecodeBudget;
        } finally {
            if (!committed) {
                long releaseBudgetBytes = 0L;
                synchronized (PREPACK_CACHE_LOCK) {
                    if (prepackCacheGeneration == reservedGeneration) {
                        prepackedCacheBytes = Math.max(0L, prepackedCacheBytes - requiredBytes);
                        releaseBudgetBytes = requiredBytes;
                    }
                }
                if (releaseBudgetBytes > 0L) {
                    budget.releaseTexturePrepack(releaseBudgetBytes);
                }
                if (buffer != null && buffer.isDirect() && ModelOpenFlowBridge.isLoadSessionActive(loadSessionId)) {
                    returnDirectBuffer(buffer, poolGeneration);
                }
            }
        }
    }

    /**
     * Atomically removes and returns a pre-packed premultiplied RGBA buffer matching the image
     * identity and target layout, or {@code null} on cache miss.
     *
     * @param image decoded source image
     * @param dstW target texture width including mipmap padding
     * @param dstH target texture height including mipmap padding
     * @param flipY whether rows are vertically inverted
     * @return direct {@code ByteBuffer} positioned at {@code 0} with limit {@code dstW * dstH * 4},
     *     or {@code null}
     */
    public static ByteBuffer tryConsumePrepackedRgba(
            final BufferedImage image, final int dstW, final int dstH, final boolean flipY) {
        if (image == null || dstW <= 0 || dstH <= 0) {
            return null;
        }
        final ModelOpenMemoryBudget budget = ModelOpenMemoryBudget.shared();
        final PrepackEntry entry;
        final List<ByteBuffer> staleBuffers;
        final long poolGeneration;
        synchronized (PREPACK_CACHE_LOCK) {
            staleBuffers = expungeStalePrepackEntries(budget);
            poolGeneration = POOL_RELEASE_GENERATION.get();
            if (PREPACK_CACHE.isEmpty()) {
                entry = null;
            } else {
                entry = PREPACK_CACHE.remove(new PrepackKey(image, dstW, dstH, flipY, null));
                if (entry != null) {
                    prepackedCacheBytes = Math.max(0L, prepackedCacheBytes - entry.requiredBytes());
                }
            }
        }
        if (entry != null) {
            budget.releaseTexturePrepack(entry.requiredBytes());
        }
        returnDirectBuffers(staleBuffers, poolGeneration);
        if (entry == null) {
            return null;
        }
        final ByteBuffer cached = entry.buffer();
        cached.position(ZERO_OFFSET).limit(entry.requiredBytes());
        PREPACK_CACHE_HITS.incrementAndGet();
        return cached;
    }

    /**
     * Drops all unconsumed pre-packed RGBA buffers, recycles them into the bounded direct buffer
     * pool for subsequent model opens, and resets the pre-pack cache byte budget.
     */
    public static void clearPrepackedCache() {
        clearPrepackedCache(true);
    }

    /**
     * Releases all retained off-heap texture buffers across the pre-packed RGBA cache, direct
     * buffer pool, and oversized fallback slot without recycling evicted buffers back into the
     * pool.
     */
    public static void releaseRetainedState() {
        clearPrepackedCache(false);
        clearDirectBufferPool();
        clearTransientFallbackBuffer();
    }

    private static void clearPrepackedCache(final boolean recycleToPool) {
        final ModelOpenMemoryBudget budget = ModelOpenMemoryBudget.shared();
        final List<ByteBuffer> evictedBuffers;
        final long poolGeneration;
        final long releasedBytes;
        synchronized (PREPACK_CACHE_LOCK) {
            poolGeneration = POOL_RELEASE_GENERATION.get();
            if (PREPACK_CACHE.isEmpty()) {
                evictedBuffers = null;
            } else {
                if (recycleToPool) {
                    evictedBuffers = new ArrayList<>(PREPACK_CACHE.size());
                    for (final PrepackEntry entry : PREPACK_CACHE.values()) {
                        if (entry.buffer().isDirect()) {
                            evictedBuffers.add(entry.buffer());
                        }
                    }
                } else {
                    evictedBuffers = null;
                }
                PREPACK_CACHE.clear();
            }
            while (PREPACK_REF_QUEUE.poll() != null) {
                // Drain stale weak keys.
            }
            releasedBytes = prepackedCacheBytes;
            prepackedCacheBytes = 0L;
            prepackCacheGeneration++;
        }
        if (releasedBytes > 0L) {
            budget.releaseTexturePrepack(releasedBytes);
        }
        if (recycleToPool) {
            returnDirectBuffers(evictedBuffers, poolGeneration);
        }
    }

    private static List<ByteBuffer> expungeStalePrepackEntries(final ModelOpenMemoryBudget budget) {
        List<ByteBuffer> removedBuffers = null;
        long expungedBytes = 0L;
        PrepackKey stale;
        while ((stale = (PrepackKey) PREPACK_REF_QUEUE.poll()) != null) {
            final PrepackEntry removed = PREPACK_CACHE.remove(stale);
            if (removed != null) {
                prepackedCacheBytes = Math.max(0L, prepackedCacheBytes - removed.requiredBytes());
                expungedBytes += removed.requiredBytes();
                if (removed.buffer().isDirect()) {
                    if (removedBuffers == null) {
                        removedBuffers = new ArrayList<>();
                    }
                    removedBuffers.add(removed.buffer());
                }
            }
        }
        if (expungedBytes > 0L) {
            budget.releaseTexturePrepack(expungedBytes);
        }
        return removedBuffers;
    }

    private static void returnDirectBuffers(final List<ByteBuffer> buffers, final long expectedPoolGeneration) {
        if (buffers == null) {
            return;
        }
        for (final ByteBuffer buffer : buffers) {
            returnDirectBuffer(buffer, expectedPoolGeneration);
        }
    }

    /**
     * Releases any transient oversized fallback buffer held outside the 64 MiB buffer pool.
     */
    public static void clearTransientFallbackBuffer() {
        synchronized (FALLBACK_LOCK) {
            POOL_RELEASE_GENERATION.incrementAndGet();
            transientFallbackBuffer = null;
        }
    }

    /**
     * Clears all idle direct buffers held in the bounded 64 MiB direct buffer pool and advances
     * the release generation so concurrent uploads or pre-packs do not repopulate the pool.
     */
    public static void clearDirectBufferPool() {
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

    static long stripedGl3UploadCount() {
        return STRIPED_GL3_UPLOADS.get();
    }

    static long directGl3SingleUploadCount() {
        return DIRECT_GL3_SINGLE_UPLOADS.get();
    }

    static long prepackedCacheHitCount() {
        return PREPACK_CACHE_HITS.get();
    }

    static long prepackOomSkipCount() {
        return PREPACK_OOM_SKIPS.get();
    }

    static void recordPrepackOomSkip() {
        PREPACK_OOM_SKIPS.incrementAndGet();
    }

    static long prepackedCacheBytes() {
        final ModelOpenMemoryBudget budget = ModelOpenMemoryBudget.shared();
        final List<ByteBuffer> staleBuffers;
        final long bytes;
        final long poolGeneration;
        synchronized (PREPACK_CACHE_LOCK) {
            staleBuffers = expungeStalePrepackEntries(budget);
            poolGeneration = POOL_RELEASE_GENERATION.get();
            bytes = prepackedCacheBytes;
        }
        returnDirectBuffers(staleBuffers, poolGeneration);
        return bytes;
    }

    static int prepackedCacheEntryCount() {
        synchronized (PREPACK_CACHE_LOCK) {
            return PREPACK_CACHE.size();
        }
    }

    static long oversizedDirectAllocationCount() {
        return OVERSIZED_DIRECT_ALLOCATIONS.get();
    }

    static long fallbackBufferReuseCount() {
        return FALLBACK_BUFFER_REUSES.get();
    }

    static long parallelBandPackCount() {
        return PARALLEL_BAND_PACKS.get();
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

    private static ByteBuffer borrowDirectBuffer(final int requiredBytes) {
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

    private static void returnDirectBuffer(final ByteBuffer buffer, final long expectedPoolGeneration) {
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

    private static ByteBuffer findSmallestPooled() {
        ByteBuffer smallest = null;
        for (final ByteBuffer candidate : DIRECT_BUFFER_POOL) {
            if (smallest == null || candidate.capacity() < smallest.capacity()) {
                smallest = candidate;
            }
        }
        return smallest;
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

    private static JoglHandles resolveHandles(final Object shader, final Object gl3) {
        final JoglHandles current = cachedHandles;
        if (current != null && current.loader == gl3.getClass().getClassLoader()) {
            return current;
        }
        try {
            final ClassLoader loader = gl3.getClass().getClassLoader();
            final Class<?> glProfileClass = HostClassCache.load(loader, GL_PROFILE_CLASS, false);
            final Class<?> glClass = HostClassCache.load(loader, GL_CLASS, false);
            final Class<?> gl3Class = HostClassCache.load(loader, GL3_CLASS, false);
            final Class<?> textureDataClass = HostClassCache.load(loader, TEXTURE_DATA_CLASS, false);
            final Class<?> flusherClass = HostClassCache.load(loader, TEXTURE_FLUSHER_CLASS, false);
            final Class<?> textureIoClass = HostClassCache.load(loader, TEXTURE_IO_CLASS, false);
            final Class<?> textureClass = HostClassCache.load(loader, TEXTURE_CLASS, false);

            final MethodHandles.Lookup lookup = MethodHandles.publicLookup();
            final MethodHandle getGlProfile = adaptExact(
                    lookup.findVirtual(glClass, METHOD_GET_GL_PROFILE, MethodType.methodType(glProfileClass)),
                    MethodType.methodType(Object.class, Object.class));
            final Constructor<?> ctor = HostHandleBinder.publicConstructor(
                    textureDataClass,
                    glProfileClass,
                    int.class,
                    int.class,
                    int.class,
                    int.class,
                    int.class,
                    int.class,
                    boolean.class,
                    boolean.class,
                    boolean.class,
                    Buffer.class,
                    flusherClass);
            final MethodHandle newTextureData = adaptExact(
                    lookup.unreflectConstructor(ctor),
                    MethodType.methodType(
                            Object.class,
                            Object.class,
                            int.class,
                            int.class,
                            int.class,
                            int.class,
                            int.class,
                            int.class,
                            boolean.class,
                            boolean.class,
                            boolean.class,
                            Buffer.class,
                            Object.class));
            final MethodHandle newTexture = adaptExact(
                    lookup.findStatic(
                            textureIoClass,
                            METHOD_NEW_TEXTURE,
                            MethodType.methodType(textureClass, glClass, textureDataClass)),
                    MethodType.methodType(Object.class, Object.class, Object.class));
            final MethodHandle isAutoMipmap = adaptExact(
                    lookup.findVirtual(textureClass, METHOD_IS_AUTO_MIPMAP, MethodType.methodType(boolean.class)),
                    MethodType.methodType(boolean.class, Object.class));
            final MethodHandle isGl3 = adaptExact(
                    lookup.findVirtual(glClass, METHOD_IS_GL3, MethodType.methodType(boolean.class)),
                    MethodType.methodType(boolean.class, Object.class));
            final MethodHandle getTextureObjectNoArg = adaptExact(
                    lookup.findVirtual(textureClass, METHOD_GET_TEXTURE_OBJECT, MethodType.methodType(int.class)),
                    MethodType.methodType(int.class, Object.class));
            final MethodHandle glBindTexture = adaptExact(
                    lookup.findVirtual(
                            glClass, METHOD_GL_BIND_TEXTURE, MethodType.methodType(void.class, int.class, int.class)),
                    MethodType.methodType(void.class, Object.class, int.class, int.class));
            final MethodHandle glGenerateMipmap = adaptExact(
                    lookup.findVirtual(
                            glClass, METHOD_GL_GENERATE_MIPMAP, MethodType.methodType(void.class, int.class)),
                    MethodType.methodType(void.class, Object.class, int.class));
            final MethodHandle enableTexture = adaptExact(
                    lookup.findVirtual(textureClass, METHOD_ENABLE, MethodType.methodType(void.class, glClass)),
                    MethodType.methodType(void.class, Object.class, Object.class));
            final MethodHandle bindTexture = adaptExact(
                    lookup.findVirtual(textureClass, METHOD_BIND, MethodType.methodType(void.class, glClass)),
                    MethodType.methodType(void.class, Object.class, Object.class));
            final MethodHandle getTextureObject = adaptExact(
                    lookup.findVirtual(
                            textureClass, METHOD_GET_TEXTURE_OBJECT, MethodType.methodType(int.class, glClass)),
                    MethodType.methodType(int.class, Object.class, Object.class));
            final MethodHandle checkGlError = adaptExact(
                    findShaderGlErrorMethod(lookup, shader.getClass(), glClass),
                    MethodType.methodType(void.class, Object.class, Object.class, String.class, boolean.class));

            final MethodHandle isGl2Gl3 = adaptExact(
                    findOptionalVirtual(lookup, glClass, METHOD_IS_GL2GL3, MethodType.methodType(boolean.class)),
                    MethodType.methodType(boolean.class, Object.class));
            final MethodHandle isGlCore = adaptExact(
                    findOptionalVirtual(lookup, glClass, METHOD_IS_GL_CORE, MethodType.methodType(boolean.class)),
                    MethodType.methodType(boolean.class, Object.class));
            final MethodHandle isGl2 = adaptExact(
                    findOptionalVirtual(lookup, glClass, METHOD_IS_GL2, MethodType.methodType(boolean.class)),
                    MethodType.methodType(boolean.class, Object.class));
            final MethodHandle isExtensionAvailable = adaptExact(
                    findOptionalVirtual(
                            lookup,
                            glClass,
                            METHOD_IS_EXTENSION_AVAILABLE,
                            MethodType.methodType(boolean.class, String.class)),
                    MethodType.methodType(boolean.class, Object.class, String.class));
            final MethodHandle glGenTextures = adaptExact(
                    findOptionalVirtual(
                            lookup,
                            glClass,
                            METHOD_GL_GEN_TEXTURES,
                            MethodType.methodType(void.class, int.class, int[].class, int.class)),
                    MethodType.methodType(void.class, Object.class, int.class, int[].class, int.class));
            final MethodHandle glDeleteTextures = adaptExact(
                    findOptionalVirtual(
                            lookup,
                            glClass,
                            METHOD_GL_DELETE_TEXTURES,
                            MethodType.methodType(void.class, int.class, int[].class, int.class)),
                    MethodType.methodType(void.class, Object.class, int.class, int[].class, int.class));
            final MethodHandle glEnable = adaptExact(
                    findOptionalVirtual(
                            lookup, glClass, METHOD_GL_ENABLE, MethodType.methodType(void.class, int.class)),
                    MethodType.methodType(void.class, Object.class, int.class));
            final MethodHandle glGetIntegerv = adaptExact(
                    findOptionalVirtual(
                            lookup,
                            glClass,
                            METHOD_GL_GET_INTEGERV,
                            MethodType.methodType(void.class, int.class, int[].class, int.class)),
                    MethodType.methodType(void.class, Object.class, int.class, int[].class, int.class));
            final MethodHandle glPixelStorei = adaptExact(
                    findOptionalVirtual(
                            lookup,
                            glClass,
                            METHOD_GL_PIXEL_STOREI,
                            MethodType.methodType(void.class, int.class, int.class)),
                    MethodType.methodType(void.class, Object.class, int.class, int.class));
            final MethodHandle glTexParameteri = adaptExact(
                    findOptionalVirtual(
                            lookup,
                            glClass,
                            METHOD_GL_TEX_PARAMETERI,
                            MethodType.methodType(void.class, int.class, int.class, int.class)),
                    MethodType.methodType(void.class, Object.class, int.class, int.class, int.class));
            final MethodType texImage2dExact = MethodType.methodType(
                    void.class,
                    Object.class,
                    int.class,
                    int.class,
                    int.class,
                    int.class,
                    int.class,
                    int.class,
                    int.class,
                    int.class,
                    Buffer.class);
            final MethodHandle glTexImage2D = adaptExact(
                    findOptionalVirtualAny(
                            lookup,
                            METHOD_GL_TEX_IMAGE_2D,
                            MethodType.methodType(
                                    void.class,
                                    int.class,
                                    int.class,
                                    int.class,
                                    int.class,
                                    int.class,
                                    int.class,
                                    int.class,
                                    int.class,
                                    Buffer.class),
                            gl3Class,
                            glClass),
                    texImage2dExact);
            final MethodHandle glTexSubImage2D = adaptExact(
                    findOptionalVirtualAny(
                            lookup,
                            METHOD_GL_TEX_SUB_IMAGE_2D,
                            MethodType.methodType(
                                    void.class,
                                    int.class,
                                    int.class,
                                    int.class,
                                    int.class,
                                    int.class,
                                    int.class,
                                    int.class,
                                    int.class,
                                    Buffer.class),
                            gl3Class,
                            glClass),
                    texImage2dExact);

            final JoglHandles resolved = new JoglHandles(
                    loader,
                    getGlProfile,
                    newTextureData,
                    newTexture,
                    isAutoMipmap,
                    isGl3,
                    isGl2Gl3,
                    isGlCore,
                    isGl2,
                    isExtensionAvailable,
                    getTextureObjectNoArg,
                    glGenTextures,
                    glDeleteTextures,
                    glBindTexture,
                    glEnable,
                    glGenerateMipmap,
                    glGetIntegerv,
                    glPixelStorei,
                    glTexParameteri,
                    glTexImage2D,
                    glTexSubImage2D,
                    enableTexture,
                    bindTexture,
                    getTextureObject,
                    checkGlError);
            cachedHandles = resolved;
            return resolved;
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            return null;
        }
    }

    private static MethodHandle adaptExact(final MethodHandle handle, final MethodType targetType) {
        return handle == null ? null : handle.asType(targetType);
    }

    private static GlCapabilities resolveGlCapabilities(final JoglHandles handles, final Object gl3) throws Throwable {
        for (int i = ZERO_OFFSET; i < GL_CAPABILITY_CACHE_SLOTS; i++) {
            final GlCapabilities entry = GL_CAPABILITY_CACHE.get(i);
            if (entry != null && entry.glRef.get() == gl3) {
                return entry;
            }
        }
        final boolean isGl3 = (boolean) handles.isGl3.invokeExact(gl3);
        final boolean isGl2Gl3;
        final int wrapMode;
        final boolean isGlCore;
        if (isGl3 && handles.supportsStripedGl3()) {
            isGl2Gl3 = handles.isGl2Gl3 != null && (boolean) handles.isGl2Gl3.invokeExact(gl3);
            final boolean clampToEdge = (boolean) handles.isExtensionAvailable.invokeExact(gl3, EXT_GL_VERSION_1_2)
                    || !(boolean) handles.isGl2.invokeExact(gl3);
            wrapMode = clampToEdge ? GL_CLAMP_TO_EDGE : GL_CLAMP;
            isGlCore = handles.isGlCore != null && (boolean) handles.isGlCore.invokeExact(gl3);
        } else {
            isGl2Gl3 = false;
            wrapMode = GL_CLAMP_TO_EDGE;
            isGlCore = false;
        }
        final GlCapabilities resolved = new GlCapabilities(gl3, isGl3, isGl2Gl3, wrapMode, isGlCore);
        synchronized (GL_CAPABILITY_CACHE_LOCK) {
            int targetSlot = -1;
            for (int i = ZERO_OFFSET; i < GL_CAPABILITY_CACHE_SLOTS; i++) {
                final GlCapabilities existing = GL_CAPABILITY_CACHE.get(i);
                if (existing != null && existing.glRef.get() == gl3) {
                    return existing;
                }
                if (targetSlot < ZERO_OFFSET && (existing == null || existing.glRef.get() == null)) {
                    targetSlot = i;
                }
            }
            if (targetSlot < ZERO_OFFSET) {
                targetSlot = nextGlCapabilitySlot;
                nextGlCapabilitySlot = (nextGlCapabilitySlot + 1) % GL_CAPABILITY_CACHE_SLOTS;
            }
            GL_CAPABILITY_CACHE.set(targetSlot, resolved);
        }
        return resolved;
    }

    private static final class GlCapabilities {
        private final WeakReference<Object> glRef;
        private final boolean isGl3;
        private final boolean isGl2Gl3;
        private final int wrapMode;
        private final boolean isGlCore;

        private GlCapabilities(
                final Object gl3,
                final boolean isGl3,
                final boolean isGl2Gl3,
                final int wrapMode,
                final boolean isGlCore) {
            this.glRef = new WeakReference<>(gl3);
            this.isGl3 = isGl3;
            this.isGl2Gl3 = isGl2Gl3;
            this.wrapMode = wrapMode;
            this.isGlCore = isGlCore;
        }
    }

    private static MethodHandle findOptionalVirtual(
            final MethodHandles.Lookup lookup,
            final Class<?> targetClass,
            final String name,
            final MethodType methodType) {
        try {
            return lookup.findVirtual(targetClass, name, methodType);
        } catch (final NoSuchMethodException | IllegalAccessException ignored) {
            return null;
        }
    }

    private static MethodHandle findOptionalVirtualAny(
            final MethodHandles.Lookup lookup,
            final String name,
            final MethodType methodType,
            final Class<?>... candidates) {
        for (final Class<?> candidate : candidates) {
            if (candidate == null) {
                continue;
            }
            final MethodHandle handle = findOptionalVirtual(lookup, candidate, name, methodType);
            if (handle != null) {
                return handle;
            }
        }
        return null;
    }

    private static MethodHandle findShaderGlErrorMethod(
            final MethodHandles.Lookup lookup, final Class<?> shaderClass, final Class<?> glClass) {
        try {
            final Method m = HostHandleBinder.publicMethod(
                    shaderClass, OptimizationModelHostNames.SHADER_METHOD_A, glClass, String.class, boolean.class);
            if (m.getReturnType() == int.class) {
                return lookup.unreflect(m);
            }
        } catch (final NoSuchMethodException | IllegalAccessException ignored) {
            // Optional diagnostic error check method not present on mock targets.
        }
        return null;
    }

    private record PrepackEntry(ByteBuffer buffer, int requiredBytes) {}

    private static final class PrepackKey extends WeakReference<BufferedImage> {

        private final int dstW;
        private final int dstH;
        private final boolean flipY;
        private final int hashCode;

        private PrepackKey(
                final BufferedImage image,
                final int dstW,
                final int dstH,
                final boolean flipY,
                final ReferenceQueue<BufferedImage> queue) {
            super(image, queue);
            this.dstW = dstW;
            this.dstH = dstH;
            this.flipY = flipY;
            int hash = System.identityHashCode(image);
            hash = HASH_PRIME * hash + dstW;
            hash = HASH_PRIME * hash + dstH;
            hash = HASH_PRIME * hash + (flipY ? HASH_TRUE : HASH_FALSE);
            this.hashCode = hash;
        }

        @Override
        public int hashCode() {
            return this.hashCode;
        }

        @Override
        public boolean equals(final Object other) {
            if (this == other) {
                return true;
            }
            if (!(other instanceof PrepackKey candidate)) {
                return false;
            }
            if (this.dstW != candidate.dstW || this.dstH != candidate.dstH || this.flipY != candidate.flipY) {
                return false;
            }
            final BufferedImage left = this.get();
            final BufferedImage right = candidate.get();
            return left != null && left == right;
        }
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
                            PACK_WORKER_PREFIX, RuntimeThreads.contextClassLoader(DirectTextureUploadBridge.class)));
        }
    }

    private record JoglHandles(
            ClassLoader loader,
            MethodHandle getGlProfile,
            MethodHandle newTextureData,
            MethodHandle newTexture,
            MethodHandle isUsingAutoMipmapGeneration,
            MethodHandle isGl3,
            MethodHandle isGl2Gl3,
            MethodHandle isGlCore,
            MethodHandle isGl2,
            MethodHandle isExtensionAvailable,
            MethodHandle getTextureObjectNoArg,
            MethodHandle glGenTextures,
            MethodHandle glDeleteTextures,
            MethodHandle glBindTexture,
            MethodHandle glEnable,
            MethodHandle glGenerateMipmap,
            MethodHandle glGetIntegerv,
            MethodHandle glPixelStorei,
            MethodHandle glTexParameteri,
            MethodHandle glTexImage2D,
            MethodHandle glTexSubImage2D,
            MethodHandle enableTexture,
            MethodHandle bindTexture,
            MethodHandle getTextureObject,
            MethodHandle checkGlError) {

        boolean supportsStripedGl3() {
            return isGl3 != null
                    && isGl2 != null
                    && isExtensionAvailable != null
                    && glGenTextures != null
                    && glDeleteTextures != null
                    && glBindTexture != null
                    && glGenerateMipmap != null
                    && glGetIntegerv != null
                    && glPixelStorei != null
                    && glTexParameteri != null
                    && glTexImage2D != null
                    && glTexSubImage2D != null;
        }
    }
}
