package dev.turboism.adapter.cubism.optimization;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.optimization.export.EdgeExtendFastOp;
import dev.turboism.mapping.verification.ReviewedCubismArtifactTest;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import java.io.IOException;
import java.io.InputStream;
import java.lang.management.ManagementFactory;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Random;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ForkJoinPool;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import kotlin.Unit;
import kotlin.jvm.functions.Function2;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

/**
 * Verifies exact pixel-for-pixel parity between unpatched host image kernels and fast export ops.
 */
@ReviewedCubismArtifactTest
final class EdgeAndDownscaleParityTest {

    private static final String REFERENCE_VERSION = "5.3.03";
    private static final String JAR_NAME = "Live2D_Cubism.jar";
    private static final String CLASS_SUFFIX = ".class";
    private static final String EDGE_EXTEND_HOST = "com.live2d.util.d.a";
    private static final String EDGE_CLEAN_HOST = "jp.noids.graphics.h";
    private static final String DOWNSCALE_HOST = "com.live2d.util.f.g";
    private static final String INSTANCE_FIELD = "a";
    private static final String HOST_METHOD_NAME = "a";
    private static final long TEST_SEED = 20261121L;
    private static final int ZERO = 0;
    private static final int ATLAS_ISLAND_COUNT = 7;
    private static final int ATLAS_MIN_RADIUS = 10;
    private static final int ATLAS_RADIUS_SPAN = 28;
    private static final int ATLAS_FRINGE_PIXELS = 2;
    private static final double ATLAS_FRINGE_START = 0.9;
    private static final double ATLAS_ISLAND_RADIUS_SQUARED = 1.0;
    private static final int ATLAS_OPAQUE_ALPHA = 255;
    private static final int ATLAS_MAX_FRINGE_ALPHA = 254;
    private static final int ATLAS_MIN_FRINGE_ALPHA = 1;
    private static final int ATLAS_COLOR_BOUND = 0x1000000;
    private static final int ALPHA_SHIFT = 24;
    private static final int WARMUP_SIZE = 64;
    private static final int MAX_CACHED_STRIP_HEIGHT = 256;

    @Test
    void edgeExtendMatchesHostPixelForPixel() throws Exception {
        final Path hostJar = resolveReferenceJar();
        Assumptions.assumeTrue(Files.isRegularFile(hostJar), "Reference host JAR absent: " + hostJar);

        try (HostJarClassLoader loader = new HostJarClassLoader(hostJar)) {
            final Class<?> hostClass = Class.forName(EDGE_EXTEND_HOST, true, loader);
            final Field instanceField = hostClass.getField(INSTANCE_FIELD);
            final Object instance = instanceField.get(null);
            final Method hostExtend =
                    hostClass.getMethod(HOST_METHOD_NAME, BufferedImage.class, int.class, Function2.class);
            final Function2<Integer, String, Unit> noopProgress = (step, label) -> Unit.INSTANCE;

            final int[][] sizes = {{37, 29}, {64, 64}, {128, 96}};
            final int[] thresholds = {0, 1, 128, 255};
            final Random random = new Random(TEST_SEED);
            for (final int[] size : sizes) {
                for (final int threshold : thresholds) {
                    final BufferedImage source = createRandomArgbImage(size[0], size[1], random);
                    final BufferedImage hostImage = copyArgb(source);
                    final BufferedImage fastImage = copyArgb(source);

                    hostExtend.invoke(instance, hostImage, threshold, noopProgress);
                    final boolean handled = EdgeExtendFastOp.tryExtendEdgeColor(fastImage, threshold, noopProgress);
                    assertTrue(handled, "Expected fast edge extend to handle TYPE_INT_ARGB");
                    assertArrayEquals(
                            pixelsOf(hostImage),
                            pixelsOf(fastImage),
                            "Pixel mismatch at " + size[0] + "x" + size[1] + " threshold=" + threshold);
                }
            }
        }
    }

    @Test
    void edgeCleanMatchesHostPixelForPixelIncludingNonSquareAndGreyFill() throws Exception {
        final Path hostJar = resolveReferenceJar();
        Assumptions.assumeTrue(Files.isRegularFile(hostJar), "Reference host JAR absent: " + hostJar);

        try (HostJarClassLoader loader = new HostJarClassLoader(hostJar)) {
            final Class<?> hostClass = Class.forName(EDGE_CLEAN_HOST, true, loader);
            final Method hostClean =
                    hostClass.getMethod(HOST_METHOD_NAME, BufferedImage.class, int.class, boolean.class);

            final int[][] sizes = {{53, 31}, {31, 53}, {64, 64}, {129, 97}};
            final int[] radii = {1, 3, 5};
            final boolean[] greyFills = {false, true};
            final Random random = new Random(TEST_SEED + 1);
            for (final int[] size : sizes) {
                final BufferedImage base = createStructuredEdgeImage(size[0], size[1], random);
                for (final int radius : radii) {
                    for (final boolean greyFill : greyFills) {
                        final BufferedImage hostInput = copyArgb(base);
                        final BufferedImage fastInput = copyArgb(base);

                        final BufferedImage hostOut =
                                (BufferedImage) hostClean.invoke(null, hostInput, radius, greyFill);
                        final BufferedImage fastOut = EdgeCleanFastOp.fastCleanEdges(fastInput, radius, greyFill);

                        assertEquals(hostOut.getWidth(), fastOut.getWidth());
                        assertEquals(hostOut.getHeight(), fastOut.getHeight());
                        assertArrayEquals(
                                pixelsOf(hostOut),
                                pixelsOf(fastOut),
                                "EdgeClean mismatch at "
                                        + size[0]
                                        + "x"
                                        + size[1]
                                        + " r="
                                        + radius
                                        + " greyFill="
                                        + greyFill);
                    }
                }
            }
        }
    }

