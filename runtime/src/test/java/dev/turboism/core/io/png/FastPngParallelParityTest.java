package dev.turboism.core.io.png;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.optimization.EdgeCleanFastOp;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferByte;
import java.awt.image.DataBufferInt;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.zip.Adler32;
import java.util.zip.CRC32;
import java.util.zip.Deflater;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;

/**
 * Verifies lossless parity for parallel PNG strip encoding, Adler-32 combination, and parallel edge cleaning.
 */
final class FastPngParallelParityTest {

    private static final long TEST_SEED = 0x7A31C0DEL;
    private static final int PARALLEL_ODD_WIDTH = 1025;
    private static final int PARALLEL_ODD_HEIGHT = 1027;
    private static final int SMALL_WIDTH = 131;
    private static final int SMALL_HEIGHT = 97;
    private static final int EDGE_CLEAN_WIDTH = 320;
    private static final int EDGE_CLEAN_HEIGHT = 260;
    private static final int EDGE_CLEAN_RADIUS = 3;
    private static final int OPAQUE_ALPHA_MASK = 0xFF000000;
    private static final int RGB_MASK = 0x00FFFFFF;
    private static final int BYTE_MASK = 0xFF;
    private static final int SHIFT_ALPHA = 24;
    private static final int SHIFT_RED = 16;
    private static final int SHIFT_GREEN = 8;
    private static final int BYTES_PER_ABGR = 4;
    private static final int BYTES_PER_BGR = 3;
    private static final int INTEGER_BYTES = Integer.BYTES;
    private static final int PNG_SIGNATURE_BYTES = 8;
    private static final String IDAT_CHUNK_TYPE = "IDAT";
    private static final int EMPTY_CHUNK_BYTES = 0;

    // 1600x655 holds 1,048,000 pixels, just below the parallel pixel gate.
    // The layout therefore exercises the sequential assembly path at parallel-scale size.
    private static final int SEQUENTIAL_WIDTH = 1600;
    private static final int SEQUENTIAL_HEIGHT = 655;
    private static final int PARALLEL_WIDTH = 1024;
    private static final int PARALLEL_HEIGHT = 1024;
    private static final int PARALLEL_WIDE_WIDTH = 1280;
    private static final int PARALLEL_WIDE_HEIGHT = 1024;
    private static final int CONCURRENT_ENCODE_THREADS = 4;
    private static final int CONCURRENT_ENCODES_PER_THREAD = 2;

    @Test
    void adler32CombineMatchesSinglePassAcrossPrimeBoundaries() {
        final Random rng = new Random(TEST_SEED);
        final int[] chunkSizes = {0, 1, 17, 65_520, 65_521, 65_522, 131_072};
        final ByteArrayOutputStream full = new ByteArrayOutputStream();
        long combined = 1L;

        for (final int size : chunkSizes) {
            final byte[] chunk = new byte[size];
            rng.nextBytes(chunk);
            full.write(chunk, 0, chunk.length);

            final Adler32 partAdler = new Adler32();
            partAdler.update(chunk);
            combined = FastPngEncoder.adler32Combine(combined, partAdler.getValue(), chunk.length);
        }

        final Adler32 expected = new Adler32();
        expected.update(full.toByteArray());
        assertEquals(expected.getValue(), combined);
    }

    @Test
    void crc32CombineMatchesSinglePassAcrossChunkBoundaries() {
        final Random rng = new Random(TEST_SEED + 4);
        final int[] chunkSizes = {0, 1, 5, 4096, 65_521, 65_536, 131_073};
        final ByteArrayOutputStream full = new ByteArrayOutputStream();
        long combined = 0L;

        for (final int size : chunkSizes) {
            final byte[] chunk = new byte[size];
            rng.nextBytes(chunk);
            full.write(chunk, 0, chunk.length);

            final CRC32 partCrc = new CRC32();
            partCrc.update(chunk);
            combined = FastPngEncoder.crc32Combine(combined, partCrc.getValue(), chunk.length);
        }

        final CRC32 expected = new CRC32();
        expected.update(full.toByteArray());
        assertEquals(expected.getValue(), combined, "Combined CRC-32 must match a single pass");
        assertEquals(combined, FastPngEncoder.crc32Combine(combined, 0L, EMPTY_CHUNK_BYTES));
    }

    @Test
    void exactSizeArgbEncodingKeepsPixelParityOnSequentialAndParallelPaths() throws IOException {
        final Random rng = new Random(TEST_SEED + 5);
        final int[][] layouts = {
            {SEQUENTIAL_WIDTH, SEQUENTIAL_HEIGHT},
            {PARALLEL_WIDTH, PARALLEL_HEIGHT},
            {PARALLEL_WIDE_WIDTH, PARALLEL_WIDE_HEIGHT}
        };

        for (final int[] layout : layouts) {
            final int width = layout[0];
            final int height = layout[1];
            final String label = width + "x" + height;
            final int[] expected = createPatternPixels(width, height, rng);
            final byte[] encoded = FastPngEncoder.encodeArgbToBytes(expected, width, height);

            assertChunkChecksumsMatchSinglePass(encoded);
            final BufferedImage decoded = ImageIO.read(new ByteArrayInputStream(encoded));
            assertNotNull(decoded);
            assertArrayEquals(
                    expected,
                    decoded.getRGB(0, 0, width, height, null, 0, width),
                    "Decoded pixel mismatch for " + label);
            assertArrayEquals(
                    encoded,
                    FastPngEncoder.encodeArgbToBytes(expected, width, height),
                    "Encoding must be byte-deterministic for " + label);
        }
    }

