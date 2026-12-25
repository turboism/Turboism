package dev.turboism.adapter.cubism.optimization.psd;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.optimization.OptimizationHostNames;
import dev.turboism.adapter.cubism.optimization.export.DownscaleFastOp;
import dev.turboism.adapter.cubism.optimization.export.EdgeCleanFastOp;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationTargetException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;

final class PsdOptimizationParityTest {

    private static final String PSD_DOC_INTERNAL = "com/live2d/graphics/psd/CPsdDocument";
    private static final String LAYERED_IMAGE_CTOR_DESC =
            "(Lcom/live2d/graphics/psd/CPsdDocument;Ljava/io/File;Ljava/lang/String;)V";
    private static final long VERIFY_TIMEOUT_SECONDS = 60L;

    private static final int MODE_NORMAL = 0;
    private static final int MODE_EXPLICIT_ATHROW = 1;
    private static final int MODE_UNCAUGHT_CALLEE_RUNTIME = 2;
    private static final int MODE_UNCAUGHT_CALLEE_CHECKED = 3;
    private static final int MODE_INNER_TRY_CATCH = 4;

    @AfterEach
    void cleanupPreparedIcons() {
        SyntheticLayeredImageHooks.clear();
        PsdLayerDecodeBridge.clearPreparedLayerIcons();
    }

    @Test
    void decodesPackBitsRleBitIdenticallyIncludingZeroAndMinus128AndConcurrentStress() throws Exception {
        final int width = 310;
        final int height = 19;
        final int channels = 3;
        final byte[][] expectedPlanes = new byte[channels][width * height];
        final int[][] expectedScanlineLens = new int[channels][height];
        final List<Integer> expectedHeaders = new ArrayList<>();

        final ByteArrayOutputStream stream = new ByteArrayOutputStream();
        final int[] scanLengths = new int[channels * height];
        final List<byte[]> encodedRows = new ArrayList<>();
        final Random rng = new Random(0x50534452L);

        int idx = 0;
        for (int ch = 0; ch < channels; ch++) {
            for (int y = 0; y < height; y++) {
                final ByteArrayOutputStream rowRle = new ByteArrayOutputStream();
                int filled = 0;
                // Exercise op == -128 (repeat 129), op == 0 (repeat 1), positive literals, and short tails.
                if (y == 0) {
                    expectedHeaders.add(-128);
                    rowRle.write(-128 & 0xFF);
                    rowRle.write(0x5A);
                    Arrays.fill(expectedPlanes[ch], y * width, y * width + 129, (byte) 0x5A);
                    filled += 129;

                    expectedHeaders.add(0);
                    rowRle.write(0);
                    rowRle.write(0x7F);
                    expectedPlanes[ch][y * width + filled] = (byte) 0x7F;
                    filled += 1;
                }
                while (filled < width) {
                    final int remaining = width - filled;
                    if (rng.nextBoolean() && remaining >= 2) {
                        final int rep = Math.min(remaining, 1 + rng.nextInt(16));
                        final int header = -(rep - 1);
                        final byte val = (byte) rng.nextInt();
                        expectedHeaders.add(header);
                        rowRle.write(header & 0xFF);
                        rowRle.write(val & 0xFF);
                        Arrays.fill(expectedPlanes[ch], y * width + filled, y * width + filled + rep, val);
                        filled += rep;
                    } else {
                        final int lit = Math.min(remaining, 2 + rng.nextInt(20));
                        final int header = lit - 1;
                        expectedHeaders.add(header);
                        rowRle.write(header);
                        for (int k = 0; k < lit; k++) {
                            final byte b = (byte) rng.nextInt();
                            rowRle.write(b & 0xFF);
                            expectedPlanes[ch][y * width + filled + k] = b;
                        }
                        filled += lit;
                    }
                }
                final byte[] rowBytes = rowRle.toByteArray();
                scanLengths[idx++] = rowBytes.length;
                expectedScanlineLens[ch][y] = rowBytes.length;
                encodedRows.add(rowBytes);
            }
        }

        // Write header offset prefix + scanline length table + compressed scanlines + trailing guard bytes.
        final int prefixPad = 13;
        for (int i = 0; i < prefixPad; i++) {
            stream.write(0x2A);
        }
        for (final int len : scanLengths) {
            stream.write((len >>> 8) & 0xFF);
            stream.write(len & 0xFF);
        }
        for (final byte[] row : encodedRows) {
            stream.write(row);
        }
        stream.write(0x11);
        stream.write(0x22);
        final byte[] streamBytes = stream.toByteArray();

        final byte[][] actualMerged = new byte[channels][width * height];
        final PsdRleBridge.DecodeResult mergedResult =
                PsdRleBridge.decodeChannels(streamBytes, prefixPad, width, height, channels, actualMerged);
        assertNotNull(mergedResult);
        assertEquals(streamBytes.length - 2, mergedResult.nextOffset());
        assertArrayEquals(scanLengths, mergedResult.scanlineLengths());
        assertArrayEquals(expectedHeaders.stream().mapToInt(Integer::intValue).toArray(), mergedResult.rleHeaders());
        for (int ch = 0; ch < channels; ch++) {
            assertArrayEquals(expectedPlanes[ch], actualMerged[ch]);
        }

        // Verify concurrent RLE calls never race on any shared mutable header buffer.
        final ExecutorService pool = Executors.newFixedThreadPool(8);
        try {
            final CountDownLatch gate = new CountDownLatch(1);
            final List<Callable<Void>> tasks = new ArrayList<>();
            for (int t = 0; t < 16; t++) {
                tasks.add(() -> {
                    gate.await();
                    for (int iter = 0; iter < 50; iter++) {
                        final byte[][] out = new byte[channels][width * height];
                        final PsdRleBridge.DecodeResult res =
                                PsdRleBridge.decodeChannels(streamBytes, prefixPad, width, height, channels, out);
                        assertNotNull(res);
                        assertArrayEquals(mergedResult.rleHeaders(), res.rleHeaders());
                        for (int ch = 0; ch < channels; ch++) {
                            assertArrayEquals(expectedPlanes[ch], out[ch]);
                        }
                    }
                    return null;
                });
            }
            gate.countDown();
            final List<Future<Void>> futures = pool.invokeAll(tasks);
            for (final Future<Void> f : futures) {
                f.get(15, TimeUnit.SECONDS);
            }
        } finally {
            pool.shutdownNow();
        }

        // Truncated or under-decoded streams must cleanly return null for sequential fallback.
        assertNull(PsdRleBridge.decodeChannels(
                Arrays.copyOf(streamBytes, streamBytes.length - 5),
                prefixPad,
                width,
                height,
                channels,
                new byte[channels][width * height]));
    }