    @Test
    void edgeCleanMatchesHostOnSparseAtlasFringes() throws Exception {
        final Path hostJar = resolveReferenceJar();
        Assumptions.assumeTrue(Files.isRegularFile(hostJar), "Reference host JAR absent: " + hostJar);

        try (HostJarClassLoader loader = new HostJarClassLoader(hostJar)) {
            final Class<?> hostClass = Class.forName(EDGE_CLEAN_HOST, true, loader);
            final Method hostClean =
                    hostClass.getMethod(HOST_METHOD_NAME, BufferedImage.class, int.class, boolean.class);

            final int[][] sizes = {{240, 180}, {181, 241}, {150, 150}};
            final int[] radii = {1, 3};
            final boolean[] greyFills = {false, true};
            final Random random = new Random(TEST_SEED + 3);
            final BufferedImage warmupPage = createStructuredEdgeImage(WARMUP_SIZE, WARMUP_SIZE, random);
            for (final int[] size : sizes) {
                final BufferedImage base = createSparseAtlasImage(size[0], size[1], random);
                for (final int radius : radii) {
                    for (final boolean greyFill : greyFills) {
                        // The stock median keeps a rolling nine-slot buffer that survives a call, so both
                        // engines enter the page from the state of the same warm-up page.
                        hostClean.invoke(null, copyArgb(warmupPage), radius, greyFill);
                        EdgeCleanFastOp.fastCleanEdges(copyArgb(warmupPage), radius, greyFill);

                        final BufferedImage hostOut =
                                (BufferedImage) hostClean.invoke(null, copyArgb(base), radius, greyFill);
                        final BufferedImage fastOut = EdgeCleanFastOp.fastCleanEdges(copyArgb(base), radius, greyFill);

                        assertArrayEquals(
                                pixelsOf(hostOut),
                                pixelsOf(fastOut),
                                "Sparse atlas mismatch at "
                                        + size[0]
                                        + "x"
                                        + size[1]
                                        + " r="
                                        + radius
                                        + " greyFill="
                                        + greyFill);
                    }
                }
            }
        }
    }

    @Test
    void downscaleMatchesHostPixelForPixel() throws Exception {
        final Path hostJar = resolveReferenceJar();
        Assumptions.assumeTrue(Files.isRegularFile(hostJar), "Reference host JAR absent: " + hostJar);

        try (HostJarClassLoader loader = new HostJarClassLoader(hostJar)) {
            final Class<?> hostClass = Class.forName(DOWNSCALE_HOST, true, loader);
            final Field instanceField = hostClass.getField(INSTANCE_FIELD);
            final Object instance = instanceField.get(null);
            final Method hostDownscale = hostClass.getMethod(
                    HOST_METHOD_NAME,
                    int.class,
                    int[].class,
                    int.class,
                    int.class,
                    int[].class,
                    int.class,
                    int.class,
                    int.class);

            final int[] scales = {1, 2, 4, 8};
            final int[][] srcSizes = {{64, 64}, {33, 25}, {128, 96}};
            final int[] paddings = {0, 1};
            final Random random = new Random(TEST_SEED + 2);
            for (final int[] srcSize : srcSizes) {
                final int srcW = srcSize[0];
                final int srcH = srcSize[1];
                final int[] src = new int[srcW * srcH];
                for (int i = ZERO; i < src.length; i++) {
                    src[i] = random.nextInt();
                }
                for (final int scale : scales) {
                    final int dstW = (srcW / scale) + (srcW % scale != ZERO ? 1 : ZERO);
                    final int dstH = (srcH / scale) + (srcH % scale != ZERO ? 1 : ZERO);
                    for (final int padding : paddings) {
                        final int paddedW = dstW + padding * 2;
                        final int paddedH = dstH + padding * 2;
                        final int[] hostDst = new int[paddedW * paddedH];
                        final int[] fastDst = new int[paddedW * paddedH];
                        hostDownscale.invoke(instance, scale, src, srcW, srcH, hostDst, dstW, dstH, padding);
                        DownscaleFastOp.downscaleBox(scale, src, srcW, srcH, fastDst, dstW, dstH, padding);
                        assertArrayEquals(
                                hostDst,
                                fastDst,
                                "Downscale mismatch src="
                                        + srcW
                                        + "x"
                                        + srcH
                                        + " scale="
                                        + scale
                                        + " padding="
                                        + padding);
                    }
                }
            }
        }
    }

    @Test
    void fastOpsSequentialModeMatchesParallelBitForBitAndSkipsForkJoinFanOut() throws Exception {
        final Random random = new Random(TEST_SEED + 10);

        // 1. DownscaleFastOp (above PARALLEL_PIXEL_THRESHOLD = 262_144, dstHeight >= 64)
        final int dsSrcW = 1024;
        final int dsSrcH = 512;
        final int dsScale = 2;
        final int dsDstW = dsSrcW / dsScale;
        final int dsDstH = dsSrcH / dsScale;
        final int[] dsSrc = new int[dsSrcW * dsSrcH];
        for (int i = 0; i < dsSrc.length; i++) {
            dsSrc[i] = random.nextInt();
        }
        final int[] dsParallel = new int[dsDstW * dsDstH];
        final int[] dsSequential = new int[dsDstW * dsDstH];
        DownscaleFastOp.downscaleBox(dsScale, dsSrc, dsSrcW, dsSrcH, dsParallel, dsDstW, dsDstH, 0, true, false);

        // 2. EdgeExtendFastOp (width > COL_STRIP_WIDTH = 512 and pixels >= PARALLEL_PIXEL_THRESHOLD = 65_536)
        final BufferedImage extendBase = createRandomArgbImage(1024, 128, random);
        final BufferedImage extendParallel = copyArgb(extendBase);
        final BufferedImage extendSequential = copyArgb(extendBase);
        assertTrue(EdgeExtendFastOp.tryExtendEdgeColor(extendParallel, 8, null, true, false));

        // 3. EdgeCleanFastOp (pixels >= PARALLEL_PIXEL_THRESHOLD = 65_536, both white and grey fill)
        final BufferedImage cleanBase = createSparseAtlasImage(320, 260, random);
        final int[] cleanSrc = pixelsOf(cleanBase);
        final int[] cleanWhiteParallel = new int[cleanSrc.length];
        final int[] cleanWhiteSequential = new int[cleanSrc.length];
        final int[] cleanGreyParallel = new int[cleanSrc.length];
        final int[] cleanGreySequential = new int[cleanSrc.length];
        EdgeCleanFastOp.cleanPixels(cleanSrc, 320, 260, 3, false, cleanWhiteParallel, true, false);
        EdgeCleanFastOp.cleanPixels(cleanSrc, 320, 260, 3, true, cleanGreyParallel, true, false);

        // Execute all three ops with allowParallel=false inside an isolated ForkJoinPool.
        // If any op invoked IntStream.parallel(), ForkJoinPool would fork subtasks and spawn > 1 worker.
        final AtomicInteger createdWorkers = new AtomicInteger();
        final ForkJoinPool.ForkJoinWorkerThreadFactory countingFactory = pool -> {
            createdWorkers.incrementAndGet();
            return ForkJoinPool.defaultForkJoinWorkerThreadFactory.newThread(pool);
        };
        final ForkJoinPool isolatedPool = new ForkJoinPool(4, countingFactory, null, false);
        try {
            isolatedPool
                    .submit(() -> {
                        final long stealsBefore = isolatedPool.getStealCount();
                        DownscaleFastOp.downscaleBox(
                                dsScale, dsSrc, dsSrcW, dsSrcH, dsSequential, dsDstW, dsDstH, 0, false, true);
                        assertTrue(EdgeExtendFastOp.tryExtendEdgeColor(extendSequential, 8, null, false, true));
                        EdgeCleanFastOp.cleanPixels(cleanSrc, 320, 260, 3, false, cleanWhiteSequential, false, true);
                        EdgeCleanFastOp.cleanPixels(cleanSrc, 320, 260, 3, true, cleanGreySequential, false, true);
                        assertEquals(
                                stealsBefore,
                                isolatedPool.getStealCount(),
                                "allowParallel=false ops must not trigger additional work stealing");
                    })
                    .get();
            assertEquals(
                    1,
                    createdWorkers.get(),
                    "allowParallel=false ops must not fork parallel subtasks onto ForkJoinPool");
        } finally {
            isolatedPool.shutdownNow();
        }

        assertArrayEquals(dsParallel, dsSequential, "Downscale sequential output must match parallel bit-for-bit");
        assertArrayEquals(
                pixelsOf(extendParallel),
                pixelsOf(extendSequential),
                "EdgeExtend sequential output must match parallel bit-for-bit");
        assertArrayEquals(
                cleanWhiteParallel,
                cleanWhiteSequential,
                "EdgeClean white-fill sequential output must match parallel bit-for-bit");
        assertArrayEquals(
                cleanGreyParallel,
                cleanGreySequential,
                "EdgeClean grey-fill sequential output must match parallel bit-for-bit");
    }

