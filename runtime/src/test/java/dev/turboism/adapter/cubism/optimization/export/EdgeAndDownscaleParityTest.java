package dev.turboism.adapter.cubism.optimization.export;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.optimization.psd.PsdImageOps;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import kotlin.Unit;
import kotlin.jvm.functions.Function2;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

/**
 * Verifies exact pixel-for-pixel parity between unpatched host image kernels and fast export ops.
 */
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
    void edgeCleanSerialAndParallelModesAreBitIdenticalAcrossLargeNonSquareAndDenseSemiImages() {
        final int[][] sizes = {{257, 257}, {320, 260}, {261, 319}};
        final int[] radii = {1, 3};
        final boolean[] greyFills = {false, true};
        final Random random = new Random(TEST_SEED + 10);

        for (final int[] size : sizes) {
            final BufferedImage base = createStructuredEdgeImage(size[0], size[1], random);
            for (final int radius : radii) {
                for (final boolean greyFill : greyFills) {
                    final long dispatchesBeforeSerial = EdgeCleanFastOp.parallelDispatchCount();
                    final BufferedImage serialOut =
                            EdgeCleanFastOp.fastCleanEdges(copyArgb(base), radius, greyFill, false);
                    final long dispatchesAfterSerial = EdgeCleanFastOp.parallelDispatchCount();
                    assertEquals(
                            dispatchesBeforeSerial,
                            dispatchesAfterSerial,
                            "Serial EdgeCleanFastOp must not dispatch inner parallel tasks");

                    final BufferedImage parallelOut =
                            EdgeCleanFastOp.fastCleanEdges(copyArgb(base), radius, greyFill, true);
                    final long dispatchesAfterParallel = EdgeCleanFastOp.parallelDispatchCount();
                    assertTrue(
                            dispatchesAfterParallel > dispatchesAfterSerial,
                            "Parallel EdgeCleanFastOp must still dispatch inner parallel tasks on large images");

                    assertNotNull(serialOut);
                    assertNotNull(parallelOut);
                    assertArrayEquals(
                            pixelsOf(parallelOut),
                            pixelsOf(serialOut),
                            "Serial vs parallel mismatch at "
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

        // Dense semi-transparent image (>65,536 semi-transparent pixels) exercises multi-chunk Java2D compositing.
        final BufferedImage denseSemi = createDenseSemiTransparentImage(300, 300, random);
        for (final boolean greyFill : greyFills) {
            final int[] src = Arrays.copyOf(pixelsOf(denseSemi), 300 * 300);
            final int[] serialPixels = new int[src.length];
            final int[] parallelPixels = new int[src.length];

            final long beforeSerial = EdgeCleanFastOp.parallelDispatchCount();
            EdgeCleanFastOp.cleanPixels(src, 300, 300, 3, greyFill, serialPixels, false);
            assertEquals(
                    beforeSerial,
                    EdgeCleanFastOp.parallelDispatchCount(),
                    "Serial cleanPixels must not dispatch inner parallel tasks even when semiCount > 65536");

            EdgeCleanFastOp.cleanPixels(src, 300, 300, 3, greyFill, parallelPixels, true);
            assertTrue(
                    EdgeCleanFastOp.parallelDispatchCount() > beforeSerial,
                    "Parallel cleanPixels must dispatch inner parallel tasks on dense 300x300 image");
            assertArrayEquals(
                    parallelPixels,
                    serialPixels,
                    "Dense semi-transparent serial vs parallel mismatch for greyFill=" + greyFill);
        }
    }

    @Test
    void downscaleSerialAndParallelModesAreBitIdenticalAndRespectDispatchMode() {
        final int srcW = 600;
        final int srcH = 520;
        final Random random = new Random(TEST_SEED + 11);
        final int[] src = new int[srcW * srcH];
        for (int i = ZERO; i < src.length; i++) {
            src[i] = random.nextInt();
        }
        final int[] scales = {2, 4};
        final int[] paddings = {0, 2};
        for (final int scale : scales) {
            final int dstW = (srcW / scale) + (srcW % scale != ZERO ? 1 : ZERO);
            final int dstH = (srcH / scale) + (srcH % scale != ZERO ? 1 : ZERO);
            for (final int padding : paddings) {
                final int paddedLen = (dstW + padding * 2) * (dstH + padding * 2);
                final int[] serialDst = new int[paddedLen];
                final int[] parallelDst = new int[paddedLen];

                final long beforeSerial = DownscaleFastOp.parallelDispatchCount();
                DownscaleFastOp.downscaleBox(scale, src, srcW, srcH, serialDst, dstW, dstH, padding, false);
                assertEquals(
                        beforeSerial,
                        DownscaleFastOp.parallelDispatchCount(),
                        "Serial downscaleBox must not dispatch inner parallel tasks");

                DownscaleFastOp.downscaleBox(scale, src, srcW, srcH, parallelDst, dstW, dstH, padding, true);
                assertTrue(
                        DownscaleFastOp.parallelDispatchCount() > beforeSerial,
                        "Parallel downscaleBox must still dispatch inner parallel tasks on large images");
                assertArrayEquals(
                        parallelDst,
                        serialDst,
                        "Downscale serial vs parallel mismatch scale=" + scale + " padding=" + padding);
            }
        }
    }

    @Test
    void compositeSemiRangeReusesThreadLocalStripAndDoesNotRetainOversizedStrips() throws Exception {
        final Random random = new Random(TEST_SEED + 12);
        final BufferedImage normalLayer1 = createStructuredEdgeImage(200, 180, random);
        final BufferedImage normalLayer2 = createStructuredEdgeImage(200, 180, random);
        // 220x200 dense semi-transparent image produces ~44,000 semi-transparent pixels (stripHeight > 256, <= 512).
        final BufferedImage oversizedStripLayer = createDenseSemiTransparentImage(220, 200, random);

        final ExecutorService singleWorker = Executors.newSingleThreadExecutor();
        try {
            singleWorker
                    .submit(() -> {
                        try {
                            EdgeCleanFastOp.clearCompositeStripScratchOnCurrentThread();
                            assertEquals(0, EdgeCleanFastOp.retainedCompositeStripHeightOnCurrentThread());

                            final BufferedImage out1 =
                                    EdgeCleanFastOp.fastCleanEdges(copyArgb(normalLayer1), 3, false, false);
                            assertNotNull(out1);
                            final int retainedHeight = EdgeCleanFastOp.retainedCompositeStripHeightOnCurrentThread();
                            assertTrue(
                                    retainedHeight > 0 && retainedHeight <= EdgeCleanFastOp.MAX_RETAINED_STRIP_HEIGHT,
                                    "Normal strip must be cached within MAX_RETAINED_STRIP_HEIGHT");
                            final BufferedImage cachedBlend =
                                    EdgeCleanFastOp.retainedCompositeBlendImageOnCurrentThread();
                            assertNotNull(cachedBlend);

                            final BufferedImage out2 =
                                    EdgeCleanFastOp.fastCleanEdges(copyArgb(normalLayer2), 3, false, false);
                            assertNotNull(out2);
                            assertSame(
                                    cachedBlend,
                                    EdgeCleanFastOp.retainedCompositeBlendImageOnCurrentThread(),
                                    "Consecutive normal layers must reuse the same thread-local blend BufferedImage");

                            // Clear cache and verify oversized strip (> MAX_RETAINED_STRIP_HEIGHT) is not retained.
                            EdgeCleanFastOp.clearCompositeStripScratchOnCurrentThread();
                            assertEquals(0, EdgeCleanFastOp.retainedCompositeStripHeightOnCurrentThread());

                            final BufferedImage oversizedSerial =
                                    EdgeCleanFastOp.fastCleanEdges(copyArgb(oversizedStripLayer), 3, false, false);
                            assertEquals(
                                    0,
                                    EdgeCleanFastOp.retainedCompositeStripHeightOnCurrentThread(),
                                    "Oversized semi-transparent strip must not be retained in ThreadLocal cache");

                            final BufferedImage oversizedParallel =
                                    EdgeCleanFastOp.fastCleanEdges(copyArgb(oversizedStripLayer), 3, false, true);
                            assertNotNull(oversizedSerial);
                            assertNotNull(oversizedParallel);
                            assertArrayEquals(
                                    pixelsOf(oversizedParallel),
                                    pixelsOf(oversizedSerial),
                                    "Oversized ephemeral strip output must match parallel output bit-for-bit");
                            return null;
                        } finally {
                            EdgeCleanFastOp.clearCompositeStripScratchOnCurrentThread();
                        }
                    })
                    .get();
        } finally {
            singleWorker.shutdownNow();
        }
    }

    @Test
    void psdWorkerPoolRoutesEdgeCleanToSerialModeWithoutInnerFanOut() throws Exception {
        final Random random = new Random(TEST_SEED + 13);
        final BufferedImage largeLayer = createStructuredEdgeImage(300, 260, random);
        final BufferedImage expectedWhite = EdgeCleanFastOp.fastCleanEdges(copyArgb(largeLayer), 3, false, true);
        final BufferedImage expectedGrey = EdgeCleanFastOp.fastCleanEdges(copyArgb(largeLayer), 3, true, true);
        assertNotNull(expectedWhite);
        assertNotNull(expectedGrey);

        final int workers = PsdImageOps.workerCount();
        final CyclicBarrier barrier = new CyclicBarrier(workers);
        final List<Callable<BufferedImage[]>> tasks = new ArrayList<>(workers);
        for (int i = 0; i < workers; i++) {
            tasks.add(() -> {
                barrier.await();
                final BufferedImage cleanWhite = PsdImageOps.cleanEdgesThreadSafe(copyArgb(largeLayer), 3, false);
                final BufferedImage cleanGrey = PsdImageOps.cleanEdgesThreadSafe(copyArgb(largeLayer), 3, true);
                return new BufferedImage[] {cleanWhite, cleanGrey};
            });
        }

        final long dispatchesBeforePool = EdgeCleanFastOp.parallelDispatchCount();
        final List<Future<BufferedImage[]>> futures = PsdImageOps.workerPool().invokeAll(tasks);
        for (final Future<BufferedImage[]> future : futures) {
            final BufferedImage[] pair = future.get();
            assertNotNull(pair[0]);
            assertNotNull(pair[1]);
            assertArrayEquals(pixelsOf(expectedWhite), pixelsOf(pair[0]));
            assertArrayEquals(pixelsOf(expectedGrey), pixelsOf(pair[1]));
        }
        assertEquals(
                dispatchesBeforePool,
                EdgeCleanFastOp.parallelDispatchCount(),
                "PsdImageOps.cleanEdgesThreadSafe on WORKER_POOL must not dispatch any inner parallel tasks");

        // Single-threaded caller outside WORKER_POOL must retain default inner parallel behavior.
        final BufferedImage callerOut = PsdImageOps.cleanEdgesThreadSafe(copyArgb(largeLayer), 3, false);
        assertNotNull(callerOut);
        assertArrayEquals(pixelsOf(expectedWhite), pixelsOf(callerOut));
        assertTrue(
                EdgeCleanFastOp.parallelDispatchCount() > dispatchesBeforePool,
                "Single-thread caller outside WORKER_POOL must retain default inner parallel dispatch");
    }

    private static BufferedImage createDenseSemiTransparentImage(
            final int width, final int height, final Random random) {
        final BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        final int[] pixels = pixelsOf(image);
        for (int i = ZERO; i < pixels.length; i++) {
            final int alpha = 1 + random.nextInt(254);
            pixels[i] = (alpha << ALPHA_SHIFT) | random.nextInt(ATLAS_COLOR_BOUND);
        }
        return image;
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