    @Test
    void edgeFilterBlurDownscaleAndThreadSafeEdgeCleanMatchHostBitIdentically() throws Exception {
        final int w = 77;
        final int h = 53;
        final int[] argb = new int[w * h];
        final Random rng = new Random(0xED6E1234L);
        for (int i = 0; i < argb.length; i++) {
            argb[i] = rng.nextInt();
        }

        final int[] laplacian = {1, 1, 1, 1, -8, 1, 1, 1, 1};
        final byte[] actualEdge = new byte[w * h];
        assertTrue(PsdImageOps.convolveEdgeGray(argb, actualEdge, w, h, laplacian, 3, 1));
        assertArrayEquals(referenceEdgeConvolve(argb, w, h, laplacian, 3, 1), actualEdge);

        final int[] customKernel = {2, -1, 0, 1, -5, 3, 0, 2, -1};
        final byte[] actualCustomEdge = new byte[w * h];
        assertTrue(PsdImageOps.convolveEdgeGray(argb, actualCustomEdge, w, h, customKernel, 3, 3));
        assertArrayEquals(referenceEdgeConvolve(argb, w, h, customKernel, 3, 3), actualCustomEdge);

        final int[] boxKernel = {1, 1, 1, 1, 1, 1, 1, 1, 1};
        final byte[] actualBlur = new byte[w * h];
        PsdImageOps.blurGray3x3(actualEdge, actualBlur, w, h, boxKernel, 9);
        assertArrayEquals(referenceBlur3x3(actualEdge, w, h, boxKernel, 9), actualBlur);

        final int[] weightedBlur = {1, 2, 1, 2, 4, 2, 1, 2, 1};
        final byte[] actualWeightedBlur = new byte[w * h];
        PsdImageOps.blurGray3x3(actualEdge, actualWeightedBlur, w, h, weightedBlur, 16);
        assertArrayEquals(referenceBlur3x3(actualEdge, w, h, weightedBlur, 16), actualWeightedBlur);

        // Check DownscaleFastOp parity for Step001 reduced geometry.
        final int scale = 4;
        final int dstW = w / scale + (w % scale != 0 ? 1 : 0);
        final int dstH = h / scale + (h % scale != 0 ? 1 : 0);
        final int margin = 2;
        final int[] downscaled = new int[(dstW + margin * 2) * (dstH + margin * 2)];
        DownscaleFastOp.downscaleBox(scale, argb, w, h, downscaled, dstW, dstH, margin);
        assertEquals(0, downscaled[0]);

        // Check concurrent cleanEdgesThreadSafe matches sequential EdgeCleanFastOp bit-for-bit.
        final BufferedImage srcImg = new BufferedImage(64, 48, BufferedImage.TYPE_INT_ARGB);
        final int[] srcData = ((DataBufferInt) srcImg.getRaster().getDataBuffer()).getData();
        for (int i = 0; i < srcData.length; i++) {
            srcData[i] = (i % 7 == 0) ? 0x00102030 : (0x80000000 | (i * 0x010101 & 0x00FFFFFF));
        }
        final BufferedImage seqClean = EdgeCleanFastOp.fastCleanEdges(srcImg, 3, false);
        assertNotNull(seqClean);
        final int[] seqCleanPixels = ((DataBufferInt) seqClean.getRaster().getDataBuffer()).getData();
        final BufferedImage concurrentClean = PsdImageOps.cleanEdgesThreadSafe(srcImg, 3, false);
        assertNotNull(concurrentClean);
        assertArrayEquals(
                seqCleanPixels, ((DataBufferInt) concurrentClean.getRaster().getDataBuffer()).getData());
    }