    @Test
    void fastOpsAbortCooperativelyWhenThreadIsInterrupted() throws Exception {
        final Random random = new Random(TEST_SEED + 11);
        final int[] dsSrc = new int[512 * 512];
        Arrays.fill(dsSrc, 0xFF112233);
        final int[] dsDst = new int[256 * 256];
        Arrays.fill(dsDst, 0x12345678);

        final BufferedImage extendImage = createRandomArgbImage(256, 256, random);
        final int[] extendBefore = Arrays.copyOf(pixelsOf(extendImage), pixelsOf(extendImage).length);

        final int[] cleanSrc = pixelsOf(createSparseAtlasImage(256, 256, random));
        final int[] cleanDst = new int[cleanSrc.length];
        Arrays.fill(cleanDst, 0x12345678);

        final ExecutorService worker = Executors.newSingleThreadExecutor();
        try {
            worker.submit(() -> {
                        Thread.currentThread().interrupt();
                        DownscaleFastOp.downscaleBox(2, dsSrc, 512, 512, dsDst, 256, 256, 0, false, true);
                        assertTrue(Thread.currentThread().isInterrupted(), "Downscale must preserve interrupt flag");
                        assertEquals(0x12345678, dsDst[0], "Interrupted downscale must exit before writing dst");

                        assertFalse(
                                EdgeExtendFastOp.tryExtendEdgeColor(extendImage, 8, null, false, true),
                                "Interrupted EdgeExtend must return false");
                        assertTrue(Thread.currentThread().isInterrupted(), "EdgeExtend must preserve interrupt flag");
                        assertArrayEquals(
                                extendBefore,
                                pixelsOf(extendImage),
                                "Interrupted EdgeExtend must exit before mutating image");

                        EdgeCleanFastOp.cleanPixels(cleanSrc, 256, 256, 3, false, cleanDst, false, true);
                        assertTrue(Thread.currentThread().isInterrupted(), "EdgeClean must preserve interrupt flag");
                        assertEquals(0x12345678, cleanDst[0], "Interrupted EdgeClean must exit before writing out");
                        return null;
                    })
                    .get();
        } finally {
            worker.shutdownNow();
        }
    }

    @Test
    void edgeCleanSerialMatchesParallelBitIdenticallyAcrossLargeNonSquareHeavySemiAndGreyFill() {
        final int[][] sizes = {{317, 271}, {271, 317}, {320, 280}};
        final int[] radii = {1, 3};
        final boolean[] greyFills = {false, true};
        final Random random = new Random(TEST_SEED + 11);

        for (final int[] size : sizes) {
            final BufferedImage source = size[0] == 320
                    ? createHeavySemiTransparentImage(size[0], size[1], random)
                    : createStructuredEdgeImage(size[0], size[1], random);
            for (final int radius : radii) {
                for (final boolean greyFill : greyFills) {
                    final long fanoutsBeforeSerial = EdgeCleanFastOp.parallelFanoutCountForTest();
                    final BufferedImage serialOut =
                            EdgeCleanFastOp.fastCleanEdges(copyArgb(source), radius, greyFill, false);
                    final long fanoutsAfterSerial = EdgeCleanFastOp.parallelFanoutCountForTest();

                    final long fanoutsBeforeParallel = EdgeCleanFastOp.parallelFanoutCountForTest();
                    final BufferedImage parallelOut =
                            EdgeCleanFastOp.fastCleanEdges(copyArgb(source), radius, greyFill, true);
                    final long fanoutsAfterParallel = EdgeCleanFastOp.parallelFanoutCountForTest();

                    assertNotNull(serialOut);
                    assertNotNull(parallelOut);
                    assertEquals(
                            fanoutsBeforeSerial,
                            fanoutsAfterSerial,
                            "Serial edge clean must not submit any parallel stream fan-outs");
                    assertTrue(
                            fanoutsAfterParallel > fanoutsBeforeParallel,
                            "Parallel edge clean must continue fanning out on large images");
                    assertArrayEquals(
                            pixelsOf(parallelOut),
                            pixelsOf(serialOut),
                            "Serial vs parallel EdgeClean mismatch at "
                                    + size[0]
                                    + "x"
                                    + size[1]
                                    + " r="
                                    + radius
                                    + " greyFill="
                                    + greyFill);
                }
            }
        }
    }