    @Test
    void concurrentEncodingCallsStayBitIdentical() throws Exception {
        final Random rng = new Random(TEST_SEED + 6);
        final int[] pixels = createPatternPixels(PARALLEL_WIDTH, PARALLEL_HEIGHT, rng);
        final byte[] reference = FastPngEncoder.encodeArgbToBytes(pixels, PARALLEL_WIDTH, PARALLEL_HEIGHT);
        final int tasks = CONCURRENT_ENCODE_THREADS * CONCURRENT_ENCODES_PER_THREAD;
        final ExecutorService pool = Executors.newFixedThreadPool(CONCURRENT_ENCODE_THREADS);

        try {
            final List<Future<byte[]>> futures = new ArrayList<>(tasks);
            for (int task = 0; task < tasks; task++) {
                futures.add(
                        pool.submit(() -> FastPngEncoder.encodeArgbToBytes(pixels, PARALLEL_WIDTH, PARALLEL_HEIGHT)));
            }
            for (final Future<byte[]> future : futures) {
                assertArrayEquals(reference, future.get(), "Concurrent encoding must stay bit-identical");
            }
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void parallelPngEncodingMatchesDecodedPixelsAcrossAllSupportedFormats() throws IOException {
        final Random rng = new Random(TEST_SEED + 1);
        final int[] argbSource = createPatternPixels(PARALLEL_ODD_WIDTH, PARALLEL_ODD_HEIGHT, rng);

        verifyEncodedImageMatchesPixels(
                createIntImage(PARALLEL_ODD_WIDTH, PARALLEL_ODD_HEIGHT, BufferedImage.TYPE_INT_ARGB, argbSource),
                argbSource);

        final int[] rgbSource = new int[argbSource.length];
        for (int i = 0; i < argbSource.length; i++) {
            rgbSource[i] = OPAQUE_ALPHA_MASK | (argbSource[i] & RGB_MASK);
        }
        verifyEncodedImageMatchesPixels(
                createIntImage(PARALLEL_ODD_WIDTH, PARALLEL_ODD_HEIGHT, BufferedImage.TYPE_INT_RGB, rgbSource),
                rgbSource);

        verifyEncodedImageMatchesPixels(
                createByteAbgrImage(PARALLEL_ODD_WIDTH, PARALLEL_ODD_HEIGHT, argbSource), argbSource);
        verifyEncodedImageMatchesPixels(
                createByteBgrImage(PARALLEL_ODD_WIDTH, PARALLEL_ODD_HEIGHT, rgbSource), rgbSource);

        final byte[] first = FastPngEncoder.encodeArgbToBytes(argbSource, PARALLEL_ODD_WIDTH, PARALLEL_ODD_HEIGHT);
        final byte[] second = FastPngEncoder.encodeArgbToBytes(argbSource, PARALLEL_ODD_WIDTH, PARALLEL_ODD_HEIGHT);
        assertArrayEquals(first, second, "Parallel PNG encoding must be byte-deterministic");
    }

    @Test
    void singleStripAndMultiStripParallelPathsMatchDecodedPixels() throws IOException {
        final Random rng = new Random(TEST_SEED + 2);
        final int[] expected = createPatternPixels(SMALL_WIDTH, SMALL_HEIGHT, rng);
        final int[] stripRowConfigs = {SMALL_HEIGHT, 17, 1};

        for (final int stripRows : stripRowConfigs) {
            final byte[] encoded =
                    FastPngEncoder.encodeArgbParallelWithStripRows(expected, SMALL_WIDTH, SMALL_HEIGHT, stripRows);
            final BufferedImage decoded = ImageIO.read(new ByteArrayInputStream(encoded));
            assertNotNull(decoded);
            final int[] actual = decoded.getRGB(0, 0, SMALL_WIDTH, SMALL_HEIGHT, null, 0, SMALL_WIDTH);
            assertArrayEquals(expected, actual, "Strip mismatch for stripRows=" + stripRows);
        }
    }

    @Test
    void parallelEdgeCleanPreservesSourceAndIsDeterministic() {
        final Random rng = new Random(TEST_SEED + 3);
        final int[] src = createPatternPixels(EDGE_CLEAN_WIDTH, EDGE_CLEAN_HEIGHT, rng);
        final int[] srcSnapshot = Arrays.copyOf(src, src.length);

        final int[] out1 = new int[src.length];
        final int[] out2 = new int[src.length];
        EdgeCleanFastOp.cleanPixels(src, EDGE_CLEAN_WIDTH, EDGE_CLEAN_HEIGHT, EDGE_CLEAN_RADIUS, false, out1);
        EdgeCleanFastOp.cleanPixels(src, EDGE_CLEAN_WIDTH, EDGE_CLEAN_HEIGHT, EDGE_CLEAN_RADIUS, false, out2);

        assertArrayEquals(srcSnapshot, src, "cleanPixels must not mutate its input buffer");
        assertArrayEquals(out1, out2, "Parallel edge cleaning must be deterministic");
    }

    @Test
    void parallelEncodesDoNotInitializeSequentialEncoderScratchOnCallerThread() throws Exception {
        final Random rng = new Random(TEST_SEED + 7);
        final int[] pixels = createPatternPixels(PARALLEL_WIDTH, PARALLEL_HEIGHT, rng);
        final BufferedImage image =
                createIntImage(PARALLEL_WIDTH, PARALLEL_HEIGHT, BufferedImage.TYPE_INT_ARGB, pixels);
        final int[] smallPixels = createPatternPixels(SMALL_WIDTH, SMALL_HEIGHT, rng);

        final ExecutorService callerPool = Executors.newSingleThreadExecutor();
        try {
            callerPool
                    .submit(() -> {
                        assertFalse(
                                FastPngEncoder.hasEncoderScratchOnCurrentThread(),
                                "Fresh caller thread must start without EncoderScratch");

                        final byte[] fromBytes =
                                FastPngEncoder.encodeArgbToBytes(pixels, PARALLEL_WIDTH, PARALLEL_HEIGHT);
                        assertFalse(
                                FastPngEncoder.hasEncoderScratchOnCurrentThread(),
                                "Parallel encodeArgbToBytes must not initialize EncoderScratch");

                        final ByteArrayOutputStream streamOut = new ByteArrayOutputStream();
                        assertTrue(FastPngEncoder.writeLosslessIfSupported(image, streamOut));
                        assertFalse(
                                FastPngEncoder.hasEncoderScratchOnCurrentThread(),
                                "Parallel writeLosslessIfSupported must not initialize EncoderScratch");
                        assertArrayEquals(
                                fromBytes,
                                streamOut.toByteArray(),
                                "Parallel byte and stream outputs must stay bit-identical");

                        final byte[] stripped = FastPngEncoder.encodeArgbParallelWithStripRows(
                                smallPixels, SMALL_WIDTH, SMALL_HEIGHT, 17);
                        assertNotNull(ImageIO.read(new ByteArrayInputStream(stripped)));
                        assertFalse(
                                FastPngEncoder.hasEncoderScratchOnCurrentThread(),
                                "encodeArgbParallelWithStripRows must not initialize EncoderScratch");

                        final OutputStream failingStream = new OutputStream() {
                            @Override
                            public void write(final int b) throws IOException {
                                throw new IOException("simulated parallel stream failure");
                            }

                            @Override
                            public void write(final byte[] b, final int off, final int len) throws IOException {
                                throw new IOException("simulated parallel stream failure");
                            }
                        };
                        assertThrows(
                                IOException.class, () -> FastPngEncoder.writeLosslessIfSupported(image, failingStream));
                        assertFalse(
                                FastPngEncoder.hasEncoderScratchOnCurrentThread(),
                                "Failed parallel write must not initialize EncoderScratch");
                        return null;
                    })
                    .get();
        } finally {
            callerPool.shutdownNow();
        }
    }

    @Test
    void compressStripTrimsOversizedRowBufferOnSuccessAndException() throws IOException {
        final int wideWidth = 20_000;
        final int height = 2;
        final Random rng = new Random(TEST_SEED + 8);
        final int[] pixels = createPatternPixels(wideWidth, height, rng);

        // stripRows == height forces single-strip inline compressStrip on the caller thread.
        final byte[] encoded = FastPngEncoder.encodeArgbParallelWithStripRows(pixels, wideWidth, height, height);
        assertEquals(
                0,
                FastPngEncoder.retainedRawRowBufferLengthOnCurrentThread(),
                "Oversized raw rowBuffer must shrink after compressStrip completes");

        final BufferedImage decoded = ImageIO.read(new ByteArrayInputStream(encoded));
        assertNotNull(decoded);
        assertArrayEquals(pixels, decoded.getRGB(0, 0, wideWidth, height, null, 0, wideWidth));

        // Truncated pixel array grows rowBuffer to 80,001 bytes on row 0, then throws on row 1.
        final int[] truncated = Arrays.copyOf(pixels, wideWidth);
        assertThrows(
                ArrayIndexOutOfBoundsException.class,
                () -> FastPngEncoder.encodeArgbParallelWithStripRows(truncated, wideWidth, height, height));
        assertEquals(
                0,
                FastPngEncoder.retainedRawRowBufferLengthOnCurrentThread(),
                "Exception inside compressStrip must still shrink oversized raw rowBuffer");

        assertArrayEquals(
                encoded,
                FastPngEncoder.encodeArgbParallelWithStripRows(pixels, wideWidth, height, height),
                "Follow-up parallel strip encode after exception must stay bit-identical");
    }

    @Test
    void parallelEncodesReuseBoundedRawDeflaterPoolUnderConcurrentCallers() throws Exception {
        final Random rng = new Random(TEST_SEED + 9);
        final int[] pixels = createPatternPixels(PARALLEL_WIDTH, PARALLEL_HEIGHT, rng);
        final byte[] reference = FastPngEncoder.encodeArgbToBytes(pixels, PARALLEL_WIDTH, PARALLEL_HEIGHT);

        assertTrue(FastPngEncoder.pooledRawDeflaterCount() >= 1, "Parallel encode must populate raw deflater pool");
        assertTrue(
                FastPngEncoder.pooledRawDeflaterCount() <= FastPngEncoder.DEFLATER_POOL_CAPACITY,
                "Raw deflater pool must not exceed capacity");

        final int callers = Math.max(12, FastPngEncoder.DEFLATER_POOL_CAPACITY * 2);
        final ExecutorService pool = Executors.newFixedThreadPool(callers);
        final CyclicBarrier startGate = new CyclicBarrier(callers);
        try {
            final List<Future<byte[]>> futures = new ArrayList<>(callers);
            for (int i = 0; i < callers; i++) {
                futures.add(pool.submit(() -> {
                    startGate.await();
                    return FastPngEncoder.encodeArgbToBytes(pixels, PARALLEL_WIDTH, PARALLEL_HEIGHT);
                }));
            }
            for (final Future<byte[]> future : futures) {
                assertArrayEquals(reference, future.get(), "Concurrent parallel encodes must stay bit-identical");
            }
        } finally {
            pool.shutdownNow();
        }

        final int pooledAfterBurst = FastPngEncoder.pooledRawDeflaterCount();
        assertTrue(pooledAfterBurst >= 1, "Raw deflater pool must retain reusable instances after burst");
        assertTrue(
                pooledAfterBurst <= FastPngEncoder.DEFLATER_POOL_CAPACITY,
                "Raw deflater pool must stay capped at DEFLATER_POOL_CAPACITY");
    }

    @Test
    void releaseRawDeflaterEndsExcessAndFailedResetInstances() {
        for (int i = 0; i < FastPngEncoder.DEFLATER_POOL_CAPACITY; i++) {
            FastPngEncoder.releaseRawDeflater(new Deflater(Deflater.BEST_SPEED, true));
        }
        assertEquals(FastPngEncoder.DEFLATER_POOL_CAPACITY, FastPngEncoder.pooledRawDeflaterCount());

        final AtomicInteger excessResets = new AtomicInteger();
        final AtomicInteger excessEnds = new AtomicInteger();
        final Deflater excess = new Deflater(Deflater.BEST_SPEED, true) {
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
        FastPngEncoder.releaseRawDeflater(excess);
        assertEquals(1, excessResets.get(), "Excess raw deflater must be reset before pool offer");
        assertEquals(1, excessEnds.get(), "Excess raw deflater must be ended when pool is full");
        assertEquals(FastPngEncoder.DEFLATER_POOL_CAPACITY, FastPngEncoder.pooledRawDeflaterCount());

        final AtomicInteger failedEnds = new AtomicInteger();
        final Deflater failingReset = new Deflater(Deflater.BEST_SPEED, true) {
            @Override
            public void reset() {
                throw new IllegalStateException("simulated raw reset failure");
            }

            @Override
            public void end() {
                failedEnds.incrementAndGet();
                super.end();
            }
        };
        assertThrows(IllegalStateException.class, () -> FastPngEncoder.releaseRawDeflater(failingReset));
        assertEquals(1, failedEnds.get(), "Raw deflater must be ended when reset() throws");
        assertEquals(FastPngEncoder.DEFLATER_POOL_CAPACITY, FastPngEncoder.pooledRawDeflaterCount());
    }

    @Test
    void sequentialLosslessEntryMatchesParallelAndSkipsStripLaneUnderConcurrency() throws Exception {
        final Random rng = new Random(TEST_SEED + 10);
        final int[] argbSource = createPatternPixels(PARALLEL_WIDTH, PARALLEL_HEIGHT, rng);
        final int[] rgbSource = new int[argbSource.length];
        for (int i = 0; i < argbSource.length; i++) {
            rgbSource[i] = OPAQUE_ALPHA_MASK | (argbSource[i] & RGB_MASK);
        }

        final BufferedImage argbImage =
                createIntImage(PARALLEL_WIDTH, PARALLEL_HEIGHT, BufferedImage.TYPE_INT_ARGB, argbSource);
        final BufferedImage rgbImage =
                createIntImage(PARALLEL_WIDTH, PARALLEL_HEIGHT, BufferedImage.TYPE_INT_RGB, rgbSource);
        final BufferedImage abgrImage = createByteAbgrImage(PARALLEL_WIDTH, PARALLEL_HEIGHT, argbSource);
        final BufferedImage bgrImage = createByteBgrImage(PARALLEL_WIDTH, PARALLEL_HEIGHT, rgbSource);
        final List<BufferedImage> images = List.of(argbImage, rgbImage, abgrImage, bgrImage);
        final List<int[]> expectedPixels = List.of(argbSource, rgbSource, argbSource, rgbSource);

        final long stripTasksBeforeSequential = FastPngEncoder.stripLaneTaskCount();
        final ExecutorService pool = Executors.newFixedThreadPool(images.size());
        final CyclicBarrier startGate = new CyclicBarrier(images.size());
        try {
            final List<Future<byte[]>> futures = new ArrayList<>(images.size());
            for (final BufferedImage image : images) {
                futures.add(pool.submit(() -> {
                    startGate.await();
                    return FastPngEncoder.encodeLosslessSequentialIfSupported(image);
                }));
            }
            for (int i = 0; i < images.size(); i++) {
                final byte[] sequentialPng = futures.get(i).get();
                assertNotNull(sequentialPng, "Sequential lossless entry must encode image index " + i);
                assertChunkChecksumsMatchSinglePass(sequentialPng);
                final BufferedImage decodedSequential = ImageIO.read(new ByteArrayInputStream(sequentialPng));
                assertNotNull(decodedSequential);
                assertArrayEquals(
                        expectedPixels.get(i),
                        decodedSequential.getRGB(0, 0, PARALLEL_WIDTH, PARALLEL_HEIGHT, null, 0, PARALLEL_WIDTH),
                        "Sequential decoded pixels must match source for index " + i);
            }
        } finally {
            pool.shutdownNow();
        }
        assertEquals(
                stripTasksBeforeSequential,
                FastPngEncoder.stripLaneTaskCount(),
                "Concurrent sequential lossless encodes must not submit tasks to STRIP_LANE");

        final byte[] parallelPng = FastPngEncoder.encodeLosslessIfSupported(argbImage);
        assertNotNull(parallelPng);
        final BufferedImage decodedParallel = ImageIO.read(new ByteArrayInputStream(parallelPng));
        assertNotNull(decodedParallel);
        assertArrayEquals(
                argbSource,
                decodedParallel.getRGB(0, 0, PARALLEL_WIDTH, PARALLEL_HEIGHT, null, 0, PARALLEL_WIDTH),
                "Single-image encodeLosslessIfSupported must preserve exact pixel parity");
        if (Runtime.getRuntime().availableProcessors() > 1) {
            assertTrue(
                    FastPngEncoder.stripLaneTaskCount() > stripTasksBeforeSequential,
                    "Single-image encodeLosslessIfSupported must still use STRIP_LANE");
        }
    }

    @Test
    void interruptibleParallelEntryUsesStripLaneMatchesOutputAndAbortsOnInterrupt() throws Exception {
        final Random rng = new Random(TEST_SEED + 15);
        final int[] pixels = createPatternPixels(PARALLEL_WIDTH, PARALLEL_HEIGHT, rng);
        final BufferedImage image =
                createIntImage(PARALLEL_WIDTH, PARALLEL_HEIGHT, BufferedImage.TYPE_INT_ARGB, pixels);

        final long stripTasksBefore = FastPngEncoder.stripLaneTaskCount();
        final byte[] encoded = FastPngEncoder.encodeLosslessInterruptibleIfSupported(image);
        assertNotNull(encoded, "Interruptible parallel entry must encode supported ARGB image");
        assertChunkChecksumsMatchSinglePass(encoded);
        final BufferedImage decoded = ImageIO.read(new ByteArrayInputStream(encoded));
        assertNotNull(decoded);
        assertArrayEquals(
                pixels,
                decoded.getRGB(0, 0, PARALLEL_WIDTH, PARALLEL_HEIGHT, null, 0, PARALLEL_WIDTH),
                "Interruptible parallel decoded pixels must match source");
        if (Runtime.getRuntime().availableProcessors() > 1) {
            assertTrue(
                    FastPngEncoder.stripLaneTaskCount() > stripTasksBefore,
                    "Interruptible parallel entry must dispatch strips to STRIP_LANE");
        }

        final ExecutorService workerPool = Executors.newSingleThreadExecutor();
        try {
            workerPool
                    .submit(() -> {
                        Thread.currentThread().interrupt();
                        final byte[] aborted = FastPngEncoder.encodeLosslessInterruptibleIfSupported(image);
                        assertNull(aborted, "Interrupted parallel encode must abort and return null");
                        assertTrue(
                                Thread.currentThread().isInterrupted(),
                                "Cooperative interrupt check must preserve thread interrupt flag");

                        assertTrue(Thread.interrupted());
                        final byte[] recovered = FastPngEncoder.encodeLosslessInterruptibleIfSupported(image);
                        assertNotNull(recovered);
                        final BufferedImage recoveredDecoded = ImageIO.read(new ByteArrayInputStream(recovered));
                        assertNotNull(recoveredDecoded);
                        assertArrayEquals(
                                pixels,
                                recoveredDecoded.getRGB(
                                        0, 0, PARALLEL_WIDTH, PARALLEL_HEIGHT, null, 0, PARALLEL_WIDTH));
                        return null;
                    })
                    .get();
        } finally {
            workerPool.shutdownNow();
        }
    }

    @Test
    void interruptibleParallelStripEncodeCancelsInFlightStripsWhenCallerInterrupted() throws Exception {
        final CountDownLatch firstStripStarted = new CountDownLatch(1);
        final CountDownLatch releaseStrips = new CountDownLatch(1);
        final CountDownLatch stripInterrupted = new CountDownLatch(1);
        final AtomicReference<byte[]> result = new AtomicReference<>(new byte[] {1});
        final AtomicBoolean callerInterruptRestored = new AtomicBoolean();
        final AtomicReference<Throwable> callerFailure = new AtomicReference<>();

        final Thread caller = new Thread(
                () -> {
                    try {
                        result.set(FastPngEncoder.encodeParallelForTest(
                                PARALLEL_WIDTH,
                                PARALLEL_HEIGHT,
                                (y, row) -> {
                                    firstStripStarted.countDown();
                                    try {
                                        releaseStrips.await(10, TimeUnit.SECONDS);
                                    } catch (final InterruptedException interrupted) {
                                        stripInterrupted.countDown();
                                        Thread.currentThread().interrupt();
                                    }
                                },
                                128,
                                true));
                        callerInterruptRestored.set(Thread.currentThread().isInterrupted());
                    } catch (final Throwable failure) {
                        callerFailure.set(failure);
                    }
                },
                "test-fastpng-parallel-interrupt-caller");
        try {
            caller.start();
            assertTrue(firstStripStarted.await(10, TimeUnit.SECONDS), "At least one strip worker must start");
            caller.interrupt();
            caller.join(10_000L);
            assertFalse(caller.isAlive(), "Caller thread should abort promptly after interrupt");
            assertNull(callerFailure.get(), "Interrupted parallel strip encode must not throw");
            assertNull(result.get(), "Interrupted parallel strip encode must return null");
            assertTrue(callerInterruptRestored.get(), "Caller interrupt flag must be restored");
            assertTrue(
                    stripInterrupted.await(10, TimeUnit.SECONDS),
                    "In-flight strip worker must be interrupted on caller interrupt");
        } finally {
            releaseStrips.countDown();
        }
    }

    @Test
    void sequentialLosslessEntryAbortsWhenInterruptedAndReleasesDeflaterAndScratch() throws Exception {
        final Random rng = new Random(TEST_SEED + 11);
        final int[] pixels = createPatternPixels(PARALLEL_WIDTH, PARALLEL_HEIGHT, rng);
        final BufferedImage image =
                createIntImage(PARALLEL_WIDTH, PARALLEL_HEIGHT, BufferedImage.TYPE_INT_ARGB, pixels);

        final ExecutorService workerPool = Executors.newSingleThreadExecutor();
        try {
            workerPool
                    .submit(() -> {
                        Thread.currentThread().interrupt();
                        final byte[] aborted = FastPngEncoder.encodeLosslessSequentialIfSupported(image);
                        assertNull(aborted, "Interrupted sequential encode must abort and return null");
                        assertTrue(
                                Thread.currentThread().isInterrupted(),
                                "Cooperative interrupt check must preserve thread interrupt flag");
                        assertTrue(
                                FastPngEncoder.pooledZlibDeflaterCount() >= 1,
                                "Aborted sequential encode must still return Zlib Deflater to pool");
                        assertTrue(
                                FastPngEncoder.retainedEncoderRowBufferLengthOnCurrentThread()
                                        <= FastPngEncoder.MAX_RETAINED_ROW_BUFFER_BYTES,
                                "Aborted sequential encode must still trim scratch row buffer");

                        // Clear interrupt flag and verify the same worker can encode cleanly afterwards.
                        assertTrue(Thread.interrupted());
                        final byte[] recovered = FastPngEncoder.encodeLosslessSequentialIfSupported(image);
                        assertNotNull(recovered);
                        final BufferedImage decoded = ImageIO.read(new ByteArrayInputStream(recovered));
                        assertNotNull(decoded);
                        assertArrayEquals(
                                pixels, decoded.getRGB(0, 0, PARALLEL_WIDTH, PARALLEL_HEIGHT, null, 0, PARALLEL_WIDTH));
                        return null;
                    })
                    .get();
        } finally {
            workerPool.shutdownNow();
        }
    }

    @Test
    void argbSequentialModeSkipsStripLaneMatchesParallelAndHonorsInterrupt() throws Exception {
        final Random rng = new Random(TEST_SEED + 12);
        final int[] pixels = createPatternPixels(PARALLEL_WIDTH, PARALLEL_HEIGHT, rng);
        final long stripTasksBefore = FastPngEncoder.stripLaneTaskCount();

        final ExecutorService pool = Executors.newFixedThreadPool(CONCURRENT_ENCODE_THREADS);
        final CyclicBarrier startGate = new CyclicBarrier(CONCURRENT_ENCODE_THREADS);
        try {
            final List<Future<byte[]>> futures = new ArrayList<>(CONCURRENT_ENCODE_THREADS);
            for (int i = 0; i < CONCURRENT_ENCODE_THREADS; i++) {
                futures.add(pool.submit(() -> {
                    startGate.await();
                    return FastPngEncoder.encodeArgbToBytes(pixels, PARALLEL_WIDTH, PARALLEL_HEIGHT, false, true);
                }));
            }
            for (final Future<byte[]> future : futures) {
                final byte[] png = future.get();
                assertNotNull(png);
                assertChunkChecksumsMatchSinglePass(png);
                final BufferedImage decoded = ImageIO.read(new ByteArrayInputStream(png));
                assertNotNull(decoded);
                assertArrayEquals(
                        pixels, decoded.getRGB(0, 0, PARALLEL_WIDTH, PARALLEL_HEIGHT, null, 0, PARALLEL_WIDTH));
            }
        } finally {
            pool.shutdownNow();
        }
        assertEquals(
                stripTasksBefore,
                FastPngEncoder.stripLaneTaskCount(),
                "encodeArgbToBytes with allowParallelStrips=false must not submit tasks to STRIP_LANE");

        final byte[] parallelPng =
                FastPngEncoder.encodeArgbToBytes(pixels, PARALLEL_WIDTH, PARALLEL_HEIGHT, true, true);
        assertNotNull(parallelPng);
        final BufferedImage decodedParallel = ImageIO.read(new ByteArrayInputStream(parallelPng));
        assertNotNull(decodedParallel);
        assertArrayEquals(
                pixels, decodedParallel.getRGB(0, 0, PARALLEL_WIDTH, PARALLEL_HEIGHT, null, 0, PARALLEL_WIDTH));
        if (Runtime.getRuntime().availableProcessors() > 1) {
            assertTrue(
                    FastPngEncoder.stripLaneTaskCount() > stripTasksBefore,
                    "encodeArgbToBytes with allowParallelStrips=true must use STRIP_LANE");
        }

        final ExecutorService workerPool = Executors.newSingleThreadExecutor();
        try {
            workerPool
                    .submit(() -> {
                        Thread.currentThread().interrupt();
                        final byte[] aborted =
                                FastPngEncoder.encodeArgbToBytes(pixels, PARALLEL_WIDTH, PARALLEL_HEIGHT, false, true);
                        assertNull(aborted, "Interrupted sequential ARGB encode must abort and return null");
                        assertTrue(
                                Thread.currentThread().isInterrupted(),
                                "Cooperative interrupt check must preserve thread interrupt flag");
                        assertTrue(
                                FastPngEncoder.pooledZlibDeflaterCount() >= 1,
                                "Aborted sequential ARGB encode must return Zlib Deflater to pool");
                        assertTrue(Thread.interrupted());
                        final byte[] recovered =
                                FastPngEncoder.encodeArgbToBytes(pixels, PARALLEL_WIDTH, PARALLEL_HEIGHT, false, true);
                        assertNotNull(recovered);
                        final BufferedImage decoded = ImageIO.read(new ByteArrayInputStream(recovered));
                        assertNotNull(decoded);
                        assertArrayEquals(
                                pixels, decoded.getRGB(0, 0, PARALLEL_WIDTH, PARALLEL_HEIGHT, null, 0, PARALLEL_WIDTH));
                        return null;
                    })
                    .get();
        } finally {
            workerPool.shutdownNow();
        }
    }

    @Test
    void compressStripExitsEarlyWhenCancelledAndReleasesRawDeflater() throws Exception {
        final int width = 256;
        final int height = 1024;
        final int stripRows = 512;
        final CountDownLatch enteredStrip = new CountDownLatch(1);
        final CountDownLatch allowResume = new CountDownLatch(1);
        final AtomicInteger rowsEncoded = new AtomicInteger();

        final ExecutorService callerPool = Executors.newSingleThreadExecutor();
        try {
            final Future<byte[]> future = callerPool.submit(() -> FastPngEncoder.encodeParallelForTest(
                    width,
                    height,
                    (y, row) -> {
                        rowsEncoded.incrementAndGet();
                        if (y == 0) {
                            enteredStrip.countDown();
                            try {
                                allowResume.await(10L, TimeUnit.SECONDS);
                            } catch (InterruptedException interrupted) {
                                Thread.currentThread().interrupt();
                            }
                        }
                        Arrays.fill(row, (byte) (y & BYTE_MASK));
                    },
                    stripRows,
                    true));

            assertTrue(enteredStrip.await(10L, TimeUnit.SECONDS), "Strip worker never entered scanline loop");
            assertTrue(future.cancel(true), "Cancelling in-flight parallel strip encode must succeed");
            callerPool.shutdown();
            assertTrue(callerPool.awaitTermination(10L, TimeUnit.SECONDS), "Cancelled caller must terminate promptly");
            assertTrue(
                    rowsEncoded.get() < height,
                    "Cancelled strip compression must stop at row checkpoint instead of encoding all rows; encoded="
                            + rowsEncoded.get());
        } finally {
            allowResume.countDown();
            callerPool.shutdownNow();
        }

        // Verify raw deflater pool stays healthy and subsequent parallel encode produces exact pixels.
        final Random rng = new Random(TEST_SEED + 13);
        final int[] pixels = createPatternPixels(PARALLEL_WIDTH, PARALLEL_HEIGHT, rng);
        final byte[] recovered = FastPngEncoder.encodeArgbToBytes(pixels, PARALLEL_WIDTH, PARALLEL_HEIGHT, true, true);
        assertNotNull(recovered);
        assertTrue(
                FastPngEncoder.pooledRawDeflaterCount() <= FastPngEncoder.DEFLATER_POOL_CAPACITY,
                "Raw deflater pool must remain bounded after cancellation");
        final BufferedImage decoded = ImageIO.read(new ByteArrayInputStream(recovered));
        assertNotNull(decoded);
        assertArrayEquals(pixels, decoded.getRGB(0, 0, PARALLEL_WIDTH, PARALLEL_HEIGHT, null, 0, PARALLEL_WIDTH));
    }

    /**
     * Verifies every chunk checksum against a single-pass CRC-32 over the encoded bytes.
     *
     * <p>The walk also proves the payload was allocated at its exact final size: the last chunk
     * must end precisely at the end of the array.</p>
     */
    private static void assertChunkChecksumsMatchSinglePass(final byte[] png) {
        final CRC32 crc = new CRC32();
        int offset = PNG_SIGNATURE_BYTES;
        boolean sawIdat = false;

        while (offset < png.length) {
            final int length = readIntBe(png, offset);
            final int typeOffset = offset + INTEGER_BYTES;
            final String type = new String(png, typeOffset, INTEGER_BYTES, StandardCharsets.US_ASCII);
            crc.reset();
            crc.update(png, typeOffset, INTEGER_BYTES + length);
            assertEquals(
                    (int) crc.getValue(),
                    readIntBe(png, typeOffset + INTEGER_BYTES + length),
                    "Chunk checksum must match a single-pass CRC-32 for " + type);
            sawIdat |= IDAT_CHUNK_TYPE.equals(type);
            offset = typeOffset + INTEGER_BYTES + length + INTEGER_BYTES;
        }

        assertTrue(sawIdat, "Encoded PNG must carry an IDAT chunk");
        assertEquals(png.length, offset, "Encoded PNG must end exactly at the last chunk boundary");
    }

    private static int readIntBe(final byte[] source, final int offset) {
        return ((source[offset] & BYTE_MASK) << SHIFT_ALPHA)
                | ((source[offset + 1] & BYTE_MASK) << SHIFT_RED)
                | ((source[offset + 2] & BYTE_MASK) << SHIFT_GREEN)
                | (source[offset + 3] & BYTE_MASK);
    }

    private static void verifyEncodedImageMatchesPixels(final BufferedImage image, final int[] expected)
            throws IOException {
        final ByteArrayOutputStream out = new ByteArrayOutputStream();
        assertTrue(FastPngEncoder.writeLosslessIfSupported(image, out));
        final BufferedImage decoded = ImageIO.read(new ByteArrayInputStream(out.toByteArray()));
        assertNotNull(decoded);
        final int[] actual = decoded.getRGB(0, 0, image.getWidth(), image.getHeight(), null, 0, image.getWidth());
        assertArrayEquals(expected, actual, "Decoded pixel mismatch for type=" + image.getType());
    }

    private static int[] createPatternPixels(final int width, final int height, final Random rng) {
        final int[] pixels = new int[width * height];
        for (int y = 0; y < height; y++) {
            final int rowBase = y * width;
            for (int x = 0; x < width; x++) {
                final int roll = (x + y) % 9;
                if (roll == 0) {
                    pixels[rowBase + x] = rng.nextInt() & RGB_MASK;
                } else if (roll < 3) {
                    final int alpha = 1 + rng.nextInt(254);
                    pixels[rowBase + x] = (alpha << SHIFT_ALPHA) | (rng.nextInt() & RGB_MASK);
                } else {
                    pixels[rowBase + x] = OPAQUE_ALPHA_MASK | (rng.nextInt() & RGB_MASK);
                }
            }
        }
        return pixels;
    }

    private static BufferedImage createIntImage(
            final int width, final int height, final int type, final int[] sourcePixels) {
        final BufferedImage image = new BufferedImage(width, height, type);
        final int[] dst = ((DataBufferInt) image.getRaster().getDataBuffer()).getData();
        System.arraycopy(sourcePixels, 0, dst, 0, sourcePixels.length);
        return image;
    }

    private static BufferedImage createByteAbgrImage(final int width, final int height, final int[] argbSource) {
        final BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_4BYTE_ABGR);
        final byte[] dst = ((DataBufferByte) image.getRaster().getDataBuffer()).getData();
        for (int i = 0; i < argbSource.length; i++) {
            final int px = argbSource[i];
            final int pos = i * BYTES_PER_ABGR;
            dst[pos] = (byte) ((px >>> SHIFT_ALPHA) & BYTE_MASK);
            dst[pos + 1] = (byte) (px & BYTE_MASK);
            dst[pos + 2] = (byte) ((px >>> SHIFT_GREEN) & BYTE_MASK);
            dst[pos + 3] = (byte) ((px >>> SHIFT_RED) & BYTE_MASK);
        }
        return image;
    }

    private static BufferedImage createByteBgrImage(final int width, final int height, final int[] rgbSource) {
        final BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_3BYTE_BGR);
        final byte[] dst = ((DataBufferByte) image.getRaster().getDataBuffer()).getData();
        for (int i = 0; i < rgbSource.length; i++) {
            final int px = rgbSource[i];
            final int pos = i * BYTES_PER_BGR;
            dst[pos] = (byte) (px & BYTE_MASK);
            dst[pos + 1] = (byte) ((px >>> SHIFT_GREEN) & BYTE_MASK);
            dst[pos + 2] = (byte) ((px >>> SHIFT_RED) & BYTE_MASK);
        }
        return image;
    }
}