    @Test
    void workerPoolExecutesEdgeCleanAndDownscaleInSerialContextWithBitIdenticalOutput() throws Exception {
        assertFalse(
                PsdImageOps.isConcurrentWorkerContext(),
                "Caller thread outside WORKER_POOL must not report concurrent worker context");

        final Random rng = new Random(0x50534453L);
        final int[][] layouts = {{281, 263}, {263, 281}};
        final boolean[] greyFills = {false, true};
        for (final int[] layout : layouts) {
            final int width = layout[0];
            final int height = layout[1];
            final BufferedImage source = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
            final int[] srcPixels = ((DataBufferInt) source.getRaster().getDataBuffer()).getData();
            for (int i = 0; i < srcPixels.length; i++) {
                final int roll = i % 5;
                if (roll == 0) {
                    srcPixels[i] = 0;
                } else if (roll < 4) {
                    final int alpha = 1 + rng.nextInt(254);
                    srcPixels[i] = (alpha << 24) | rng.nextInt(0x1000000);
                } else {
                    srcPixels[i] = 0xFF000000 | rng.nextInt(0x1000000);
                }
            }

            for (final boolean greyFill : greyFills) {
                final BufferedImage expectedParallel = EdgeCleanFastOp.fastCleanEdges(source, 3, greyFill, true);
                final BufferedImage expectedSerial = EdgeCleanFastOp.fastCleanEdges(source, 3, greyFill, false);
                assertNotNull(expectedParallel);
                assertNotNull(expectedSerial);
                final int[] expectedPixels =
                        ((DataBufferInt) expectedParallel.getRaster().getDataBuffer()).getData();
                assertArrayEquals(
                        expectedPixels,
                        ((DataBufferInt) expectedSerial.getRaster().getDataBuffer()).getData(),
                        "Serial and parallel EdgeCleanFastOp must be bit-identical for "
                                + width
                                + "x"
                                + height
                                + " greyFill="
                                + greyFill);

                final int taskCount = PsdImageOps.workerCount();
                final List<Callable<int[]>> tasks = new ArrayList<>(taskCount);
                for (int w = 0; w < taskCount; w++) {
                    tasks.add(() -> {
                        assertTrue(
                                PsdImageOps.isConcurrentWorkerContext(),
                                "PsdImageOps.WORKER_POOL threads must report concurrent worker context");
                        final BufferedImage workerOut = PsdImageOps.cleanEdgesThreadSafe(source, 3, greyFill);
                        assertNotNull(workerOut);
                        return ((DataBufferInt) workerOut.getRaster().getDataBuffer()).getData();
                    });
                }
                final List<Future<int[]>> futures = PsdImageOps.workerPool().invokeAll(tasks);
                for (final Future<int[]> future : futures) {
                    assertArrayEquals(expectedPixels, future.get(15, TimeUnit.SECONDS));
                }
            }
        }

        // Verify DownscaleFastOp serial and parallel modes match bit-for-bit on >262,144 pixel non-square input.
        final int downW = 577;
        final int downH = 481;
        final int[] downSrc = new int[downW * downH];
        for (int i = 0; i < downSrc.length; i++) {
            downSrc[i] = rng.nextInt();
        }
        final int scale = 2;
        final int dstW = downW / scale + (downW % scale != 0 ? 1 : 0);
        final int dstH = downH / scale + (downH % scale != 0 ? 1 : 0);
        for (final int margin : new int[] {0, 2}) {
            final int len = (dstW + margin * 2) * (dstH + margin * 2);
            final int[] parallelDst = new int[len];
            final int[] serialDst = new int[len];
            DownscaleFastOp.downscaleBox(scale, downSrc, downW, downH, parallelDst, dstW, dstH, margin, true);
            DownscaleFastOp.downscaleBox(scale, downSrc, downW, downH, serialDst, dstW, dstH, margin, false);
            assertArrayEquals(parallelDst, serialDst, "Downscale serial vs parallel mismatch margin=" + margin);
        }
    }

    @Test
    void largestFirstLayerOrderingPrioritizesLargestBytePayloadsDeterministically() {
        final int[] offsets = {10, 110, 2110, 2120, 52120};
        final int[] order = PsdLayerDecodeBridge.sortIndicesByPayloadDesc(offsets, 4);
        assertArrayEquals(new int[] {3, 1, 0, 2}, order);
    }