    @Test
    void edgeCleanGreyFillMultiStripWidthsMatchHostPixelForPixel() throws Exception {
        final Path hostJar = resolveReferenceJar();
        Assumptions.assumeTrue(Files.isRegularFile(hostJar), "Reference host JAR absent: " + hostJar);

        try (HostJarClassLoader loader = new HostJarClassLoader(hostJar)) {
            final Class<?> hostClass = Class.forName(EDGE_CLEAN_HOST, true, loader);
            final Method hostClean =
                    hostClass.getMethod(HOST_METHOD_NAME, BufferedImage.class, int.class, boolean.class);
            // Keep pixel count below PARALLEL_PIXEL_THRESHOLD so the host's rolling median buffer matches
            // without per-band tail resets while still exercising 1, 2, and 3 vertical grey-ramp column strips.
            final int[][] sizes = {{512, 64}, {1024, 60}, {1027, 60}};
            final int radius = 3;
            final Random random = new Random(TEST_SEED + 14);
            final BufferedImage warmupPage = createStructuredEdgeImage(WARMUP_SIZE, WARMUP_SIZE, random);
            for (final int[] size : sizes) {
                final BufferedImage source = createSparseAtlasImage(size[0], size[1], random);
                hostClean.invoke(null, copyArgb(warmupPage), radius, true);
                EdgeCleanFastOp.fastCleanEdges(copyArgb(warmupPage), radius, true, false);
                final BufferedImage hostOut = (BufferedImage) hostClean.invoke(null, copyArgb(source), radius, true);
                final BufferedImage fastOut = EdgeCleanFastOp.fastCleanEdges(copyArgb(source), radius, true, true);
                assertNotNull(fastOut);
                assertArrayEquals(
                        pixelsOf(hostOut),
                        pixelsOf(fastOut),
                        "Host vs fast grey-fill multi-strip mismatch at " + size[0] + "x" + size[1]);
            }
        }
    }

    @Test
    void edgeCleanGreyFillMultiStripAndPowerOfTwoWidthsMatchSerialParallelAndReferenceRamp() throws Exception {
        final int[][] sizes = {{512, 512}, {1024, 512}, {1027, 513}};
        final int radius = 3;
        final Random random = new Random(TEST_SEED + 16);
        final Method applyGreyRamp = EdgeCleanFastOp.class.getDeclaredMethod(
                "applyGreyRamp", int[].class, int.class, int.class, boolean.class, Thread.class);
        applyGreyRamp.setAccessible(true);

        for (final int[] size : sizes) {
            final int width = size[0];
            final int height = size[1];
            final String dimLabel = width + "x" + height;
            final BufferedImage source = createSparseAtlasImage(width, height, random);

            final long fanoutsBeforeSerial = EdgeCleanFastOp.parallelFanoutCountForTest();
            final BufferedImage serialOut = EdgeCleanFastOp.fastCleanEdges(copyArgb(source), radius, true, false);
            final long fanoutsAfterSerial = EdgeCleanFastOp.parallelFanoutCountForTest();

            final long fanoutsBeforeParallel = EdgeCleanFastOp.parallelFanoutCountForTest();
            final BufferedImage parallelOut = EdgeCleanFastOp.fastCleanEdges(copyArgb(source), radius, true, true);
            final long fanoutsAfterParallel = EdgeCleanFastOp.parallelFanoutCountForTest();

            assertNotNull(serialOut);
            assertNotNull(parallelOut);
            assertEquals(
                    fanoutsBeforeSerial,
                    fanoutsAfterSerial,
                    "Serial grey-fill edge clean must not submit any parallel stream fan-outs");
            assertTrue(
                    fanoutsAfterParallel > fanoutsBeforeParallel,
                    "Parallel grey-fill edge clean must fan out on multi-strip images");
            assertArrayEquals(
                    pixelsOf(parallelOut), pixelsOf(serialOut), "Serial vs parallel grey-fill mismatch at " + dimLabel);

            final int[] referencePixels = Arrays.copyOf(pixelsOf(source), width * height);
            final int[] serialRampPixels = Arrays.copyOf(referencePixels, referencePixels.length);
            final int[] parallelRampPixels = Arrays.copyOf(referencePixels, referencePixels.length);
            applyReferenceColumnMajorGreyRamp(referencePixels, width, height);
            applyGreyRamp.invoke(null, serialRampPixels, width, height, false, null);
            applyGreyRamp.invoke(null, parallelRampPixels, width, height, true, null);
            assertArrayEquals(
                    referencePixels,
                    serialRampPixels,
                    "Reference vs serial row-major grey ramp mismatch at " + dimLabel);
            assertArrayEquals(
                    referencePixels,
                    parallelRampPixels,
                    "Reference vs parallel row-major grey ramp mismatch at " + dimLabel);
        }
    }

    private static void applyReferenceColumnMajorGreyRamp(final int[] pixels, final int width, final int height) {
        for (int y = 0; y < height; y++) {
            int val = 0;
            for (int x = 0; x < width; x++) {
                val = stepReferenceGreyRamp(pixels, y * width + x, val);
            }
            val = 0;
            for (int x = width - 1; x >= 0; x--) {
                val = stepReferenceGreyRamp(pixels, y * width + x, val);
            }
        }
        for (int x = 0; x < width; x++) {
            int val = 0;
            for (int y = 0; y < height; y++) {
                val = stepReferenceGreyRamp(pixels, y * width + x, val);
            }
            val = 0;
            for (int y = height - 1; y >= 0; y--) {
                val = stepReferenceGreyRamp(pixels, y * width + x, val);
            }
        }
    }

    private static int stepReferenceGreyRamp(final int[] pixels, final int idx, int val) {
        final int cur = pixels[idx];
        final int curA = (cur >>> ALPHA_SHIFT) & 0xFF;
        val--;
        if (curA < 10) {
            if (curA < val) {
                final int nextA = Math.max(1, val);
                pixels[idx] = (nextA << ALPHA_SHIFT) | (cur & 0x00FFFFFF);
            } else if (curA == 0) {
                pixels[idx] = (1 << ALPHA_SHIFT) | (cur & 0x00FFFFFF);
            }
        }
        if (val < curA) {
            val = curA;
        }
        if (val > 10) {
            val = 10;
        }
        return val;
    }

    @Test
    void edgeCleanGreyRampVerticalStripAbortsCooperativelyWhenInterrupted() throws Exception {
        final Random random = new Random(TEST_SEED + 15);
        final int width = 1027;
        final int height = 513;
        final int[] cleanSrc = pixelsOf(createSparseAtlasImage(width, height, random));
        final int[] cleanDst = new int[cleanSrc.length];
        Arrays.fill(cleanDst, 0x12345678);

        final int[] stripPixels = Arrays.copyOf(cleanSrc, cleanSrc.length);
        final int[] stripBefore = Arrays.copyOf(stripPixels, stripPixels.length);
        final Method verticalStrip = EdgeCleanFastOp.class.getDeclaredMethod(
                "applyGreyRampVerticalStrip", int[].class, int.class, int.class, int.class, int.class, Thread.class);
        verticalStrip.setAccessible(true);

        final ExecutorService worker = Executors.newSingleThreadExecutor();
        try {
            worker.submit(() -> {
                        final Thread self = Thread.currentThread();
                        self.interrupt();
                        EdgeCleanFastOp.cleanPixels(cleanSrc, width, height, 3, true, cleanDst, true, true);
                        assertTrue(self.isInterrupted(), "Interrupted grey-fill EdgeClean must preserve flag");
                        assertEquals(0x12345678, cleanDst[0], "Interrupted grey-fill EdgeClean must exit early");

                        verticalStrip.invoke(null, stripPixels, width, height, 0, 512, self);
                        assertTrue(self.isInterrupted(), "Interrupted vertical grey ramp strip must preserve flag");
                        assertArrayEquals(
                                stripBefore,
                                stripPixels,
                                "Interrupted vertical grey ramp strip must exit before mutating pixels");
                        return null;
                    })
                    .get();
        } finally {
            worker.shutdownNow();
        }
    }