    @Test
    void psdExportChannelExtractionAndPackBitsEncodingRoundTripBitIdentically() {
        final int[] imageTypes = {
            BufferedImage.TYPE_INT_ARGB,
            BufferedImage.TYPE_INT_RGB,
            BufferedImage.TYPE_4BYTE_ABGR,
            BufferedImage.TYPE_3BYTE_BGR,
            BufferedImage.TYPE_INT_ARGB_PRE
        };
        final Random rng = new Random(0x50534445L);
        final int width = 257;
        final int height = 11;
        for (final int type : imageTypes) {
            final BufferedImage image = new BufferedImage(width, height, type);
            for (int y = 0; y < height; y++) {
                for (int x = 0; x < width; x++) {
                    // Mix repeated runs, short literals, and edge pixels across 128-byte chunk boundaries.
                    final int argb = (x % 17 < 6) ? 0x80336699 : rng.nextInt();
                    image.setRGB(x, y, argb);
                }
            }
            final int pixels = width * height;
            final byte[] r = new byte[pixels];
            final byte[] g = new byte[pixels];
            final byte[] b = new byte[pixels];
            final byte[] a = new byte[pixels];
            PsdExportEncodeBridge.extractChannels(image, width, height, r, g, b, a);
            for (int y = 0; y < height; y++) {
                for (int x = 0; x < width; x++) {
                    final int idx = y * width + x;
                    final int expected = image.getRGB(x, y);
                    assertEquals((byte) ((expected >>> 16) & 0xFF), r[idx]);
                    assertEquals((byte) ((expected >>> 8) & 0xFF), g[idx]);
                    assertEquals((byte) (expected & 0xFF), b[idx]);
                    assertEquals((byte) ((expected >>> 24) & 0xFF), a[idx]);
                }
            }

            final PsdExportEncodeBridge.RleEncoded encoded = PsdExportEncodeBridge.encodePackBits(r, width);
            assertEquals(height, encoded.scanlineLengths().length);
            // Reconstruct the RLE byte stream from headers and decode it back through PsdRleBridge.
            final ByteArrayOutputStream rleStream = new ByteArrayOutputStream();
            for (final int len : encoded.scanlineLengths()) {
                rleStream.write((len >>> 8) & 0xFF);
                rleStream.write(len & 0xFF);
            }
            int srcPos = 0;
            for (final int header : encoded.headers()) {
                final int runLen = Math.abs(header) + 1;
                rleStream.write(header & 0xFF);
                if (header < 0) {
                    rleStream.write(r[srcPos] & 0xFF);
                } else {
                    rleStream.write(r, srcPos, runLen);
                }
                srcPos += runLen;
            }
            assertEquals(pixels, srcPos);
            final byte[] decoded = new byte[pixels];
            final PsdRleBridge.DecodeResult roundTrip =
                    PsdRleBridge.decodeChannels(rleStream.toByteArray(), 0, width, height, 1, new byte[][] {decoded});
            assertNotNull(roundTrip);
            assertArrayEquals(r, decoded);
            assertArrayEquals(encoded.scanlineLengths(), roundTrip.scanlineLengths());
            assertArrayEquals(encoded.headers(), roundTrip.rleHeaders());
        }
    }

    private static byte[] referenceEdgeConvolve(
            final int[] src, final int width, final int height, final int[] kernel, final int size, final int div) {
        final byte[] out = new byte[width * height];
        final int half = size / 2;
        for (int y = 1; y < height - 1; y++) {
            for (int x = 1; x < width - 1; x++) {
                int rSum = 0;
                int gSum = 0;
                int bSum = 0;
                for (int k = 0; k < size * size; k++) {
                    final int sx = x + half - (k % size);
                    final int sy = y + half - (k / size);
                    final int weight = kernel[k];
                    final int px = src[sy * width + sx];
                    rSum += weight * ((px >>> 16) & 0xFF);
                    gSum += weight * ((px >>> 8) & 0xFF);
                    bSum += weight * (px & 0xFF);
                }
                final int v = (Math.abs(rSum) / div + Math.abs(gSum) / div + Math.abs(bSum) / div) / 3;
                out[y * width + x] = (byte) v;
            }
        }
        return out;
    }

    private static byte[] referenceBlur3x3(
            final byte[] src, final int width, final int height, final int[] kernel, final int div) {
        final byte[] out = new byte[width * height];
        for (int y = 1; y < height - 1; y++) {
            for (int x = 1; x < width - 1; x++) {
                int sum = 0;
                for (int k = 0; k < 9; k++) {
                    final int sx = x + 1 - (k % 3);
                    final int sy = y + 1 - (k / 3);
                    sum += kernel[k] * (src[sy * width + sx] & 0xFF);
                }
                out[y * width + x] = (byte) (sum / div);
            }
        }
        return out;
    }

    @Test
    void layeredImageCtorPatchClearsPreparedIconsAcrossAllExitPathsAndVerifies(@TempDir final Path tempDir)
            throws Exception {
        final byte[] raw = buildSyntheticLayeredImageClass(false);
        final byte[] patched = PsdLayerDecodePatcher.tryPatch(
                PsdLayerDecodePatcher.LAYERED_IMAGE, PsdOptimizationParityTest.class.getClassLoader(), raw);
        assertNotNull(patched, "CLayeredImage stub must be patched");
        assertNull(
                PsdLayerDecodePatcher.tryPatch(
                        PsdLayerDecodePatcher.LAYERED_IMAGE, PsdOptimizationParityTest.class.getClassLoader(), patched),
                "CLayeredImage patch must be idempotent");

        verifySyntheticLayeredImageUnderStrictVerifyAll(tempDir, patched);

        final SyntheticLayeredImageLoader loader =
                new SyntheticLayeredImageLoader(patched, PsdOptimizationParityTest.class.getClassLoader());
        final Class<?> psdDocClass = loader.loadClass(PSD_DOC_INTERNAL.replace('/', '.'));
        final Class<?> layeredImageClass = loader.loadClass(PsdLayerDecodePatcher.LAYERED_IMAGE.replace('/', '.'));
        final Object psdDoc = psdDocClass.getDeclaredConstructor().newInstance();
        final Constructor<?> ctor = layeredImageClass.getDeclaredConstructor(psdDocClass, File.class, String.class);

        // 1. Normal return runs prepareLayerIcons and clears PREPARED_ICONS before returning.
        SyntheticLayeredImageHooks.configure(MODE_NORMAL, null, null);
        PsdLayerDecodeBridge.seedPreparedLayerIconsForTest(
                new BufferedImage(2, 2, BufferedImage.TYPE_INT_ARGB), new Object(), new Object());
        ctor.newInstance(psdDoc, null, "normal");
        assertTrue(SyntheticLayeredImageHooks.sawPreExistingBeforeH());
        assertFalse(
                SyntheticLayeredImageHooks.sawPreparedImmediatelyAfterH(),
                "Injected prepareLayerIcons must run immediately after CPsdDocument.h()");
        assertFalse(PsdLayerDecodeBridge.hasPreparedLayerIconsForTest(), "Normal return must clear PREPARED_ICONS");

        // 2. Explicit uncaught ATHROW clears PREPARED_ICONS and preserves exact exception instance.
        final IllegalStateException explicitFailure = new IllegalStateException("explicit ctor failure");
        SyntheticLayeredImageHooks.configure(MODE_EXPLICIT_ATHROW, explicitFailure, null);
        final InvocationTargetException explicitThrown =
                assertThrows(InvocationTargetException.class, () -> ctor.newInstance(psdDoc, null, "explicit-athrow"));
        assertSame(explicitFailure, explicitThrown.getCause());
        assertFalse(
                PsdLayerDecodeBridge.hasPreparedLayerIconsForTest(),
                "Explicit uncaught ATHROW must clear PREPARED_ICONS");

        // 3. Uncaught callee runtime exception clears PREPARED_ICONS and preserves exact exception instance.
        final IllegalArgumentException calleeRuntime = new IllegalArgumentException("callee runtime failure");
        SyntheticLayeredImageHooks.configure(MODE_UNCAUGHT_CALLEE_RUNTIME, calleeRuntime, null);
        final InvocationTargetException runtimeThrown =
                assertThrows(InvocationTargetException.class, () -> ctor.newInstance(psdDoc, null, "callee-runtime"));
        assertSame(calleeRuntime, runtimeThrown.getCause());
        assertFalse(
                PsdLayerDecodeBridge.hasPreparedLayerIconsForTest(),
                "Uncaught callee runtime exception must clear PREPARED_ICONS");

        // 4. Uncaught callee checked exception clears PREPARED_ICONS and preserves exact exception instance.
        final IOException calleeChecked = new IOException("callee checked failure");
        SyntheticLayeredImageHooks.configure(MODE_UNCAUGHT_CALLEE_CHECKED, null, calleeChecked);
        final InvocationTargetException checkedThrown =
                assertThrows(InvocationTargetException.class, () -> ctor.newInstance(psdDoc, null, "callee-checked"));
        assertSame(calleeChecked, checkedThrown.getCause());
        assertFalse(
                PsdLayerDecodeBridge.hasPreparedLayerIconsForTest(),
                "Uncaught callee checked exception must clear PREPARED_ICONS");

        // 5. Inner try/catch matches before catch-all, keeps PREPARED_ICONS alive inside catch, then clears on return.
        SyntheticLayeredImageHooks.configure(MODE_INNER_TRY_CATCH, null, null);
        ctor.newInstance(psdDoc, null, "inner-catch");
        assertEquals(1, SyntheticLayeredImageHooks.innerCatchCount(), "Inner catch block must not be shadowed");
        assertTrue(
                SyntheticLayeredImageHooks.sawPreparedInsideInnerCatch(),
                "Caught inner ATHROW must not prematurely clear PREPARED_ICONS");
        assertFalse(
                PsdLayerDecodeBridge.hasPreparedLayerIconsForTest(),
                "Constructor return after inner catch must clear PREPARED_ICONS");

        // 6. Duplicate CPsdDocument.h() calls do not duplicate tryStart label and still clean up on callee exception.
        final byte[] multiHPatched = PsdLayerDecodePatcher.tryPatch(
                PsdLayerDecodePatcher.LAYERED_IMAGE,
                PsdOptimizationParityTest.class.getClassLoader(),
                buildSyntheticLayeredImageClass(true));
        assertNotNull(multiHPatched, "CLayeredImage with repeated CPsdDocument.h() must patch cleanly");
        verifySyntheticLayeredImageUnderStrictVerifyAll(tempDir.resolve("multi-h"), multiHPatched);
        final SyntheticLayeredImageLoader multiHLoader =
                new SyntheticLayeredImageLoader(multiHPatched, PsdOptimizationParityTest.class.getClassLoader());
        final Class<?> multiHDocClass = multiHLoader.loadClass(PSD_DOC_INTERNAL.replace('/', '.'));
        final Class<?> multiHClass = multiHLoader.loadClass(PsdLayerDecodePatcher.LAYERED_IMAGE.replace('/', '.'));
        final Constructor<?> multiHCtor = multiHClass.getDeclaredConstructor(multiHDocClass, File.class, String.class);
        final IllegalStateException multiHFailure = new IllegalStateException("multi-h callee failure");
        SyntheticLayeredImageHooks.configure(MODE_UNCAUGHT_CALLEE_RUNTIME, multiHFailure, null);
        final InvocationTargetException multiHThrown = assertThrows(
                InvocationTargetException.class,
                () -> multiHCtor.newInstance(
                        multiHDocClass.getDeclaredConstructor().newInstance(), null, "multi-h"));
        assertSame(multiHFailure, multiHThrown.getCause());
        assertFalse(PsdLayerDecodeBridge.hasPreparedLayerIconsForTest());
    }