    @Test
    void downscaleSerialMatchesParallelBitIdenticallyAboveParallelThreshold() {
        final int[][] srcSizes = {{576, 512}, {601, 457}};
        final int[] scales = {2, 4};
        final int[] paddings = {0, 2};
        final Random random = new Random(TEST_SEED + 12);

        for (final int[] srcSize : srcSizes) {
            final int srcW = srcSize[0];
            final int srcH = srcSize[1];
            final int[] src = new int[srcW * srcH];
            for (int i = ZERO; i < src.length; i++) {
                src[i] = random.nextInt();
            }
            for (final int scale : scales) {
                final int dstW = (srcW / scale) + (srcW % scale != ZERO ? 1 : ZERO);
                final int dstH = (srcH / scale) + (srcH % scale != ZERO ? 1 : ZERO);
                for (final int padding : paddings) {
                    final int paddedW = dstW + padding * 2;
                    final int paddedH = dstH + padding * 2;
                    final int[] serialDst = new int[paddedW * paddedH];
                    final int[] parallelDst = new int[paddedW * paddedH];

                    final long fanoutsBeforeSerial = DownscaleFastOp.parallelFanoutCountForTest();
                    DownscaleFastOp.downscaleBox(scale, src, srcW, srcH, serialDst, dstW, dstH, padding, false);
                    final long fanoutsAfterSerial = DownscaleFastOp.parallelFanoutCountForTest();

                    final long fanoutsBeforeParallel = DownscaleFastOp.parallelFanoutCountForTest();
                    DownscaleFastOp.downscaleBox(scale, src, srcW, srcH, parallelDst, dstW, dstH, padding, true);
                    final long fanoutsAfterParallel = DownscaleFastOp.parallelFanoutCountForTest();

                    assertEquals(
                            fanoutsBeforeSerial,
                            fanoutsAfterSerial,
                            "Serial downscale must not submit any parallel stream fan-outs");
                    assertTrue(
                            fanoutsAfterParallel > fanoutsBeforeParallel,
                            "Parallel downscale must continue fanning out on large images");
                    assertArrayEquals(
                            parallelDst,
                            serialDst,
                            "Serial vs parallel Downscale mismatch src="
                                    + srcW
                                    + "x"
                                    + srcH
                                    + " scale="
                                    + scale
                                    + " padding="
                                    + padding);
                }
            }
        }
    }

    @Test
    void edgeCleanReusesBoundedThreadLocalSemiStripAndDoesNotRetainOversizedStrips() {
        final Random random = new Random(TEST_SEED + 13);
        EdgeCleanFastOp.clearSemiCompositeScratchForTest();
        try {
            // 1. Consecutive moderate layers reuse the cached ThreadLocal strip without reallocating.
            final BufferedImage moderateLayerA = createStructuredEdgeImage(160, 140, random);
            final BufferedImage moderateLayerB = createStructuredEdgeImage(160, 140, random);
            assertNotNull(EdgeCleanFastOp.fastCleanEdges(copyArgb(moderateLayerA), 3, false, false));
            final int heightAfterFirst = EdgeCleanFastOp.cachedSemiStripHeightForTest();
            final int allocsAfterFirst = EdgeCleanFastOp.cachedSemiStripAllocationsForTest();
            assertTrue(heightAfterFirst > ZERO && heightAfterFirst <= MAX_CACHED_STRIP_HEIGHT);
            assertTrue(allocsAfterFirst >= 1);

            for (int iter = ZERO; iter < 4; iter++) {
                assertNotNull(EdgeCleanFastOp.fastCleanEdges(copyArgb(moderateLayerB), 3, false, false));
            }
            assertEquals(
                    allocsAfterFirst,
                    EdgeCleanFastOp.cachedSemiStripAllocationsForTest(),
                    "Expected ThreadLocal semi-transparent strip to be reused across consecutive layers");

            // 2. Oversized semi-transparent strip (> 65,536 semi pixels) must not expand cached ThreadLocal height.
            final BufferedImage heavySemi = createHeavySemiTransparentImage(320, 280, random);
            final BufferedImage serialHeavy = EdgeCleanFastOp.fastCleanEdges(copyArgb(heavySemi), 3, false, false);
            final BufferedImage parallelHeavy = EdgeCleanFastOp.fastCleanEdges(copyArgb(heavySemi), 3, false, true);
            assertNotNull(serialHeavy);
            assertNotNull(parallelHeavy);
            assertArrayEquals(pixelsOf(parallelHeavy), pixelsOf(serialHeavy));
            assertTrue(
                    EdgeCleanFastOp.cachedSemiStripHeightForTest() <= MAX_CACHED_STRIP_HEIGHT,
                    "Oversized semi-transparent strip must not be retained in ThreadLocal scratch");
            for (final Class<?> nested : EdgeCleanFastOp.class.getDeclaredClasses()) {
                if ("SemiCompositeScratch".equals(nested.getSimpleName())) {
                    for (final Field field : nested.getDeclaredFields()) {
                        assertFalse(
                                Graphics2D.class.isAssignableFrom(field.getType()),
                                "SemiCompositeScratch must not retain an open Graphics2D field: " + field.getName());
                    }
                }
            }
        } finally {
            EdgeCleanFastOp.clearSemiCompositeScratchForTest();
        }
    }

    @Test
    void edgeCleanBandedStreamingMatchesReferenceAcrossNonSquareLargeRadiiAndModes() {
        final int[][] referenceSizes = {{53, 31}, {31, 53}, {129, 97}, {512, 320}, {2, 70}, {70, 2}};
        final int[] radii = {1, 3, 5};
        final boolean[] greyFills = {false, true};
        final Random random = new Random(TEST_SEED + 21);
        final int[] syncWarmup = pixelsOf(createStructuredEdgeImage(256, 256, new Random(TEST_SEED + 99)));
        final int[] syncWarmupOut = new int[syncWarmup.length];

        for (final int[] size : referenceSizes) {
            final int width = size[0];
            final int height = size[1];
            final BufferedImage source = width * height >= 65_536
                    ? createSparseAtlasImage(width, height, random)
                    : createStructuredEdgeImage(width, height, random);
            final int[] srcPixels = pixelsOf(source);
            for (final int radius : radii) {
                for (final boolean greyFill : greyFills) {
                    final int[][] refMedian = new int[4][9];
                    final int[] serialOut = new int[srcPixels.length];
                    final int[] parallelOut = new int[srcPixels.length];
                    // Synchronize rolling median tail slots on both engines via a banded >= 65,536 warmup.
                    referenceCleanPixels(syncWarmup, 256, 256, radius, greyFill, refMedian);
                    EdgeCleanFastOp.cleanPixels(syncWarmup, 256, 256, radius, greyFill, syncWarmupOut, false, false);

                    final int[] expected = referenceCleanPixels(srcPixels, width, height, radius, greyFill, refMedian);
                    EdgeCleanFastOp.cleanPixels(srcPixels, width, height, radius, greyFill, serialOut, false, false);

                    EdgeCleanFastOp.cleanPixels(syncWarmup, 256, 256, radius, greyFill, syncWarmupOut, false, false);
                    EdgeCleanFastOp.cleanPixels(srcPixels, width, height, radius, greyFill, parallelOut, true, false);

                    final String label = width + "x" + height + " r=" + radius + " greyFill=" + greyFill;
                    assertArrayEquals(expected, serialOut, "Reference vs serial mismatch at " + label);
                    assertArrayEquals(expected, parallelOut, "Reference vs parallel mismatch at " + label);
                }
            }
        }

        // Large odd multi-band image (1025x1027) across radii and greyFill modes.
        final BufferedImage oddLarge = createSparseAtlasImage(1025, 1027, random);
        final int[] oddSrc = pixelsOf(oddLarge);
        for (final int radius : radii) {
            for (final boolean greyFill : greyFills) {
                final int[] serialOut = new int[oddSrc.length];
                final int[] parallelOut = new int[oddSrc.length];
                EdgeCleanFastOp.cleanPixels(oddSrc, 1025, 1027, radius, greyFill, serialOut, false, false);
                EdgeCleanFastOp.cleanPixels(oddSrc, 1025, 1027, radius, greyFill, parallelOut, true, false);
                assertArrayEquals(
                        serialOut,
                        parallelOut,
                        "1025x1027 serial vs parallel mismatch r=" + radius + " greyFill=" + greyFill);
            }
        }
    }

    @Test
    void edgeCleanAndEdgeExtendRejectSubimagesWithoutMutatingParent() {
        final BufferedImage parent = createRandomArgbImage(16, 14, new Random(TEST_SEED + 23));
        final int[] snapshot = pixelsOf(parent).clone();
        final BufferedImage[] subimages = {
            parent.getSubimage(0, 2, 16, 6),
            parent.getSubimage(3, 0, 8, 14),
            parent.getSubimage(2, 3, 9, 7),
            parent.getSubimage(0, 0, 8, 6)
        };
        for (final BufferedImage subimage : subimages) {
            assertEquals(
                    null,
                    EdgeCleanFastOp.fastCleanEdges(subimage, 3, false, false),
                    "Subimage must fall back in EdgeCleanFastOp");
            assertFalse(
                    EdgeExtendFastOp.tryExtendEdgeColor(subimage, 8, null, false, false),
                    "Subimage must fall back in EdgeExtendFastOp");
        }
        assertArrayEquals(snapshot, pixelsOf(parent), "Rejected subimages must never mutate parent pixels");
    }

    @Test
    void edgeCleanWhiteParallelReusesWorkerScratchWithBitIdenticalOutput() throws Exception {
        final int width = 256;
        final int height = 514;
        final BufferedImage atlas = createSparseAtlasImage(width, height, new Random(TEST_SEED + 24));
        final int[] src = pixelsOf(atlas);
        final int[] serialOut = new int[src.length];
        final int[] parallelOut = new int[src.length];

        EdgeCleanFastOp.cleanPixels(src, width, height, 3, false, serialOut, false, false);

        final int poolParallelism = 2;
        final ForkJoinPool boundedPool = new ForkJoinPool(poolParallelism);
        final long allocsBefore;
        final long allocsAfter;
        try {
            allocsBefore = EdgeCleanFastOp.whiteBandScratchAllocationCountForTest();
            boundedPool
                    .submit(() -> EdgeCleanFastOp.cleanPixels(src, width, height, 3, false, parallelOut, true, false))
                    .get();
            allocsAfter = EdgeCleanFastOp.whiteBandScratchAllocationCountForTest();
        } finally {
            boundedPool.shutdownNow();
        }

        final long scratchAllocs = allocsAfter - allocsBefore;
        assertArrayEquals(serialOut, parallelOut, "Worker-reused parallel output must match serial bit-for-bit");
        assertTrue(
                scratchAllocs >= 1 && scratchAllocs <= poolParallelism + 1,
                "Expected at most " + (poolParallelism + 1) + " WhiteBandScratch allocations across 8 bands, got "
                        + scratchAllocs);
    }

    @Test
    void edgeCleanWhiteModeEliminatesFullFrameTemporaryAllocationsAt2048() {
        final java.lang.management.ThreadMXBean rawBean = ManagementFactory.getThreadMXBean();
        Assumptions.assumeTrue(
                rawBean instanceof com.sun.management.ThreadMXBean,
                "Thread allocation measurement requires com.sun.management.ThreadMXBean");
        final com.sun.management.ThreadMXBean threadBean = (com.sun.management.ThreadMXBean) rawBean;
        Assumptions.assumeTrue(threadBean.isThreadAllocatedMemorySupported(), "Thread allocation unsupported");
        if (!threadBean.isThreadAllocatedMemoryEnabled()) {
            threadBean.setThreadAllocatedMemoryEnabled(true);
        }

        final int side = 2048;
        final int pixelCount = side * side;
        final BufferedImage atlas = createSparseAtlasImage(side, side, new Random(TEST_SEED + 22));
        final int[] src = pixelsOf(atlas);
        final int[] out = new int[pixelCount];

        // Warm up ThreadLocal scratch buffers and JIT before measuring.
        EdgeCleanFastOp.cleanPixels(src, side, side, 3, false, out, false, false);

        final long beforeBytes = threadBean.getCurrentThreadAllocatedBytes();
        EdgeCleanFastOp.cleanPixels(src, side, side, 3, false, out, false, false);
        final long allocatedBytes = threadBean.getCurrentThreadAllocatedBytes() - beforeBytes;

        // Pre-streaming cleanPixels allocated rowPresence (4 MiB) + mask (4 MiB) + tmp (16 MiB) = 24 MiB.
        // Band-streaming must allocate strictly less than a single full-frame byte[] (4 MiB).
        assertTrue(
                allocatedBytes < pixelCount,
                "Expected band-streaming cleanPixels at 2048x2048 to allocate < "
                        + pixelCount
                        + " bytes (no full-frame byte[]/int[]), but allocated "
                        + allocatedBytes
                        + " bytes");
    }