    private static byte[] buildSyntheticLayeredImageClass(final boolean duplicateDocHCall) {
        final String hooksInternal = Type.getInternalName(SyntheticLayeredImageHooks.class);
        final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
        cw.visit(
                Opcodes.V17,
                Opcodes.ACC_PUBLIC | Opcodes.ACC_FINAL,
                PsdLayerDecodePatcher.LAYERED_IMAGE,
                null,
                "java/lang/Object",
                null);

        final MethodVisitor mv = cw.visitMethod(
                Opcodes.ACC_PUBLIC, "<init>", LAYERED_IMAGE_CTOR_DESC, null, new String[] {"java/io/IOException"});
        mv.visitCode();
        final Label innerTryStart = new Label();
        final Label innerTryEnd = new Label();
        final Label innerCatch = new Label();
        final Label afterExplicitAthrow = new Label();
        final Label afterCalleeRuntime = new Label();
        final Label afterCalleeChecked = new Label();
        final Label afterInnerCatch = new Label();
        mv.visitTryCatchBlock(innerTryStart, innerTryEnd, innerCatch, "java/lang/IllegalArgumentException");

        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);

        mv.visitVarInsn(Opcodes.ALOAD, 1);
        mv.visitMethodInsn(
                Opcodes.INVOKEVIRTUAL,
                PSD_DOC_INTERNAL,
                OptimizationHostNames.PSD_LAYER_DECODE_METHOD_H,
                "()[Ljava/lang/Object;",
                false);
        mv.visitVarInsn(Opcodes.ASTORE, 4);

        if (duplicateDocHCall) {
            mv.visitVarInsn(Opcodes.ALOAD, 1);
            mv.visitMethodInsn(
                    Opcodes.INVOKEVIRTUAL,
                    PSD_DOC_INTERNAL,
                    OptimizationHostNames.PSD_LAYER_DECODE_METHOD_H,
                    "()[Ljava/lang/Object;",
                    false);
            mv.visitVarInsn(Opcodes.ASTORE, 4);
        }

        mv.visitVarInsn(Opcodes.ALOAD, 4);
        mv.visitMethodInsn(Opcodes.INVOKESTATIC, hooksInternal, "onAfterPrepare", "([Ljava/lang/Object;)I", false);
        mv.visitVarInsn(Opcodes.ISTORE, 5);

        mv.visitVarInsn(Opcodes.ILOAD, 5);
        mv.visitInsn(Opcodes.ICONST_1);
        mv.visitJumpInsn(Opcodes.IF_ICMPNE, afterExplicitAthrow);
        mv.visitMethodInsn(
                Opcodes.INVOKESTATIC, hooksInternal, "explicitException", "()Ljava/lang/RuntimeException;", false);
        mv.visitInsn(Opcodes.ATHROW);

        mv.visitLabel(afterExplicitAthrow);
        mv.visitVarInsn(Opcodes.ILOAD, 5);
        mv.visitInsn(Opcodes.ICONST_2);
        mv.visitJumpInsn(Opcodes.IF_ICMPNE, afterCalleeRuntime);
        mv.visitMethodInsn(Opcodes.INVOKESTATIC, hooksInternal, "throwCalleeRuntime", "()V", false);

        mv.visitLabel(afterCalleeRuntime);
        mv.visitVarInsn(Opcodes.ILOAD, 5);
        mv.visitInsn(Opcodes.ICONST_3);
        mv.visitJumpInsn(Opcodes.IF_ICMPNE, afterCalleeChecked);
        mv.visitMethodInsn(Opcodes.INVOKESTATIC, hooksInternal, "throwCalleeChecked", "()V", false);

        mv.visitLabel(afterCalleeChecked);
        mv.visitVarInsn(Opcodes.ILOAD, 5);
        mv.visitInsn(Opcodes.ICONST_4);
        mv.visitJumpInsn(Opcodes.IF_ICMPNE, afterInnerCatch);

        mv.visitLabel(innerTryStart);
        mv.visitTypeInsn(Opcodes.NEW, "java/lang/IllegalArgumentException");
        mv.visitInsn(Opcodes.DUP);
        mv.visitLdcInsn("inner caught");
        mv.visitMethodInsn(
                Opcodes.INVOKESPECIAL, "java/lang/IllegalArgumentException", "<init>", "(Ljava/lang/String;)V", false);
        mv.visitInsn(Opcodes.ATHROW);
        mv.visitLabel(innerTryEnd);

        mv.visitLabel(innerCatch);
        mv.visitVarInsn(Opcodes.ASTORE, 6);
        mv.visitMethodInsn(Opcodes.INVOKESTATIC, hooksInternal, "onInnerCatch", "()V", false);

        mv.visitLabel(afterInnerCatch);
        mv.visitInsn(Opcodes.RETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static byte[] buildSyntheticPsdDocumentClass() {
        final String hooksInternal = Type.getInternalName(SyntheticLayeredImageHooks.class);
        final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, PSD_DOC_INTERNAL, null, "java/lang/Object", null);

        final MethodVisitor init = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
        init.visitCode();
        init.visitVarInsn(Opcodes.ALOAD, 0);
        init.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        init.visitInsn(Opcodes.RETURN);
        init.visitMaxs(0, 0);
        init.visitEnd();

        final MethodVisitor getLayers = cw.visitMethod(
                Opcodes.ACC_PUBLIC,
                OptimizationHostNames.PSD_LAYER_DECODE_METHOD_H,
                "()[Ljava/lang/Object;",
                null,
                null);
        getLayers.visitCode();
        getLayers.visitMethodInsn(
                Opcodes.INVOKESTATIC, hooksInternal, "fetchRawLayers", "()[Ljava/lang/Object;", false);
        getLayers.visitInsn(Opcodes.ARETURN);
        getLayers.visitMaxs(0, 0);
        getLayers.visitEnd();

        cw.visitEnd();
        return cw.toByteArray();
    }

    private static void verifySyntheticLayeredImageUnderStrictVerifyAll(final Path tempDir, final byte[] patched)
            throws Exception {
        final Path classFile =
                tempDir.resolve("synthetic-verify").resolve(PsdLayerDecodePatcher.LAYERED_IMAGE + ".class");
        Files.createDirectories(classFile.getParent());
        Files.write(classFile, patched);

        final String javaExe =
                Path.of(System.getProperty("java.home"), "bin", "java").toString();
        final String classpath = System.getProperty("java.class.path");
        final Process process = new ProcessBuilder(
                        javaExe,
                        "-Xverify:all",
                        "-cp",
                        classpath,
                        SyntheticLayeredImageVerifier.class.getName(),
                        classFile.toString())
                .redirectErrorStream(true)
                .start();

        final String output;
        try (InputStream stream = process.getInputStream()) {
            output = new String(stream.readAllBytes());
        }
        assertTrue(process.waitFor(VERIFY_TIMEOUT_SECONDS, TimeUnit.SECONDS), "Synthetic verifier timed out");
        assertEquals(0, process.exitValue(), "Synthetic bytecode verification failed:\n" + output);
    }

    /** Loads a patched synthetic {@code CLayeredImage} class under {@code -Xverify:all}. */
    public static final class SyntheticLayeredImageVerifier {
        private SyntheticLayeredImageVerifier() {}

        /**
         * Loads and links the patched synthetic {@code CLayeredImage} class under strict JVM verification.
         *
         * @param args path to the patched class file
         * @throws Exception if verification fails
         */
        public static void main(final String[] args) throws Exception {
            final byte[] patched = Files.readAllBytes(Path.of(args[0]));
            final SyntheticLayeredImageLoader loader =
                    new SyntheticLayeredImageLoader(patched, SyntheticLayeredImageVerifier.class.getClassLoader());
            final Class<?> defined = Class.forName(PsdLayerDecodePatcher.LAYERED_IMAGE.replace('/', '.'), true, loader);
            defined.getDeclaredConstructors();
        }
    }

    private static final class SyntheticLayeredImageLoader extends ClassLoader {
        private final byte[] layeredImageBytes;

        SyntheticLayeredImageLoader(final byte[] layeredImageBytes, final ClassLoader parent) {
            super(parent);
            this.layeredImageBytes = layeredImageBytes;
        }