    private static int[] referenceCleanPixels(
            final int[] src,
            final int width,
            final int height,
            final int radius,
            final boolean greyFill,
            final int[][] refMedian) {
        final int fillColor = greyFill ? 0x00808080 : 0x00FFFFFF;
        final BufferedImage srcImg = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        System.arraycopy(src, 0, pixelsOf(srcImg), 0, src.length);
        final BufferedImage workImg = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        final int[] tmp = pixelsOf(workImg);
        Arrays.fill(tmp, fillColor);
        final Graphics2D g = workImg.createGraphics();
        try {
            int xMin = -radius;
            int xMax = radius;
            int yMin = -radius;
            int yMax = radius;
            int x = xMin;
            int y = yMin;
            yMin++;
            while (true) {
                for (; x <= xMax; x++) {
                    g.drawImage(srcImg, x, y, null);
                }
                if (yMin == yMax && xMin == xMax) {
                    break;
                }
                xMax--;
                for (; y <= yMax; y++) {
                    g.drawImage(srcImg, x, y, null);
                }
                if (yMin == yMax && xMin == xMax) {
                    break;
                }
                yMax--;
                for (; x >= xMin; x--) {
                    g.drawImage(srcImg, x, y, null);
                }
                if (yMin == yMax && xMin == xMax) {
                    break;
                }
                xMin++;
                for (; y >= yMin; y--) {
                    g.drawImage(srcImg, x, y, null);
                }
                if (yMin == yMax && xMin == xMax) {
                    break;
                }
                yMin++;
            }
        } finally {
            g.dispose();
        }
        // Stock alpha mask preserving host i % width and i / height coordinate mapping.
        for (int i = 0; i < tmp.length; i++) {
            final int spx = src[i];
            final int a = (spx >>> ALPHA_SHIFT) & 0xFF;
            if (a == 0) {
                tmp[i] &= 0x00FFFFFF;
            } else if (a < 5 && referenceMaxEightNeighborAlpha(src, i % width, i / height, width, height) > 50) {
                tmp[i] &= 0x00FFFFFF;
            } else {
                tmp[i] = spx;
            }
        }
        if (greyFill) {
            applyReferenceColumnMajorGreyRamp(tmp, width, height);
        }
        final int[] out = new int[tmp.length];
        if (width <= 2 || height <= 2) {
            System.arraycopy(tmp, 0, out, 0, tmp.length);
            return out;
        }
        System.arraycopy(tmp, 0, out, 0, width);
        System.arraycopy(tmp, (height - 1) * width, out, (height - 1) * width, width);
        final int[] chA = refMedian[0];
        final int[] chR = refMedian[1];
        final int[] chG = refMedian[2];
        final int[] chB = refMedian[3];
        final boolean bandedReset = (long) width * height >= 65_536 && height >= 64;
        for (int y = 1; y < height - 1; y++) {
            if (bandedReset && ((y - 1) % 64) == 0) {
                Arrays.fill(chA, 6, 9, 0);
                Arrays.fill(chR, 6, 9, 0);
                Arrays.fill(chG, 6, 9, 0);
                Arrays.fill(chB, 6, 9, 0);
            }
            final int rowBase = y * width;
            out[rowBase] = tmp[rowBase];
            out[rowBase + width - 1] = tmp[rowBase + width - 1];
            for (int x = 1; x < width - 1; x++) {
                int maxA = 0;
                int minA = 255;
                int k = 0;
                for (int ny = y - 1; ny <= y + 1; ny++) {
                    for (int nx = x - 1; nx < x + 1; nx++) {
                        final int p = tmp[ny * width + nx];
                        final int pa = (p >>> ALPHA_SHIFT) & 0xFF;
                        if (pa < minA) {
                            minA = pa;
                        }
                        if (pa > maxA) {
                            maxA = pa;
                        }
                        chA[k] = pa;
                        chR[k] = (p >>> 16) & 0xFF;
                        chG[k] = (p >>> 8) & 0xFF;
                        chB[k] = p & 0xFF;
                        k++;
                    }
                }
                final int center = tmp[rowBase + x];
                final int median;
                if (maxA == 0 || minA == 255) {
                    median = center;
                } else {
                    Arrays.sort(chA);
                    Arrays.sort(chR);
                    Arrays.sort(chG);
                    Arrays.sort(chB);
                    median = (chA[4] << ALPHA_SHIFT) | (chR[4] << 16) | (chG[4] << 8) | chB[4];
                }
                final int ca = (center >>> ALPHA_SHIFT) & 0xFF;
                if (ca == 0) {
                    out[rowBase + x] = median & 0x00FFFFFF;
                } else if (ca >= 64) {
                    out[rowBase + x] = center;
                } else {
                    final float t = ca / 64.0f;
                    final float invT = 1.0f - t;
                    final int r =
                            ((int) (t * ((center >>> 16) & 0xFF) + invT * ((median >>> 16) & 0xFF) + 0.5f)) & 0xFF;
                    final int gr = ((int) (t * ((center >>> 8) & 0xFF) + invT * ((median >>> 8) & 0xFF) + 0.5f)) & 0xFF;
                    final int b = ((int) (t * (center & 0xFF) + invT * (median & 0xFF) + 0.5f)) & 0xFF;
                    out[rowBase + x] = (ca << ALPHA_SHIFT) | (r << 16) | (gr << 8) | b;
                }
            }
        }
        return out;
    }

    private static int referenceMaxEightNeighborAlpha(
            final int[] src, final int cx, final int cy, final int width, final int height) {
        int maxAlpha = 0;
        for (int y = cy - 1; y <= cy + 1; y++) {
            if (y < 0 || y >= height) {
                continue;
            }
            for (int x = cx - 1; x <= cx + 1; x++) {
                if (x < 0 || x >= width || (x == cx && y == cy)) {
                    continue;
                }
                final int a = (src[y * width + x] >>> ALPHA_SHIFT) & 0xFF;
                if (a > maxAlpha) {
                    maxAlpha = a;
                }
            }
        }
        return maxAlpha;
    }

    private static Path resolveReferenceJar() {
        final String prop = System.getProperty("turboism.test.cubismRefDir");
        if (prop != null && !prop.isBlank()) {
            return Path.of(prop, REFERENCE_VERSION, JAR_NAME);
        }
        final String env = System.getenv("TURBOISM_CUBISM_REF");
        if (env != null && !env.isBlank()) {
            return Path.of(env, REFERENCE_VERSION, JAR_NAME);
        }
        return Path.of(System.getProperty("user.home"), "cubism-host-artifacts", REFERENCE_VERSION, JAR_NAME);
    }