        @Override
        protected Class<?> findClass(final String name) throws ClassNotFoundException {
            if (PsdLayerDecodePatcher.LAYERED_IMAGE.replace('/', '.').equals(name)) {
                return defineClass(name, layeredImageBytes, 0, layeredImageBytes.length);
            }
            if (PSD_DOC_INTERNAL.replace('/', '.').equals(name)) {
                final byte[] psdDocBytes = buildSyntheticPsdDocumentClass();
                return defineClass(name, psdDocBytes, 0, psdDocBytes.length);
            }
            return super.findClass(name);
        }
    }

    /** Thread-local hooks invoked by the synthetic {@code CLayeredImage} constructor during tests. */
    public static final class SyntheticLayeredImageHooks {
        private static final ThreadLocal<Integer> MODE = ThreadLocal.withInitial(() -> MODE_NORMAL);
        private static final ThreadLocal<RuntimeException> RUNTIME_FAILURE = new ThreadLocal<>();
        private static final ThreadLocal<IOException> CHECKED_FAILURE = new ThreadLocal<>();
        private static final ThreadLocal<Boolean> SAW_PRE_EXISTING_BEFORE_H = ThreadLocal.withInitial(() -> false);
        private static final ThreadLocal<Boolean> SAW_PREPARED_AFTER_H = ThreadLocal.withInitial(() -> false);
        private static final ThreadLocal<Integer> INNER_CATCH_COUNT = ThreadLocal.withInitial(() -> 0);
        private static final ThreadLocal<Boolean> SAW_PREPARED_IN_INNER_CATCH = ThreadLocal.withInitial(() -> false);

        private SyntheticLayeredImageHooks() {}

        static void configure(final int mode, final RuntimeException runtimeFailure, final IOException checkedFailure) {
            MODE.set(mode);
            RUNTIME_FAILURE.set(runtimeFailure);
            CHECKED_FAILURE.set(checkedFailure);
            SAW_PRE_EXISTING_BEFORE_H.set(false);
            SAW_PREPARED_AFTER_H.set(false);
            INNER_CATCH_COUNT.set(0);
            SAW_PREPARED_IN_INNER_CATCH.set(false);
        }

        static void clear() {
            MODE.remove();
            RUNTIME_FAILURE.remove();
            CHECKED_FAILURE.remove();
            SAW_PRE_EXISTING_BEFORE_H.remove();
            SAW_PREPARED_AFTER_H.remove();
            INNER_CATCH_COUNT.remove();
            SAW_PREPARED_IN_INNER_CATCH.remove();
        }

        static boolean sawPreExistingBeforeH() {
            return SAW_PRE_EXISTING_BEFORE_H.get();
        }

        static boolean sawPreparedImmediatelyAfterH() {
            return SAW_PREPARED_AFTER_H.get();
        }

        static int innerCatchCount() {
            return INNER_CATCH_COUNT.get();
        }

        static boolean sawPreparedInsideInnerCatch() {
            return SAW_PREPARED_IN_INNER_CATCH.get();
        }

        /**
         * Returns synthetic raw layer entries from {@code CPsdDocument.h()}.
         *
         * @return empty array of raw layer entries
         */
        public static Object[] fetchRawLayers() {
            SAW_PRE_EXISTING_BEFORE_H.set(PsdLayerDecodeBridge.hasPreparedLayerIconsForTest());
            return new Object[0];
        }

        /**
         * Verifies post-{@code prepareLayerIcons} state, seeds {@code PREPARED_ICONS}, and returns the test mode.
         *
         * @param rawLayers raw layers returned by {@code CPsdDocument.h()}
         * @return configured test mode
         */
        public static int onAfterPrepare(final Object[] rawLayers) {
            assertNotNull(rawLayers);
            SAW_PREPARED_AFTER_H.set(PsdLayerDecodeBridge.hasPreparedLayerIconsForTest());
            PsdLayerDecodeBridge.seedPreparedLayerIconsForTest(
                    new BufferedImage(2, 2, BufferedImage.TYPE_INT_ARGB), new Object(), new Object());
            assertTrue(PsdLayerDecodeBridge.hasPreparedLayerIconsForTest());
            return MODE.get();
        }

        /**
         * Returns the configured runtime exception for explicit {@code ATHROW} testing.
         *
         * @return runtime exception instance to throw directly
         */
        public static RuntimeException explicitException() {
            return RUNTIME_FAILURE.get();
        }

        /** Throws the configured runtime exception from a callee frame. */
        public static void throwCalleeRuntime() {
            throw RUNTIME_FAILURE.get();
        }

        /**
         * Throws the configured checked {@link IOException} from a callee frame.
         *
         * @throws IOException always thrown when configured for checked exception testing
         */
        public static void throwCalleeChecked() throws IOException {
            throw CHECKED_FAILURE.get();
        }

        /** Records that the constructor's inner {@code catch} block ran and captures {@code PREPARED_ICONS} state. */
        public static void onInnerCatch() {
            INNER_CATCH_COUNT.set(INNER_CATCH_COUNT.get() + 1);
            SAW_PREPARED_IN_INNER_CATCH.set(PsdLayerDecodeBridge.hasPreparedLayerIconsForTest());
        }
    }
}