    private static BufferedImage createRandomArgbImage(final int width, final int height, final Random random) {
        final BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        final int[] pixels = pixelsOf(image);
        for (int i = ZERO; i < pixels.length; i++) {
            final int roll = random.nextInt(10);
            if (roll < 5) {
                pixels[i] = ZERO;
            } else if (roll < 7) {
                final int alpha = 1 + random.nextInt(254);
                pixels[i] = (alpha << 24) | (random.nextInt(0x1000000));
            } else {
                pixels[i] = 0xFF000000 | random.nextInt(0x1000000);
            }
        }
        return image;
    }

    private static BufferedImage createStructuredEdgeImage(final int width, final int height, final Random random) {
        final BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        final int[] pixels = pixelsOf(image);
        for (int y = ZERO; y < height; y++) {
            for (int x = ZERO; x < width; x++) {
                final int idx = (y * width) + x;
                final boolean insideIsland = x >= 5 && x < width - 6 && y >= 4 && y < height - 5;
                if (insideIsland) {
                    final int borderDist = Math.min(Math.min(x - 5, width - 7 - x), Math.min(y - 4, height - 6 - y));
                    final int alpha = borderDist == ZERO ? (1 + random.nextInt(254)) : 255;
                    final int rgb = random.nextInt(0x1000000);
                    pixels[idx] = (alpha << 24) | rgb;
                } else if (random.nextInt(12) == ZERO) {
                    final int alpha = random.nextInt(200);
                    pixels[idx] = (alpha << 24) | random.nextInt(0x1000000);
                } else {
                    pixels[idx] = ZERO;
                }
            }
        }
        return image;
    }

    private static BufferedImage createSparseAtlasImage(final int width, final int height, final Random random) {
        final BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        final int[] pixels = pixelsOf(image);
        for (int island = ZERO; island < ATLAS_ISLAND_COUNT; island++) {
            final int centerX = random.nextInt(width);
            final int centerY = random.nextInt(height);
            final int radiusX = ATLAS_MIN_RADIUS + random.nextInt(ATLAS_RADIUS_SPAN);
            final int radiusY = ATLAS_MIN_RADIUS + random.nextInt(ATLAS_RADIUS_SPAN);
            final int maxY = Math.min(height, centerY + radiusY + ATLAS_FRINGE_PIXELS);
            final int maxX = Math.min(width, centerX + radiusX + ATLAS_FRINGE_PIXELS);
            for (int y = Math.max(ZERO, centerY - radiusY - ATLAS_FRINGE_PIXELS); y < maxY; y++) {
                for (int x = Math.max(ZERO, centerX - radiusX - ATLAS_FRINGE_PIXELS); x < maxX; x++) {
                    final double normX = (double) (x - centerX) / radiusX;
                    final double normY = (double) (y - centerY) / radiusY;
                    final double distance = (normX * normX) + (normY * normY);
                    if (distance > ATLAS_ISLAND_RADIUS_SQUARED) {
                        continue;
                    }
                    final int alpha = distance > ATLAS_FRINGE_START
                            ? ATLAS_MIN_FRINGE_ALPHA + random.nextInt(ATLAS_MAX_FRINGE_ALPHA)
                            : ATLAS_OPAQUE_ALPHA;
                    pixels[(y * width) + x] = (alpha << ALPHA_SHIFT) | random.nextInt(ATLAS_COLOR_BOUND);
                }
            }
        }
        return image;
    }

    private static BufferedImage createHeavySemiTransparentImage(
            final int width, final int height, final Random random) {
        final BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        final int[] pixels = pixelsOf(image);
        for (int i = ZERO; i < pixels.length; i++) {
            final int roll = random.nextInt(20);
            if (roll == ZERO) {
                pixels[i] = ZERO;
            } else if (roll == 1) {
                pixels[i] = 0xFF000000 | random.nextInt(ATLAS_COLOR_BOUND);
            } else {
                final int alpha = ATLAS_MIN_FRINGE_ALPHA + random.nextInt(ATLAS_MAX_FRINGE_ALPHA);
                pixels[i] = (alpha << ALPHA_SHIFT) | random.nextInt(ATLAS_COLOR_BOUND);
            }
        }
        return image;
    }

    private static BufferedImage copyArgb(final BufferedImage source) {
        final BufferedImage copy =
                new BufferedImage(source.getWidth(), source.getHeight(), BufferedImage.TYPE_INT_ARGB);
        final int[] src = pixelsOf(source);
        final int[] dst = pixelsOf(copy);
        System.arraycopy(src, ZERO, dst, ZERO, src.length);
        return copy;
    }

    private static int[] pixelsOf(final BufferedImage image) {
        return ((DataBufferInt) image.getRaster().getDataBuffer()).getData();
    }

    private static final class HostJarClassLoader extends ClassLoader implements AutoCloseable {
        private final JarFile jar;

        HostJarClassLoader(final Path jarPath) throws IOException {
            super(EdgeAndDownscaleParityTest.class.getClassLoader());
            this.jar = new JarFile(jarPath.toFile(), false);
        }

        @Override
        protected Class<?> loadClass(final String name, final boolean resolve) throws ClassNotFoundException {
            synchronized (getClassLoadingLock(name)) {
                final Class<?> loaded = findLoadedClass(name);
                if (loaded != null) {
                    if (resolve) {
                        resolveClass(loaded);
                    }
                    return loaded;
                }
                if (name.startsWith("com.live2d.") || name.startsWith("jp.")) {
                    final String entryName = name.replace('.', '/') + CLASS_SUFFIX;
                    final JarEntry entry = jar.getJarEntry(entryName);
                    if (entry != null) {
                        final Class<?> found = defineFromEntry(name, entry);
                        if (resolve) {
                            resolveClass(found);
                        }
                        return found;
                    }
                }
                return super.loadClass(name, resolve);
            }
        }

        @Override
        protected Class<?> findClass(final String name) throws ClassNotFoundException {
            final String entryName = name.replace('.', '/') + CLASS_SUFFIX;
            final JarEntry entry = jar.getJarEntry(entryName);
            if (entry == null) {
                throw new ClassNotFoundException(name);
            }
            return defineFromEntry(name, entry);
        }

        private Class<?> defineFromEntry(final String name, final JarEntry entry) throws ClassNotFoundException {
            try (InputStream in = jar.getInputStream(entry)) {
                final byte[] bytes = in.readAllBytes();
                return defineClass(name, bytes, ZERO, bytes.length);
            } catch (IOException failure) {
                throw new ClassNotFoundException(name, failure);
            }
        }

        @Override
        public void close() throws IOException {
            jar.close();
        }
    }
}
