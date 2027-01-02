package dev.turboism.adapter.cubism.optimization.modelopen;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.optimization.GlFrameLifecycleHooks;
import dev.turboism.adapter.cubism.optimization.OptimizationProperties;
import dev.turboism.adapter.cubism.optimization.deferred.DeferredGlErrorCheckTransformer;
import dev.turboism.adapter.cubism.optimization.modelopen.glstate.DirectTextureGlStateCache;
import java.awt.AlphaComposite;
import java.awt.Graphics2D;
import java.awt.Transparency;
import java.awt.color.ColorSpace;
import java.awt.image.BufferedImage;
import java.awt.image.ComponentColorModel;
import java.awt.image.DataBuffer;
import java.awt.image.DataBufferByte;
import java.awt.image.DataBufferInt;
import java.awt.image.Raster;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.AbstractExecutorService;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BiConsumer;
import org.junit.jupiter.api.Test;

public final class DirectTextureUploadParityTest {

    @Test
    void packsArgbAbgrAndPremulExhaustivelyIncludingPaddingAndFlipY() {
        for (final int type :
                new int[] {BufferedImage.TYPE_INT_ARGB, BufferedImage.TYPE_4BYTE_ABGR, BufferedImage.TYPE_INT_ARGB_PRE
                }) {
            final BufferedImage src = new BufferedImage(128, 64, type);
            for (int y = 0; y < src.getHeight(); y++) {
                final int a = (y * 4) & 0xFF;
                for (int x = 0; x < src.getWidth(); x++) {
                    final int r = (x * 2) & 0xFF;
                    final int g = (x * 13 + y * 7) & 0xFF;
                    final int b = (x * 29 + 11) & 0xFF;
                    if (type == BufferedImage.TYPE_INT_ARGB_PRE) {
                        final int pr = (r * a + 127) / 255;
                        final int pg = (g * a + 127) / 255;
                        final int pb = (b * a + 127) / 255;
                        ((DataBufferInt) src.getRaster().getDataBuffer()).getData()[y * src.getWidth() + x] =
                                (a << 24) | (pr << 16) | (pg << 8) | pb;
                    } else {
                        src.setRGB(x, y, (a << 24) | (r << 16) | (g << 8) | b);
                    }
                }
            }

            final int dstW = 160;
            final int dstH = 96;
            final ByteBuffer direct = ByteBuffer.allocateDirect(dstW * dstH * 4);
            assertTrue(DirectTextureUploadBridge.packRgbaPremultiplied(src, dstW, dstH, false, direct));
            final byte[] actual = new byte[dstW * dstH * 4];
            direct.get(actual);
            assertArrayEquals(referencePremulRgba(src, dstW, dstH, false), actual);

            direct.clear();
            assertTrue(DirectTextureUploadBridge.packRgbaPremultiplied(
                    src, src.getWidth(), src.getHeight(), true, direct));
            final byte[] actualFlipped = new byte[src.getWidth() * src.getHeight() * 4];
            direct.get(actualFlipped);
            assertArrayEquals(referencePremulRgba(src, src.getWidth(), src.getHeight(), true), actualFlipped);
        }
    }

    @Test
    void handlesSubimageOffsetsAndRejectsUnsupportedColorSpaces() {
        final BufferedImage parent = new BufferedImage(47, 39, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < parent.getHeight(); y++) {
            for (int x = 0; x < parent.getWidth(); x++) {
                parent.setRGB(x, y, ((x + y * 5) & 0xFF) << 24 | ((x * 19) & 0xFF) << 16 | (y * 9) & 0xFF);
            }
        }
        final BufferedImage sub = parent.getSubimage(7, 5, 29, 23);
        final int dstW = 32;
        final int dstH = 32;
        final ByteBuffer out = ByteBuffer.allocateDirect(dstW * dstH * 4);
        assertTrue(DirectTextureUploadBridge.packRgbaPremultiplied(sub, dstW, dstH, false, out));
        final byte[] actual = new byte[dstW * dstH * 4];
        out.get(actual);
        assertArrayEquals(referencePremulRgba(sub, dstW, dstH, false), actual);

        final BufferedImage gray = new BufferedImage(16, 16, BufferedImage.TYPE_BYTE_GRAY);
        assertFalse(DirectTextureUploadBridge.packRgbaPremultiplied(
                gray, 16, 16, false, ByteBuffer.allocateDirect(16 * 16 * 4)));
        assertEquals(0L, DirectTextureUploadBridge.tryUploadFlagged(new Object(), new Object(), gray, false, false));
    }

    @Test
    void fastAbgrAndBgrConversionMatchesJava2dDrawImageBitIdentically() {
        final BufferedImage abgrParent = new BufferedImage(40, 30, BufferedImage.TYPE_4BYTE_ABGR);
        for (int y = 0; y < abgrParent.getHeight(); y++) {
            for (int x = 0; x < abgrParent.getWidth(); x++) {
                abgrParent.setRGB(
                        x, y, ((y * 17) & 0xFF) << 24 | ((x * 23) & 0xFF) << 16 | ((x ^ y) & 0xFF) << 8 | 0x5A);
            }
        }
        final BufferedImage abgrSub = abgrParent.getSubimage(5, 3, 27, 21);
        final int[] refAbgr = drawReferenceArgb(abgrSub);
        final BufferedImage fastAbgr = ImageDecodeBridge.tryConvertToIntArgb(abgrSub, BufferedImage.TYPE_INT_ARGB);
        assertNotNull(fastAbgr);
        assertEquals(BufferedImage.TYPE_INT_ARGB, fastAbgr.getType());
        assertArrayEquals(refAbgr, fastAbgr.getRGB(0, 0, 27, 21, null, 0, 27));

        final BufferedImage bgr = new BufferedImage(33, 19, BufferedImage.TYPE_3BYTE_BGR);
        for (int y = 0; y < bgr.getHeight(); y++) {
            for (int x = 0; x < bgr.getWidth(); x++) {
                bgr.setRGB(x, y, 0xFF000000 | ((x * 11) & 0xFF) << 16 | ((y * 17) & 0xFF) << 8 | ((x + y) & 0xFF));
            }
        }
        final int[] refBgr = drawReferenceArgb(bgr);
        final BufferedImage fastBgr = ImageDecodeBridge.tryConvertToIntArgb(bgr, BufferedImage.TYPE_INT_ARGB);
        assertNotNull(fastBgr);
        assertArrayEquals(refBgr, fastBgr.getRGB(0, 0, 33, 19, null, 0, 33));

        // Non-sRGB / gray falls back cleanly.
        assertNull(ImageDecodeBridge.tryConvertToIntArgb(
                new BufferedImage(8, 8, BufferedImage.TYPE_BYTE_GRAY), BufferedImage.TYPE_INT_ARGB));
    }

    @Test
    void stripedGl3UploadHandles8192SquareFlipYAndAlignedPaddingWithoutOversizedAllocations() throws Exception {
        DirectTextureUploadBridge.clearTransientFallbackBuffer();
        final FakeJoglEnv env = FakeJoglEnv.create(true);
        final long oversizedBefore = DirectTextureUploadBridge.oversizedDirectAllocationCount();
        final long stripedBefore = DirectTextureUploadBridge.stripedGl3UploadCount();

        // 8192 x 8192 = 256 MiB (> 64 MiB): must upload in 2048-row (64 MiB) strips with 0 oversized allocations.
        final BufferedImage img8k = new BufferedImage(8192, 8192, BufferedImage.TYPE_INT_ARGB);
        final int[] raw8k = ((DataBufferInt) img8k.getRaster().getDataBuffer()).getData();
        raw8k[0] = 0x80FF4020; // row 0 col 0
        raw8k[2048 * 8192 + 5] = 0xC02080FF; // strip boundary row 2048
        raw8k[8191 * 8192 + 8191] = 0xFF123456; // bottom-right pixel

        env.resetRecording(4, 17, 3, 5);
        final long packed = DirectTextureUploadBridge.tryUploadFlagged(env.shader, env.gl3, img8k, true, false);
        assertEquals(1L, packed & 1L);
        final int texId = (int) (packed >>> 32);
        assertTrue(texId > 0);
        assertEquals(stripedBefore + 1L, DirectTextureUploadBridge.stripedGl3UploadCount());
        assertEquals(oversizedBefore, DirectTextureUploadBridge.oversizedDirectAllocationCount());
        assertFalse(DirectTextureUploadBridge.hasTransientFallbackBuffer());
        assertEquals(4, env.subImages.size());
        assertEquals(List.of(0, 2048, 4096, 6144), env.subImageYOffsets);
        assertEquals(List.of(2048, 2048, 2048, 2048), env.subImageHeights);
        assertEquals(List.of(8192 * 8192 * 4L), env.allocSizes);
        // Unpack state must be restored to prior non-default values.
        assertEquals(4, env.unpackAlignment);
        assertEquals(17, env.unpackRowLength);
        assertEquals(3, env.unpackSkipRows);
        assertEquals(5, env.unpackSkipPixels);
        assertEquals(DirectTextureUploadBridge.GL_LINEAR_MIPMAP_LINEAR, env.minFilter);
        assertEquals(DirectTextureUploadBridge.GL_LINEAR, env.magFilter);
        assertEquals(DirectTextureUploadBridge.GL_CLAMP_TO_EDGE, env.wrapS);
        assertEquals(DirectTextureUploadBridge.GL_CLAMP_TO_EDGE, env.wrapT);
        assertTrue(env.mipmapGenerated);
        assertEquals(texId, env.boundTexture);

        // Verify flipY=true + bottom/right zero-padding parity across strip boundary (> 64 MiB: 4800x3600 = 69.12 MiB).
        final BufferedImage flippedSrc = new BufferedImage(4800, 3600, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < flippedSrc.getHeight(); y++) {
            final int a = (y * 13 + 7) & 0xFF;
            for (int x = 0; x < flippedSrc.getWidth(); x += 17) {
                flippedSrc.setRGB(x, y, (a << 24) | ((x * 5) & 0xFF) << 16 | ((y * 3) & 0xFF) << 8 | ((x + y) & 0xFF));
            }
        }
        env.resetRecording(1, 0, 0, 0);
        final long flipPacked =
                DirectTextureUploadBridge.tryUploadFlagged(env.shader, env.gl3, flippedSrc, false, true);
        assertEquals(1L, flipPacked & 1L);
        assertEquals(oversizedBefore, DirectTextureUploadBridge.oversizedDirectAllocationCount());
        assertArrayEquals(
                referencePremulRgba(flippedSrc, 4800, 3600, true), reassembleStrips(env.subImages, 4800, 3600));

        // Also verify tryUploadMipmapAligned padding (>64 MiB: 4801x3601 aligned to 16 -> 4816x3616 = 69.6 MiB).
        final BufferedImage mipSrc = new BufferedImage(4801, 3601, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < 3601; y += 7) {
            mipSrc.setRGB(0, y, 0xA0306090);
            mipSrc.setRGB(4800, y, 0xFF102030);
        }
        env.resetRecording(1, 0, 0, 0);
        final int[] alignOut = new int[3];
        assertTrue(DirectTextureUploadBridge.tryUploadMipmapAligned(
                env.shader, env.gl3, mipSrc, BufferedImage.TYPE_INT_ARGB, 16, alignOut));
        assertEquals(4816, alignOut[1]);
        assertEquals(3616, alignOut[2]);
        assertEquals(oversizedBefore, DirectTextureUploadBridge.oversizedDirectAllocationCount());
        assertArrayEquals(referencePremulRgba(mipSrc, 4816, 3616, false), reassembleStrips(env.subImages, 4816, 3616));
    }

    @Test
    void stripedGl3ExceptionCleansTextureAndNonGl3FallbackReusesThenClearsSoftRef() throws Exception {
        DirectTextureUploadBridge.clearTransientFallbackBuffer();
        final FakeJoglEnv env = FakeJoglEnv.create(true);
        env.throwOnSubImage = true;
        final BufferedImage imgOver64 = new BufferedImage(4800, 3600, BufferedImage.TYPE_INT_ARGB);
        env.resetRecording(8, 21, 2, 1);
        final RuntimeException failure = assertThrows(
                RuntimeException.class,
                () -> DirectTextureUploadBridge.tryUploadFlagged(env.shader, env.gl3, imgOver64, false, false));
        assertTrue(failure.getMessage().contains("injected glTexSubImage2D failure"));
        assertFalse(env.deletedTextures.isEmpty(), "Failed striped upload must delete generated texture ID");
        assertEquals(8, env.unpackAlignment);
        assertEquals(21, env.unpackRowLength);
        assertEquals(2, env.unpackSkipRows);
        assertEquals(1, env.unpackSkipPixels);

        // Non-GL3 fallback holds at most one SoftReference>64 MiB buffer, reuses it across pages, and clears on
        // ModelOpenFlowBridge.onFirstFrameRenderCompleted().
        final FakeJoglEnv nonGl3 = FakeJoglEnv.create(false);
        final long allocBefore = DirectTextureUploadBridge.oversizedDirectAllocationCount();
        final long reuseBefore = DirectTextureUploadBridge.fallbackBufferReuseCount();
        final long p1 = DirectTextureUploadBridge.tryUploadFlagged(nonGl3.shader, nonGl3.gl3, imgOver64, false, false);
        assertEquals(1L, p1 & 1L);
        assertEquals(allocBefore + 1L, DirectTextureUploadBridge.oversizedDirectAllocationCount());
        assertTrue(DirectTextureUploadBridge.hasTransientFallbackBuffer());

        final long p2 = DirectTextureUploadBridge.tryUploadFlagged(nonGl3.shader, nonGl3.gl3, imgOver64, false, false);
        assertEquals(1L, p2 & 1L);
        assertEquals(allocBefore + 1L, DirectTextureUploadBridge.oversizedDirectAllocationCount());
        assertEquals(reuseBefore + 1L, DirectTextureUploadBridge.fallbackBufferReuseCount());

        ModelOpenFlowBridge.onFirstFrameRenderCompleted();
        assertFalse(DirectTextureUploadBridge.hasTransientFallbackBuffer());
    }

    @Test
    void parallelPackingMatchesSerialByteForByteAcrossLayoutsFlipYAndStripedBands() {
        final int srcW = 2051;
        final int srcH = 2053;
        final int dstW = 2064;
        final int dstH = 2560;
        final int stripeYStart = 512;
        final int stripeRows = 2048;
        final int fullBytes = dstW * dstH * 4;
        final int stripeBytes = dstW * stripeRows * 4;
        final ByteBuffer serialBuf = ByteBuffer.allocateDirect(fullBytes);
        final ByteBuffer parallelBuf = ByteBuffer.allocateDirect(fullBytes);
        final boolean expectParallel = Runtime.getRuntime().availableProcessors() >= 2;

        for (final int type :
                new int[] {BufferedImage.TYPE_INT_ARGB, BufferedImage.TYPE_INT_ARGB_PRE, BufferedImage.TYPE_4BYTE_ABGR
                }) {
            final BufferedImage src = buildSyntheticLargeImage(srcW, srcH, type);

            for (final boolean flipY : new boolean[] {false, true}) {
                final long parallelBefore = DirectTextureUploadBridge.parallelBandPackCount();
                assertTrue(DirectTextureUploadBridge.packRgbaPremultipliedBand(
                        src, dstW, dstH, 0, dstH, flipY, serialBuf, null, false));
                assertTrue(DirectTextureUploadBridge.packRgbaPremultipliedBand(
                        src, dstW, dstH, 0, dstH, flipY, parallelBuf, null, true));
                assertEquals(0, parallelBuf.position());
                assertEquals(fullBytes, parallelBuf.limit());
                if (expectParallel) {
                    assertEquals(parallelBefore + 1L, DirectTextureUploadBridge.parallelBandPackCount());
                }
                assertBufferBytesEqual(serialBuf, parallelBuf, fullBytes);
            }

            // Striped band (yStart > 0) spanning image rows and bottom zero-padded rows.
            final long stripeParallelBefore = DirectTextureUploadBridge.parallelBandPackCount();
            assertTrue(DirectTextureUploadBridge.packRgbaPremultipliedBand(
                    src, dstW, dstH, stripeYStart, stripeRows, true, serialBuf, null, false));
            assertTrue(DirectTextureUploadBridge.packRgbaPremultipliedBand(
                    src, dstW, dstH, stripeYStart, stripeRows, true, parallelBuf, null, true));
            assertEquals(0, parallelBuf.position());
            assertEquals(stripeBytes, parallelBuf.limit());
            if (expectParallel) {
                assertEquals(stripeParallelBefore + 1L, DirectTextureUploadBridge.parallelBandPackCount());
            }
            assertBufferBytesEqual(serialBuf, parallelBuf, stripeBytes);
        }
    }

    @Test
    void parallelPackingFallsBackToSerialOnRejectionAndInterruption() {
        final int size = 2048;
        final int requiredBytes = size * size * 4;
        final BufferedImage src = buildSyntheticLargeImage(size, size, BufferedImage.TYPE_INT_ARGB);
        final ByteBuffer serialBuf = ByteBuffer.allocateDirect(requiredBytes);
        final ByteBuffer fallbackBuf = ByteBuffer.allocateDirect(requiredBytes);
        assertTrue(DirectTextureUploadBridge.packRgbaPremultipliedBand(
                src, size, size, 0, size, false, serialBuf, null, false));

        // Saturated / rejecting executor must fall back cleanly to serial packing.
        final ExecutorService rejectingExecutor = new RejectingExecutorService();
        final long countBeforeReject = DirectTextureUploadBridge.parallelBandPackCount();
        assertTrue(DirectTextureUploadBridge.packRgbaPremultipliedBand(
                src, size, size, 0, size, false, fallbackBuf, rejectingExecutor, true));
        assertEquals(0, fallbackBuf.position());
        assertEquals(requiredBytes, fallbackBuf.limit());
        assertEquals(countBeforeReject, DirectTextureUploadBridge.parallelBandPackCount());
        assertBufferBytesEqual(serialBuf, fallbackBuf, requiredBytes);

        // Interruption while awaiting worker futures must restore interrupt status and fall back to serial.
        if (Runtime.getRuntime().availableProcessors() >= 2) {
            final Thread caller = Thread.currentThread();
            final CountDownLatch taskStarted = new CountDownLatch(1);
            final ExecutorService interruptingExecutor = new AbstractExecutorService() {
                @Override
                public void execute(final Runnable command) {
                    final Thread t = new Thread(() -> {
                        taskStarted.countDown();
                        caller.interrupt();
                        command.run();
                    });
                    t.setDaemon(true);
                    t.start();
                }

                @Override
                public void shutdown() {}

                @Override
                public List<Runnable> shutdownNow() {
                    return Collections.emptyList();
                }

                @Override
                public boolean isShutdown() {
                    return false;
                }

                @Override
                public boolean isTerminated() {
                    return false;
                }

                @Override
                public boolean awaitTermination(final long timeout, final TimeUnit unit) {
                    return true;
                }
            };
            try {
                assertTrue(DirectTextureUploadBridge.packRgbaPremultipliedBand(
                        src, size, size, 0, size, false, fallbackBuf, interruptingExecutor, true));
                assertTrue(Thread.currentThread().isInterrupted());
                assertEquals(0, fallbackBuf.position());
                assertEquals(requiredBytes, fallbackBuf.limit());
                assertBufferBytesEqual(serialBuf, fallbackBuf, requiredBytes);
            } finally {
                Thread.interrupted();
            }
        }
    }

    @Test
    void directGl3SingleBufferUploadAndPrepackedCacheMatchReferenceAndRespectLifecycle() throws Exception {
        DirectTextureUploadBridge.clearPrepackedCache();
        final FakeJoglEnv gl3Env = FakeJoglEnv.create(true);

        final BufferedImage img = new BufferedImage(37, 29, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < img.getHeight(); y++) {
            final int a = y == 0 ? 0 : (y == 1 ? 255 : (y * 9) & 0xFF);
            for (int x = 0; x < img.getWidth(); x++) {
                img.setRGB(x, y, (a << 24) | ((x * 7) & 0xFF) << 16 | ((y * 11) & 0xFF) << 8 | ((x + y) & 0xFF));
            }
        }

        // Offer pre-packed RGBA for 16-aligned dimensions (48x32) and verify pre-pack hit before endDocumentLoad.
        final int alignedW = 48;
        final int alignedH = 32;
        final long expectedBytes = (long) alignedW * alignedH * 4L;
        DirectTextureUploadBridge.offerPrepackedRgba(img, alignedW, alignedH, false);
        assertEquals(expectedBytes, DirectTextureUploadBridge.prepackedCacheBytes());

        final long hitsBefore = DirectTextureUploadBridge.prepackedCacheHitCount();
        final long singleBefore = DirectTextureUploadBridge.directGl3SingleUploadCount();
        gl3Env.resetRecording(4, 13, 2, 7);
        final int[] alignOut = new int[3];
        assertTrue(DirectTextureUploadBridge.tryUploadMipmapAligned(
                gl3Env.shader, gl3Env.gl3, img, BufferedImage.TYPE_INT_ARGB, 16, alignOut));
        assertTrue(alignOut[0] >= 100);
        assertEquals(alignedW, alignOut[1]);
        assertEquals(alignedH, alignOut[2]);
        assertEquals(hitsBefore + 1L, DirectTextureUploadBridge.prepackedCacheHitCount());
        assertEquals(singleBefore + 1L, DirectTextureUploadBridge.directGl3SingleUploadCount());
        assertEquals(0L, DirectTextureUploadBridge.prepackedCacheBytes());
        assertEquals(1, gl3Env.texImage2dUploads.size());
        assertArrayEquals(referencePremulRgba(img, alignedW, alignedH, false), gl3Env.texImage2dUploads.get(0));
        assertEquals(4, gl3Env.unpackAlignment);
        assertEquals(13, gl3Env.unpackRowLength);
        assertEquals(2, gl3Env.unpackSkipRows);
        assertEquals(7, gl3Env.unpackSkipPixels);
        assertEquals(DirectTextureUploadBridge.GL_LINEAR_MIPMAP_LINEAR, gl3Env.minFilter);
        assertEquals(DirectTextureUploadBridge.GL_LINEAR, gl3Env.magFilter);
        assertEquals(DirectTextureUploadBridge.GL_CLAMP_TO_EDGE, gl3Env.wrapS);
        assertEquals(DirectTextureUploadBridge.GL_CLAMP_TO_EDGE, gl3Env.wrapT);
        assertTrue(gl3Env.mipmapGenerated);
        assertEquals(alignOut[0], gl3Env.boundTexture);

        // Normal endDocumentLoad() retains PREPACK_CACHE for first-frame upload, whereas
        // onFirstFrameRenderCompleted() clears unconsumed entries and subsequent cache-miss upload
        // still produces byte-identical RGBA pixels.
        ModelOpenFlowBridge.beginFactoryOpen();
        DirectTextureUploadBridge.offerPrepackedRgba(
                img, alignedW, alignedH, false, ModelOpenFlowBridge.loadSessionGeneration());
        assertEquals(expectedBytes, DirectTextureUploadBridge.prepackedCacheBytes());
        ModelOpenFlowBridge.endDocumentLoad();
        assertEquals(expectedBytes, DirectTextureUploadBridge.prepackedCacheBytes());
        ModelOpenFlowBridge.onFirstFrameRenderCompleted();
        assertEquals(0L, DirectTextureUploadBridge.prepackedCacheBytes());
        assertNull(DirectTextureUploadBridge.tryConsumePrepackedRgba(img, alignedW, alignedH, false));

        gl3Env.resetRecording(4, 0, 0, 0);
        final int[] missOut = new int[3];
        assertTrue(DirectTextureUploadBridge.tryUploadMipmapAligned(
                gl3Env.shader, gl3Env.gl3, img, BufferedImage.TYPE_INT_ARGB, 16, missOut));
        assertEquals(1, gl3Env.texImage2dUploads.size());
        assertArrayEquals(referencePremulRgba(img, alignedW, alignedH, false), gl3Env.texImage2dUploads.get(0));

        // Second consume returns null; beginFactoryOpen clears unconsumed prepack entries.
        assertNull(DirectTextureUploadBridge.tryConsumePrepackedRgba(img, alignedW, alignedH, false));
        DirectTextureUploadBridge.offerPrepackedRgba(img, alignedW, alignedH, false);
        assertEquals(expectedBytes, DirectTextureUploadBridge.prepackedCacheBytes());
        final ByteBuffer consumedSmall =
                DirectTextureUploadBridge.tryConsumePrepackedRgba(img, alignedW, alignedH, false);
        assertNotNull(consumedSmall);
        assertTrue(consumedSmall.isDirect());
        assertEquals(ByteOrder.nativeOrder(), consumedSmall.order());
        assertEquals(expectedBytes, consumedSmall.remaining());
        final byte[] consumedSmallBytes = new byte[(int) expectedBytes];
        consumedSmall.slice().get(consumedSmallBytes);
        assertArrayEquals(referencePremulRgba(img, alignedW, alignedH, false), consumedSmallBytes);

        DirectTextureUploadBridge.offerPrepackedRgba(img, alignedW, alignedH, false);
        assertEquals(expectedBytes, DirectTextureUploadBridge.prepackedCacheBytes());
        ModelOpenFlowBridge.beginFactoryOpen();
        assertEquals(0L, DirectTextureUploadBridge.prepackedCacheBytes());

        // Textures larger than 1 MiB (e.g. 600x500 aligned to 608x512 = 1.19 MiB) prepack into direct
        // native-order buffers, preserve exact pixel parity, and return to DIRECT_BUFFER_POOL after upload.
        final BufferedImage largeImg = buildSyntheticLargeImage(600, 500, BufferedImage.TYPE_INT_ARGB);
        final int largeAlignedW = 608;
        final int largeAlignedH = 512;
        final long largeExpectedBytes = (long) largeAlignedW * largeAlignedH * 4L;
        assertTrue(largeExpectedBytes > 1_048_576L);
        assertEquals(
                DirectTextureUploadBridge.MAX_POOLED_BUFFER_BYTES, DirectTextureUploadBridge.MAX_SINGLE_PREPACK_BYTES);

        DirectTextureUploadBridge.offerPrepackedRgba(largeImg, largeAlignedW, largeAlignedH, false);
        assertEquals(largeExpectedBytes, DirectTextureUploadBridge.prepackedCacheBytes());
        final ByteBuffer consumedLarge =
                DirectTextureUploadBridge.tryConsumePrepackedRgba(largeImg, largeAlignedW, largeAlignedH, false);
        assertNotNull(consumedLarge);
        assertTrue(consumedLarge.isDirect());
        assertEquals(ByteOrder.nativeOrder(), consumedLarge.order());
        assertEquals(largeExpectedBytes, consumedLarge.remaining());
        final byte[] expectedLargeRgba = referencePremulRgba(largeImg, largeAlignedW, largeAlignedH, false);
        final byte[] consumedLargeBytes = new byte[(int) largeExpectedBytes];
        consumedLarge.slice().get(consumedLargeBytes);
        assertArrayEquals(expectedLargeRgba, consumedLargeBytes);

        DirectTextureUploadBridge.offerPrepackedRgba(largeImg, largeAlignedW, largeAlignedH, false);
        assertEquals(largeExpectedBytes, DirectTextureUploadBridge.prepackedCacheBytes());
        final long largeHitsBefore = DirectTextureUploadBridge.prepackedCacheHitCount();
        final long largeSingleBefore = DirectTextureUploadBridge.directGl3SingleUploadCount();
        gl3Env.resetRecording(4, 13, 2, 7);
        final int[] largeAlignOut = new int[3];
        assertTrue(DirectTextureUploadBridge.tryUploadMipmapAligned(
                gl3Env.shader, gl3Env.gl3, largeImg, BufferedImage.TYPE_INT_ARGB, 16, largeAlignOut));
        assertEquals(largeAlignedW, largeAlignOut[1]);
        assertEquals(largeAlignedH, largeAlignOut[2]);
        assertEquals(largeHitsBefore + 1L, DirectTextureUploadBridge.prepackedCacheHitCount());
        assertEquals(largeSingleBefore + 1L, DirectTextureUploadBridge.directGl3SingleUploadCount());
        assertEquals(0L, DirectTextureUploadBridge.prepackedCacheBytes());
        assertTrue(DirectTextureUploadBridge.pooledBufferCount() > 0);
        assertEquals(1, gl3Env.texImage2dUploads.size());
        assertArrayEquals(expectedLargeRgba, gl3Env.texImage2dUploads.get(0));

        // Non-GL3 context still falls back to TextureIO.newTexture (returns stub texture ID 77).
        final FakeJoglEnv nonGl3 = FakeJoglEnv.create(false);
        final long packedNonGl3 =
                DirectTextureUploadBridge.tryUploadFlagged(nonGl3.shader, nonGl3.gl3, img, false, false);
        assertEquals(1L, packedNonGl3 & 1L);
        assertEquals(77, (int) (packedNonGl3 >>> 32));
    }

    @Test
    void prepackReusesExactAndOversizedPooledBuffersAndPreservesCapacityOnUpload() throws Exception {
        DirectTextureUploadBridge.clearPrepackedCache();
        DirectTextureUploadBridge.clearDirectBufferPool();
        final FakeJoglEnv gl3Env = FakeJoglEnv.create(true);

        final BufferedImage largeImg = buildSyntheticLargeImage(64, 64, BufferedImage.TYPE_INT_ARGB);
        final BufferedImage smallImg = buildSyntheticLargeImage(32, 32, BufferedImage.TYPE_INT_ARGB);
        final int largeBytes = 64 * 64 * 4;
        final int smallBytes = 32 * 32 * 4;

        // Prepack largeImg with a known direct buffer, then clear cache to return it to DIRECT_BUFFER_POOL.
        final ByteBuffer seededLarge = ByteBuffer.allocateDirect(largeBytes).order(ByteOrder.nativeOrder());
        DirectTextureUploadBridge.offerPrepackedRgba(largeImg, 64, 64, false, ignored -> seededLarge);
        assertEquals(largeBytes, DirectTextureUploadBridge.prepackedCacheBytes());
        DirectTextureUploadBridge.clearPrepackedCache();
        assertEquals(0L, DirectTextureUploadBridge.prepackedCacheBytes());
        assertEquals(1, DirectTextureUploadBridge.pooledBufferCount());

        // Exact-size prepack borrows the pooled buffer directly.
        DirectTextureUploadBridge.offerPrepackedRgba(largeImg, 64, 64, false);
        assertEquals(0, DirectTextureUploadBridge.pooledBufferCount());
        assertEquals(largeBytes, DirectTextureUploadBridge.prepackedCacheBytes());
        final ByteBuffer exactConsumed = DirectTextureUploadBridge.tryConsumePrepackedRgba(largeImg, 64, 64, false);
        assertSame(seededLarge, exactConsumed);
        assertEquals(0, exactConsumed.position());
        assertEquals(largeBytes, exactConsumed.limit());
        assertEquals(0L, DirectTextureUploadBridge.prepackedCacheBytes());

        // Return seededLarge to the pool via cache clear, then prepack smaller image using the oversized buffer.
        DirectTextureUploadBridge.offerPrepackedRgba(largeImg, 64, 64, false, ignored -> seededLarge);
        DirectTextureUploadBridge.clearPrepackedCache();
        assertEquals(1, DirectTextureUploadBridge.pooledBufferCount());

        DirectTextureUploadBridge.offerPrepackedRgba(smallImg, 32, 32, false);
        assertEquals(0, DirectTextureUploadBridge.pooledBufferCount());
        assertEquals(smallBytes, DirectTextureUploadBridge.prepackedCacheBytes());
        final ByteBuffer oversizedConsumed = DirectTextureUploadBridge.tryConsumePrepackedRgba(smallImg, 32, 32, false);
        assertSame(seededLarge, oversizedConsumed);
        assertEquals(largeBytes, oversizedConsumed.capacity());
        assertEquals(0, oversizedConsumed.position());
        assertEquals(smallBytes, oversizedConsumed.limit());
        assertEquals(smallBytes, oversizedConsumed.remaining());
        assertEquals(0L, DirectTextureUploadBridge.prepackedCacheBytes());
        final byte[] actualSmallBytes = new byte[smallBytes];
        oversizedConsumed.slice().get(actualSmallBytes);
        assertArrayEquals(referencePremulRgba(smallImg, 32, 32, false), actualSmallBytes);

        // Upload smallImg via GL3 using the oversized pooled buffer; verify GL receives exact requiredBytes
        // and the full-capacity original buffer (not a narrowed slice) returns to DIRECT_BUFFER_POOL.
        DirectTextureUploadBridge.offerPrepackedRgba(largeImg, 64, 64, false, ignored -> seededLarge);
        DirectTextureUploadBridge.clearPrepackedCache();
        assertEquals(1, DirectTextureUploadBridge.pooledBufferCount());

        DirectTextureUploadBridge.offerPrepackedRgba(smallImg, 32, 32, false);
        assertEquals(0, DirectTextureUploadBridge.pooledBufferCount());
        assertEquals(smallBytes, DirectTextureUploadBridge.prepackedCacheBytes());
        gl3Env.resetRecording(4, 0, 0, 0);
        final int[] alignOut = new int[3];
        assertTrue(DirectTextureUploadBridge.tryUploadMipmapAligned(
                gl3Env.shader, gl3Env.gl3, smallImg, BufferedImage.TYPE_INT_ARGB, 16, alignOut));
        assertEquals(1, gl3Env.texImage2dUploads.size());
        assertArrayEquals(referencePremulRgba(smallImg, 32, 32, false), gl3Env.texImage2dUploads.get(0));
        assertEquals(0L, DirectTextureUploadBridge.prepackedCacheBytes());
        assertEquals(1, DirectTextureUploadBridge.pooledBufferCount());

        // Subsequent large prepack re-borrows the exact same full-capacity buffer instance.
        DirectTextureUploadBridge.offerPrepackedRgba(largeImg, 64, 64, false);
        assertEquals(0, DirectTextureUploadBridge.pooledBufferCount());
        final ByteBuffer reborrowed = DirectTextureUploadBridge.tryConsumePrepackedRgba(largeImg, 64, 64, false);
        assertSame(seededLarge, reborrowed);
        assertEquals(largeBytes, reborrowed.capacity());
    }

    @Test
    void prepackReturnsBufferOnFailedCommitAndClear() {
        DirectTextureUploadBridge.clearPrepackedCache();
        DirectTextureUploadBridge.clearDirectBufferPool();

        final BufferedImage img = buildSyntheticLargeImage(32, 32, BufferedImage.TYPE_INT_ARGB);
        final int requiredBytes = 32 * 32 * 4;

        // Failed commit due to concurrent cache clear (generation mismatch) returns buffer to pool.
        final ByteBuffer generationMismatchBuf =
                ByteBuffer.allocateDirect(requiredBytes).order(ByteOrder.nativeOrder());
        DirectTextureUploadBridge.offerPrepackedRgba(img, 32, 32, false, ignored -> {
            DirectTextureUploadBridge.clearPrepackedCache();
            return generationMismatchBuf;
        });
        assertEquals(0L, DirectTextureUploadBridge.prepackedCacheBytes());
        assertNull(DirectTextureUploadBridge.tryConsumePrepackedRgba(img, 32, 32, false));
        assertEquals(1, DirectTextureUploadBridge.pooledBufferCount());

        // Borrow again and verify the exact buffer returned on failed commit is reused.
        DirectTextureUploadBridge.offerPrepackedRgba(img, 32, 32, false);
        assertEquals(0, DirectTextureUploadBridge.pooledBufferCount());
        assertSame(generationMismatchBuf, DirectTextureUploadBridge.tryConsumePrepackedRgba(img, 32, 32, false));

        // Failed commit due to undersized buffer returns the direct buffer and releases byte reservation.
        DirectTextureUploadBridge.clearDirectBufferPool();
        final ByteBuffer undersizedBuf = ByteBuffer.allocateDirect(16).order(ByteOrder.nativeOrder());
        DirectTextureUploadBridge.offerPrepackedRgba(img, 32, 32, false, ignored -> undersizedBuf);
        assertEquals(0L, DirectTextureUploadBridge.prepackedCacheBytes());
        assertNull(DirectTextureUploadBridge.tryConsumePrepackedRgba(img, 32, 32, false));
        assertEquals(1, DirectTextureUploadBridge.pooledBufferCount());

        // Clearing unconsumed prepack entries returns them to DIRECT_BUFFER_POOL.
        DirectTextureUploadBridge.clearDirectBufferPool();
        DirectTextureUploadBridge.offerPrepackedRgba(img, 32, 32, false);
        assertEquals(requiredBytes, DirectTextureUploadBridge.prepackedCacheBytes());
        assertEquals(0, DirectTextureUploadBridge.pooledBufferCount());
        DirectTextureUploadBridge.clearPrepackedCache();
        assertEquals(0L, DirectTextureUploadBridge.prepackedCacheBytes());
        assertEquals(1, DirectTextureUploadBridge.pooledBufferCount());
    }

    @Test
    void prepackHandlesOutOfMemoryErrorGracefullyAndPropagatesOtherFatalErrors() throws Exception {
        DirectTextureUploadBridge.clearPrepackedCache();
        DirectTextureUploadBridge.clearDirectBufferPool();

        final BufferedImage img = buildSyntheticLargeImage(32, 32, BufferedImage.TYPE_INT_ARGB);
        final long oomSkipsBefore = DirectTextureUploadBridge.prepackOomSkipCount();

        DirectTextureUploadBridge.offerPrepackedRgba(img, 32, 32, false, ignored -> {
            throw new OutOfMemoryError("Simulated direct buffer OOM");
        });
        assertEquals(oomSkipsBefore + 1L, DirectTextureUploadBridge.prepackOomSkipCount());
        assertEquals(0L, DirectTextureUploadBridge.prepackedCacheBytes());
        assertNull(DirectTextureUploadBridge.tryConsumePrepackedRgba(img, 32, 32, false));

        // On-demand upload still succeeds after prepack OOM skip.
        final FakeJoglEnv gl3Env = FakeJoglEnv.create(true);
        gl3Env.resetRecording(4, 0, 0, 0);
        final int[] alignOut = new int[3];
        assertTrue(DirectTextureUploadBridge.tryUploadMipmapAligned(
                gl3Env.shader, gl3Env.gl3, img, BufferedImage.TYPE_INT_ARGB, 16, alignOut));
        assertEquals(1, gl3Env.texImage2dUploads.size());
        assertArrayEquals(referencePremulRgba(img, 32, 32, false), gl3Env.texImage2dUploads.get(0));

        // Non-OOM fatal errors still propagate from offerPrepackedRgba.
        assertThrows(
                StackOverflowError.class,
                () -> DirectTextureUploadBridge.offerPrepackedRgba(img, 32, 32, false, ignored -> {
                    throw new StackOverflowError("Simulated fatal error");
                }));
        assertEquals(0L, DirectTextureUploadBridge.prepackedCacheBytes());

        // ImageDecodeBridge.prepackDecodedImage catches OOM, records telemetry, and propagates non-OOM fatal errors.
        final long skipsBeforeDecodeBridge = DirectTextureUploadBridge.prepackOomSkipCount();
        ImageDecodeBridge.prepackDecodedImage(new OomWritableImageStub(), 16);
        assertEquals(skipsBeforeDecodeBridge + 1L, DirectTextureUploadBridge.prepackOomSkipCount());

        assertThrows(
                StackOverflowError.class,
                () -> ImageDecodeBridge.prepackDecodedImage(new FatalWritableImageStub(), 16));
    }

    @Test
    void releaseRetainedStateClearsCachePoolAndFallbackWithoutRecyclingAndPreservesUploadParity() throws Exception {
        DirectTextureUploadBridge.releaseRetainedState();
        try {
            final BufferedImage pooledImg = buildSyntheticLargeImage(32, 32, BufferedImage.TYPE_INT_ARGB);
            final BufferedImage cachedImg = buildSyntheticLargeImage(32, 32, BufferedImage.TYPE_INT_ARGB);
            final int requiredBytes = 32 * 32 * 4;

            // Populate DIRECT_BUFFER_POOL via clearPrepackedCache() recycling.
            DirectTextureUploadBridge.offerPrepackedRgba(pooledImg, 32, 32, false);
            DirectTextureUploadBridge.clearPrepackedCache();
            assertEquals(1, DirectTextureUploadBridge.pooledBufferCount());

            // Populate PREPACK_CACHE with an unconsumed entry.
            DirectTextureUploadBridge.offerPrepackedRgba(cachedImg, 32, 32, false);
            assertEquals(requiredBytes, DirectTextureUploadBridge.prepackedCacheBytes());

            // Populate a second pooled buffer via a normal GL3 upload.
            final FakeJoglEnv gl3Env = FakeJoglEnv.create(true);
            gl3Env.resetRecording(4, 0, 0, 0);
            final long uploadFlagged =
                    DirectTextureUploadBridge.tryUploadFlagged(gl3Env.shader, gl3Env.gl3, pooledImg, false, false);
            assertEquals(1L, uploadFlagged & 1L);
            assertEquals(1, DirectTextureUploadBridge.pooledBufferCount());

            // Populate transientFallbackBuffer via non-GL3 oversized upload (>64 MiB).
            final FakeJoglEnv nonGl3 = FakeJoglEnv.create(false);
            final BufferedImage imgOver64 = new BufferedImage(4800, 3600, BufferedImage.TYPE_INT_ARGB);
            final long oversizedFlagged =
                    DirectTextureUploadBridge.tryUploadFlagged(nonGl3.shader, nonGl3.gl3, imgOver64, false, false);
            assertEquals(1L, oversizedFlagged & 1L);
            assertTrue(DirectTextureUploadBridge.hasTransientFallbackBuffer());

            // Full release clears PREPACK_CACHE, DIRECT_BUFFER_POOL, and transientFallbackBuffer
            // without recycling evicted prepack entries back into DIRECT_BUFFER_POOL.
            DirectTextureUploadBridge.releaseRetainedState();
            assertEquals(0L, DirectTextureUploadBridge.prepackedCacheBytes());
            assertEquals(0, DirectTextureUploadBridge.pooledBufferCount());
            assertFalse(DirectTextureUploadBridge.hasTransientFallbackBuffer());
            assertNull(DirectTextureUploadBridge.tryConsumePrepackedRgba(cachedImg, 32, 32, false));

            // Subsequent on-demand upload after release still produces pixel-identical RGBA output.
            gl3Env.resetRecording(4, 0, 0, 0);
            final int[] alignOut = new int[3];
            assertTrue(DirectTextureUploadBridge.tryUploadMipmapAligned(
                    gl3Env.shader, gl3Env.gl3, cachedImg, BufferedImage.TYPE_INT_ARGB, 16, alignOut));
            assertEquals(1, gl3Env.texImage2dUploads.size());
            assertArrayEquals(referencePremulRgba(cachedImg, 32, 32, false), gl3Env.texImage2dUploads.get(0));
        } finally {
            DirectTextureUploadBridge.releaseRetainedState();
        }
    }

    @Test
    void concurrentReleasePreventsOfferPrepackedRgbaFromRepopulatingPool() {
        DirectTextureUploadBridge.releaseRetainedState();
        try {
            final BufferedImage img = buildSyntheticLargeImage(32, 32, BufferedImage.TYPE_INT_ARGB);
            final int requiredBytes = 32 * 32 * 4;

            // If releaseRetainedState() fires while offerPrepackedRgba() is in-flight, the aborted
            // pre-pack must neither commit to PREPACK_CACHE nor return its buffer into DIRECT_BUFFER_POOL.
            final ByteBuffer concurrentReleaseBuf =
                    ByteBuffer.allocateDirect(requiredBytes).order(ByteOrder.nativeOrder());
            DirectTextureUploadBridge.offerPrepackedRgba(img, 32, 32, false, ignored -> {
                DirectTextureUploadBridge.releaseRetainedState();
                return concurrentReleaseBuf;
            });
            assertEquals(0L, DirectTextureUploadBridge.prepackedCacheBytes());
            assertNull(DirectTextureUploadBridge.tryConsumePrepackedRgba(img, 32, 32, false));
            assertEquals(0, DirectTextureUploadBridge.pooledBufferCount());
            assertFalse(DirectTextureUploadBridge.hasTransientFallbackBuffer());

            // If clearDirectBufferPool() fires while an offerPrepackedRgba() fails to pack
            // (undersized buffer), the aborted buffer must not repopulate DIRECT_BUFFER_POOL.
            final ByteBuffer undersizedBuf = ByteBuffer.allocateDirect(16).order(ByteOrder.nativeOrder());
            DirectTextureUploadBridge.offerPrepackedRgba(img, 32, 32, false, ignored -> {
                DirectTextureUploadBridge.clearDirectBufferPool();
                return undersizedBuf;
            });
            assertEquals(0L, DirectTextureUploadBridge.prepackedCacheBytes());
            assertEquals(0, DirectTextureUploadBridge.pooledBufferCount());
        } finally {
            DirectTextureUploadBridge.releaseRetainedState();
        }
    }

    @Test
    void normalDocumentLoadRetainsPrepackedCacheUntilFirstFrameAndPaletteBridgeDoesNotEvict() throws Exception {
        ModelOpenFlowBridge.abortDocumentLoad();
        DirectTextureUploadBridge.releaseRetainedState();
        ParameterPaletteCoalesceBridge.resetForTest(null);
        try {
            final BufferedImage pooledImg = buildSyntheticLargeImage(32, 32, BufferedImage.TYPE_INT_ARGB);
            final BufferedImage cachedImg = buildSyntheticLargeImage(32, 32, BufferedImage.TYPE_INT_ARGB);
            final int requiredBytes = 32 * 32 * 4;

            // Open a load session and seed PREPACK_CACHE, DIRECT_BUFFER_POOL, and transientFallbackBuffer.
            ModelOpenFlowBridge.beginFactoryOpen();
            final long session1 = ModelOpenFlowBridge.loadSessionGeneration();
            ModelOpenFlowBridge.markFactorySetupCompleted(new Object());
            DirectTextureUploadBridge.offerPrepackedRgba(pooledImg, 32, 32, false, session1);
            DirectTextureUploadBridge.clearPrepackedCache();
            DirectTextureUploadBridge.offerPrepackedRgba(cachedImg, 32, 32, false, session1);
            final FakeJoglEnv gl3Env = FakeJoglEnv.create(true);
            gl3Env.resetRecording(4, 0, 0, 0);
            assertEquals(
                    1L,
                    DirectTextureUploadBridge.tryUploadFlagged(gl3Env.shader, gl3Env.gl3, pooledImg, false, false)
                            & 1L);
            final FakeJoglEnv nonGl3 = FakeJoglEnv.create(false);
            final BufferedImage imgOver64 = new BufferedImage(4800, 3600, BufferedImage.TYPE_INT_ARGB);
            assertEquals(
                    1L,
                    DirectTextureUploadBridge.tryUploadFlagged(nonGl3.shader, nonGl3.gl3, imgOver64, false, false)
                            & 1L);
            assertEquals(1, DirectTextureUploadBridge.pooledBufferCount());
            assertTrue(DirectTextureUploadBridge.hasTransientFallbackBuffer());
            assertEquals(requiredBytes, DirectTextureUploadBridge.prepackedCacheBytes());

            // Normal ModelOpenFlowBridge.endDocumentLoad() and ParameterPaletteCoalesceBridge.endDocumentLoad()
            // must preserve PREPACK_CACHE for the upcoming first JOGL render frame.
            ParameterPaletteCoalesceBridge.beginDocumentLoad();
            ParameterPaletteCoalesceBridge.beginDocumentLoad();
            ModelOpenFlowBridge.endDocumentLoad();
            ParameterPaletteCoalesceBridge.endDocumentLoad();
            ParameterPaletteCoalesceBridge.endDocumentLoad();
            assertTrue(ModelOpenFlowBridge.isAwaitingFirstFrame());
            assertEquals(1, DirectTextureUploadBridge.pooledBufferCount());
            assertTrue(DirectTextureUploadBridge.hasTransientFallbackBuffer());
            assertEquals(requiredBytes, DirectTextureUploadBridge.prepackedCacheBytes());

            // First-frame GL upload consumes prepacked RGBA without synchronous GL-thread packRgbaPremultiplied.
            final long hitsBefore = DirectTextureUploadBridge.prepackedCacheHitCount();
            final long syncPacksBefore = DirectTextureUploadBridge.syncGlThreadPackCount();
            gl3Env.resetRecording(4, 0, 0, 0);
            assertEquals(
                    1L,
                    DirectTextureUploadBridge.tryUploadFlagged(gl3Env.shader, gl3Env.gl3, cachedImg, false, false)
                            & 1L);
            assertEquals(hitsBefore + 1L, DirectTextureUploadBridge.prepackedCacheHitCount());
            assertEquals(
                    syncPacksBefore,
                    DirectTextureUploadBridge.syncGlThreadPackCount(),
                    "First-frame upload must consume prepacked RGBA without GL-thread synchronous packing");
            assertEquals(1, gl3Env.texImage2dUploads.size());
            assertArrayEquals(referencePremulRgba(cachedImg, 32, 32, false), gl3Env.texImage2dUploads.get(0));

            // Frame-end event releases remaining session state, pool, and fallback buffer.
            GlFrameLifecycleHooks.notifyRenderFrameCompleted();
            assertFalse(ModelOpenFlowBridge.isLoadSessionActive());
            assertEquals(0, DirectTextureUploadBridge.pooledBufferCount());
            assertFalse(DirectTextureUploadBridge.hasTransientFallbackBuffer());
            assertEquals(0L, DirectTextureUploadBridge.prepackedCacheBytes());

            // Document close event also immediately releases retained state even if no first frame occurred.
            ModelOpenFlowBridge.beginFactoryOpen();
            DirectTextureUploadBridge.offerPrepackedRgba(
                    cachedImg, 32, 32, false, ModelOpenFlowBridge.loadSessionGeneration());
            ModelOpenFlowBridge.endDocumentLoad();
            assertEquals(requiredBytes, DirectTextureUploadBridge.prepackedCacheBytes());
            ModelOpenFlowBridge.onDocumentClosed();
            assertFalse(ModelOpenFlowBridge.isLoadSessionActive());
            assertEquals(0, DirectTextureUploadBridge.pooledBufferCount());
            assertEquals(0L, DirectTextureUploadBridge.prepackedCacheBytes());
            assertNull(DirectTextureUploadBridge.tryConsumePrepackedRgba(cachedImg, 32, 32, false));

            // Subsequent on-demand upload after release still produces byte-identical RGBA output.
            gl3Env.resetRecording(4, 0, 0, 0);
            assertEquals(
                    1L,
                    DirectTextureUploadBridge.tryUploadFlagged(gl3Env.shader, gl3Env.gl3, cachedImg, false, false)
                            & 1L);
            assertEquals(1, gl3Env.texImage2dUploads.size());
            assertArrayEquals(referencePremulRgba(cachedImg, 32, 32, false), gl3Env.texImage2dUploads.get(0));
        } finally {
            ParameterPaletteCoalesceBridge.resetForTest(null);
            ModelOpenFlowBridge.abortDocumentLoad();
            DirectTextureUploadBridge.releaseRetainedState();
        }
    }

    @Test
    void defaultUnpackStateSkipsAllRedundantPixelStoreCalls() throws Exception {
        DirectTextureUploadBridge.releaseRetainedState();
        try {
            final FakeJoglEnv env = FakeJoglEnv.create(true);
            final BufferedImage oddImg = buildSyntheticLargeImage(37, 29, BufferedImage.TYPE_INT_ARGB);
            final BufferedImage evenImg = buildSyntheticLargeImage(48, 32, BufferedImage.TYPE_INT_ARGB);

            // Default OpenGL unpack state (alignment=4, rowLength=0, skipRows=0, skipPixels=0) must
            // issue zero glPixelStorei calls for both odd and even widths.
            env.resetRecording(4, 0, 0, 0);
            assertEquals(
                    1L, DirectTextureUploadBridge.tryUploadFlagged(env.shader, env.gl3, oddImg, false, false) & 1L);
            assertEquals(0, env.pixelStoreCalls);
            assertEquals(4, env.unpackAlignment);
            assertEquals(0, env.unpackRowLength);
            assertEquals(0, env.unpackSkipRows);
            assertEquals(0, env.unpackSkipPixels);
            assertArrayEquals(referencePremulRgba(oddImg, 37, 29, false), env.texImage2dUploads.get(0));

            env.resetRecording(4, 0, 0, 0);
            assertEquals(
                    1L, DirectTextureUploadBridge.tryUploadFlagged(env.shader, env.gl3, evenImg, true, false) & 1L);
            assertEquals(0, env.pixelStoreCalls);
            assertArrayEquals(referencePremulRgba(evenImg, 48, 32, false), env.texImage2dUploads.get(0));

            // Striped GL3 upload (>64 MiB) under default unpack state also issues zero glPixelStorei calls.
            final BufferedImage stripedImg = new BufferedImage(4800, 3600, BufferedImage.TYPE_INT_ARGB);
            env.resetRecording(4, 0, 0, 0);
            assertEquals(
                    1L, DirectTextureUploadBridge.tryUploadFlagged(env.shader, env.gl3, stripedImg, false, false) & 1L);
            assertEquals(0, env.pixelStoreCalls);
            assertEquals(4, env.unpackAlignment);
        } finally {
            DirectTextureUploadBridge.releaseRetainedState();
        }
    }

    @Test
    void nonDefaultUnpackStateRestoresAccuratelyForAlignmentEightOddAndEvenWidths() throws Exception {
        DirectTextureUploadBridge.releaseRetainedState();
        try {
            final FakeJoglEnv env = FakeJoglEnv.create(true);
            final BufferedImage evenImg = buildSyntheticLargeImage(48, 32, BufferedImage.TYPE_INT_ARGB);
            final BufferedImage oddImg = buildSyntheticLargeImage(37, 29, BufferedImage.TYPE_INT_ARGB);

            // alignment=8 with even width: 48 * 4 = 192 is 8-byte aligned, so alignment is not touched,
            // while non-zero rowLength/skipRows/skipPixels are zeroed during upload and restored afterward.
            env.resetRecording(8, 13, 2, 7);
            assertEquals(
                    1L, DirectTextureUploadBridge.tryUploadFlagged(env.shader, env.gl3, evenImg, false, false) & 1L);
            assertEquals(0, env.alignmentPixelStoreCalls);
            assertEquals(6, env.pixelStoreCalls);
            assertEquals(8, env.uploadObservedAlignment);
            assertEquals(0, env.uploadObservedRowLength);
            assertEquals(0, env.uploadObservedSkipRows);
            assertEquals(0, env.uploadObservedSkipPixels);
            assertEquals(8, env.unpackAlignment);
            assertEquals(13, env.unpackRowLength);
            assertEquals(2, env.unpackSkipRows);
            assertEquals(7, env.unpackSkipPixels);

            // alignment=8 with odd width and zero row/skip params: only alignment is changed to 1 and restored to 8.
            env.resetRecording(8, 0, 0, 0);
            assertEquals(
                    1L, DirectTextureUploadBridge.tryUploadFlagged(env.shader, env.gl3, oddImg, false, false) & 1L);
            assertEquals(2, env.alignmentPixelStoreCalls);
            assertEquals(2, env.pixelStoreCalls);
            assertEquals(1, env.uploadObservedAlignment);
            assertEquals(8, env.unpackAlignment);

            // alignment=8 with odd width and all non-zero row/skip params: all 4 are updated and restored.
            env.resetRecording(8, 19, 4, 3);
            assertEquals(
                    1L, DirectTextureUploadBridge.tryUploadFlagged(env.shader, env.gl3, oddImg, false, false) & 1L);
            assertEquals(2, env.alignmentPixelStoreCalls);
            assertEquals(8, env.pixelStoreCalls);
            assertEquals(1, env.uploadObservedAlignment);
            assertEquals(0, env.uploadObservedRowLength);
            assertEquals(0, env.uploadObservedSkipRows);
            assertEquals(0, env.uploadObservedSkipPixels);
            assertEquals(8, env.unpackAlignment);
            assertEquals(19, env.unpackRowLength);
            assertEquals(4, env.unpackSkipRows);
            assertEquals(3, env.unpackSkipPixels);
        } finally {
            DirectTextureUploadBridge.releaseRetainedState();
        }
    }

    @Test
    void glCapabilitiesAreCachedPerGlInstanceAndReResolvedOnContextSwitch() throws Exception {
        DirectTextureUploadBridge.releaseRetainedState();
        try {
            final BufferedImage img = buildSyntheticLargeImage(32, 32, BufferedImage.TYPE_INT_ARGB);

            // First GL instance: GL3 non-core with GL_VERSION_1_2 available -> GL_CLAMP_TO_EDGE + glEnable.
            final FakeJoglEnv envA = FakeJoglEnv.create(true, false, false, true);
            for (int i = 0; i < 3; i++) {
                envA.resetRecording(4, 0, 0, 0);
                assertEquals(
                        1L, DirectTextureUploadBridge.tryUploadFlagged(envA.shader, envA.gl3, img, false, false) & 1L);
                assertEquals(DirectTextureUploadBridge.GL_CLAMP_TO_EDGE, envA.wrapS);
                assertEquals(DirectTextureUploadBridge.GL_CLAMP_TO_EDGE, envA.wrapT);
                assertEquals(1, envA.glEnableCalls);
            }
            assertEquals(1, envA.isGl3Calls);
            assertEquals(1, envA.isGl2Gl3Calls);
            assertEquals(1, envA.isGlCoreCalls);
            assertEquals(1, envA.isExtensionAvailableCalls);

            // Second distinct GL instance: GL3 core profile without GL_VERSION_1_2 and isGL2=true
            // -> GL_CLAMP + no glEnable(GL_TEXTURE_2D).
            final FakeJoglEnv envB = FakeJoglEnv.create(true, true, true, false);
            for (int i = 0; i < 2; i++) {
                envB.resetRecording(4, 0, 0, 0);
                assertEquals(
                        1L, DirectTextureUploadBridge.tryUploadFlagged(envB.shader, envB.gl3, img, false, false) & 1L);
                assertEquals(DirectTextureUploadBridge.GL_CLAMP, envB.wrapS);
                assertEquals(DirectTextureUploadBridge.GL_CLAMP, envB.wrapT);
                assertEquals(0, envB.glEnableCalls);
            }
            assertEquals(1, envB.isGl3Calls);
            assertEquals(1, envB.isGl2Gl3Calls);
            assertEquals(1, envB.isGlCoreCalls);
            assertEquals(1, envB.isExtensionAvailableCalls);
            assertEquals(1, envB.isGl2Calls);

            // Returning to envA hits the cached capability slot without re-querying.
            envA.resetRecording(4, 0, 0, 0);
            assertEquals(1L, DirectTextureUploadBridge.tryUploadFlagged(envA.shader, envA.gl3, img, false, false) & 1L);
            assertEquals(1, envA.isGl3Calls);
            assertEquals(1, envA.isGl2Gl3Calls);
            assertEquals(1, envA.isGlCoreCalls);
            assertEquals(1, envA.isExtensionAvailableCalls);
        } finally {
            DirectTextureUploadBridge.releaseRetainedState();
        }
    }

    @Test
    void activeLoadSessionCachesUnpackStateAndBatchesDeferredGlErrorCheck() throws Exception {
        final String prevProp = System.getProperty(OptimizationProperties.DEFERRED_GL_ERROR_ENABLE_PROPERTY);
        System.clearProperty(OptimizationProperties.DEFERRED_GL_ERROR_ENABLE_PROPERTY);
        DirectTextureGlStateCache.refreshDeferredGlErrorCheckEnabled();
        ModelOpenFlowBridge.abortDocumentLoad();
        DirectTextureUploadBridge.releaseRetainedState();
        try {
            final FakeJoglEnv env = FakeJoglEnv.create(true);
            final BufferedImage img1 = buildSyntheticLargeImage(32, 32, BufferedImage.TYPE_INT_ARGB);
            final BufferedImage img2 = buildSyntheticLargeImage(48, 24, BufferedImage.TYPE_INT_ARGB);
            final BufferedImage img3 = buildSyntheticLargeImage(37, 29, BufferedImage.TYPE_INT_ARGB);

            // Part 1: Active session closed by GlFrameLifecycleHooks.notifyRenderFrameCompleted().
            ModelOpenFlowBridge.beginFactoryOpen();
            ModelOpenFlowBridge.endDocumentLoad();
            env.resetRecording(4, 0, 0, 0);

            assertEquals(1L, DirectTextureUploadBridge.tryUploadFlagged(env.shader, env.gl3, img1, true, false) & 1L);
            assertEquals(1L, DirectTextureUploadBridge.tryUploadFlagged(env.shader, env.gl3, img2, true, false) & 1L);
            assertEquals(1L, DirectTextureUploadBridge.tryUploadFlagged(env.shader, env.gl3, img3, false, false) & 1L);

            // Only 1 group of 4 glGetIntegerv queries across all 3 uploads; 0 sync checkGlError calls yet.
            assertEquals(4, env.glGetIntegervCalls);
            assertEquals(0, env.checkGlErrorCalls);

            // Frame completion flushes exactly 1 deferred checkGlError with the latest checkpoint label.
            GlFrameLifecycleHooks.notifyRenderFrameCompleted();
            assertFalse(ModelOpenFlowBridge.isLoadSessionActive());
            assertEquals(1, env.checkGlErrorCalls);
            assertEquals(List.of("create texture"), env.checkGlErrorLabels);

            // Part 2: Active session closed by onTextureUploadCompleted() when all scheduled prepacks finish.
            ModelOpenFlowBridge.beginFactoryOpen();
            final long sessionId = ModelOpenFlowBridge.loadSessionGeneration();
            DirectTextureUploadBridge.offerPrepackedRgba(img1, 32, 32, false, sessionId);
            DirectTextureUploadBridge.offerPrepackedRgba(img2, 48, 24, false, sessionId);
            ModelOpenFlowBridge.recordScheduledPrepackCount(sessionId, 2);
            ModelOpenFlowBridge.endDocumentLoad();
            env.resetRecording(4, 0, 0, 0);

            assertEquals(1L, DirectTextureUploadBridge.tryUploadFlagged(env.shader, env.gl3, img1, false, false) & 1L);
            assertTrue(ModelOpenFlowBridge.isLoadSessionActive());
            assertEquals(4, env.glGetIntegervCalls);
            assertEquals(0, env.checkGlErrorCalls);

            // Consuming the final scheduled prepack closes the session and flushes checkGlError once.
            assertEquals(1L, DirectTextureUploadBridge.tryUploadFlagged(env.shader, env.gl3, img2, true, false) & 1L);
            assertFalse(ModelOpenFlowBridge.isLoadSessionActive());
            assertEquals(4, env.glGetIntegervCalls);
            assertEquals(1, env.checkGlErrorCalls);
            assertEquals(List.of("generate mipmap (GL3)"), env.checkGlErrorLabels);

            // Part 3: Outside load session, glGetIntegerv runs per texture and mipmap checks coalesce to 1.
            env.resetRecording(4, 0, 0, 0);
            assertEquals(1L, DirectTextureUploadBridge.tryUploadFlagged(env.shader, env.gl3, img1, true, false) & 1L);
            assertEquals(1L, DirectTextureUploadBridge.tryUploadFlagged(env.shader, env.gl3, img2, false, false) & 1L);
            assertEquals(8, env.glGetIntegervCalls);
            assertEquals(2, env.checkGlErrorCalls);
            assertEquals(List.of("generate mipmap (GL3)", "create texture"), env.checkGlErrorLabels);
        } finally {
            restoreSystemProperty(OptimizationProperties.DEFERRED_GL_ERROR_ENABLE_PROPERTY, prevProp);
            ModelOpenFlowBridge.abortDocumentLoad();
            DirectTextureUploadBridge.releaseRetainedState();
        }
    }

    @Test
    void deferredGlErrorKillSwitchRestoresPerTextureSynchronousChecks() throws Exception {
        final String prevProp = System.getProperty(OptimizationProperties.DEFERRED_GL_ERROR_ENABLE_PROPERTY);
        ModelOpenFlowBridge.abortDocumentLoad();
        DirectTextureUploadBridge.releaseRetainedState();
        try {
            System.setProperty(OptimizationProperties.DEFERRED_GL_ERROR_ENABLE_PROPERTY, "false");
            DirectTextureGlStateCache.refreshDeferredGlErrorCheckEnabled();
            final FakeJoglEnv env = FakeJoglEnv.create(true);
            final BufferedImage img = buildSyntheticLargeImage(32, 32, BufferedImage.TYPE_INT_ARGB);

            // Inside active session with deferred disabled: 2 sync checks per mipmapped texture, unpack still cached.
            ModelOpenFlowBridge.beginFactoryOpen();
            ModelOpenFlowBridge.endDocumentLoad();
            env.resetRecording(4, 0, 0, 0);
            assertEquals(1L, DirectTextureUploadBridge.tryUploadFlagged(env.shader, env.gl3, img, true, false) & 1L);
            assertEquals(1L, DirectTextureUploadBridge.tryUploadFlagged(env.shader, env.gl3, img, true, false) & 1L);
            assertEquals(4, env.glGetIntegervCalls);
            assertEquals(4, env.checkGlErrorCalls);
            assertEquals(
                    List.of("create texture", "generate mipmap (GL3)", "create texture", "generate mipmap (GL3)"),
                    env.checkGlErrorLabels);
            GlFrameLifecycleHooks.notifyRenderFrameCompleted();
            assertEquals(4, env.checkGlErrorCalls);

            // Outside session with deferred disabled: still 2 sync checks for mipmapped texture.
            env.resetRecording(4, 0, 0, 0);
            assertEquals(1L, DirectTextureUploadBridge.tryUploadFlagged(env.shader, env.gl3, img, true, false) & 1L);
            assertEquals(4, env.glGetIntegervCalls);
            assertEquals(2, env.checkGlErrorCalls);
            assertEquals(List.of("create texture", "generate mipmap (GL3)"), env.checkGlErrorLabels);
        } finally {
            restoreSystemProperty(OptimizationProperties.DEFERRED_GL_ERROR_ENABLE_PROPERTY, prevProp);
            ModelOpenFlowBridge.abortDocumentLoad();
            DirectTextureUploadBridge.releaseRetainedState();
        }
    }

    @Test
    void contextSwitchTextureIoFallbackAndExceptionInvalidateCacheAndFlushPendingErrors() throws Exception {
        final String prevProp = System.getProperty(OptimizationProperties.DEFERRED_GL_ERROR_ENABLE_PROPERTY);
        System.clearProperty(OptimizationProperties.DEFERRED_GL_ERROR_ENABLE_PROPERTY);
        DirectTextureGlStateCache.refreshDeferredGlErrorCheckEnabled();
        ModelOpenFlowBridge.abortDocumentLoad();
        DirectTextureUploadBridge.releaseRetainedState();
        try {
            final FakeJoglEnv envA = FakeJoglEnv.create(true);
            final FakeJoglEnv envB = FakeJoglEnv.create(true);
            final FakeJoglEnv textureIoEnv = FakeJoglEnv.create(false);
            final BufferedImage img = buildSyntheticLargeImage(32, 32, BufferedImage.TYPE_INT_ARGB);

            ModelOpenFlowBridge.beginFactoryOpen();
            ModelOpenFlowBridge.endDocumentLoad();

            // 1. Upload on envA -> cached unpack (4 calls), deferred checkGlError (0 calls).
            envA.resetRecording(4, 0, 0, 0);
            assertEquals(1L, DirectTextureUploadBridge.tryUploadFlagged(envA.shader, envA.gl3, img, true, false) & 1L);
            assertEquals(4, envA.glGetIntegervCalls);
            assertEquals(0, envA.checkGlErrorCalls);

            // 2. Switch shader instance on same gl3 -> flushes prior checkpoint immediately, unpack cache remains
            // valid.
            final Object shaderA2 = envA.newShader();
            assertEquals(1L, DirectTextureUploadBridge.tryUploadFlagged(shaderA2, envA.gl3, img, false, false) & 1L);
            assertEquals(4, envA.glGetIntegervCalls);
            assertEquals(1, envA.checkGlErrorCalls);
            assertEquals(List.of("generate mipmap (GL3)"), envA.checkGlErrorLabels);

            // 3. Switch gl3 instance to envB -> flushes envA checkpoint and queries envB unpack state fresh.
            envB.resetRecording(4, 0, 0, 0);
            assertEquals(1L, DirectTextureUploadBridge.tryUploadFlagged(envB.shader, envB.gl3, img, true, false) & 1L);
            assertEquals(2, envA.checkGlErrorCalls);
            assertEquals(4, envB.glGetIntegervCalls);
            assertEquals(0, envB.checkGlErrorCalls);

            // 4. Fallback uploadViaTextureIo() -> flushes envB checkpoint, defers textureIoEnv check, invalidates
            // unpack cache.
            textureIoEnv.resetRecording(4, 0, 0, 0);
            assertEquals(
                    1L,
                    DirectTextureUploadBridge.tryUploadFlagged(textureIoEnv.shader, textureIoEnv.gl3, img, false, false)
                            & 1L);
            assertEquals(1, envB.checkGlErrorCalls);
            assertEquals(0, textureIoEnv.checkGlErrorCalls);

            // Returning to envB must re-query glGetIntegerv because uploadViaTextureIo invalidated unpack cache,
            // and must flush textureIoEnv's pending check.
            assertEquals(1L, DirectTextureUploadBridge.tryUploadFlagged(envB.shader, envB.gl3, img, false, false) & 1L);
            assertEquals(1, textureIoEnv.checkGlErrorCalls);
            assertEquals(8, envB.glGetIntegervCalls);
            assertEquals(1, envB.checkGlErrorCalls);

            // 5. Upload exception flushes pending checkpoint immediately and invalidates unpack cache.
            envB.throwOnTexImage2D = true;
            assertThrows(
                    RuntimeException.class,
                    () -> DirectTextureUploadBridge.tryUploadFlagged(envB.shader, envB.gl3, img, false, false));
            assertEquals(2, envB.checkGlErrorCalls);

            // Next upload on envB must re-query glGetIntegerv (4 more calls -> 12 total).
            envB.throwOnTexImage2D = false;
            assertEquals(1L, DirectTextureUploadBridge.tryUploadFlagged(envB.shader, envB.gl3, img, false, false) & 1L);
            assertEquals(12, envB.glGetIntegervCalls);

            // 6. Non-GL-thread teardown (abortDocumentLoad / onDocumentClosed) discards pending checkpoint via epoch
            // without invoking GL on the calling thread.
            final Thread teardownThread = new Thread(ModelOpenFlowBridge::onDocumentClosed, "test-non-gl-teardown");
            teardownThread.start();
            teardownThread.join(TimeUnit.SECONDS.toMillis(5));
            assertFalse(teardownThread.isAlive());
            assertEquals(2, envB.checkGlErrorCalls);
            assertFalse(ModelOpenFlowBridge.isLoadSessionActive());
        } finally {
            restoreSystemProperty(OptimizationProperties.DEFERRED_GL_ERROR_ENABLE_PROPERTY, prevProp);
            ModelOpenFlowBridge.abortDocumentLoad();
            DirectTextureUploadBridge.releaseRetainedState();
        }
    }

    @Test
    void activeSessionCachedUnpackStateStrictlyRestoresNonDefaultUnpackState() throws Exception {
        final String prevProp = System.getProperty(OptimizationProperties.DEFERRED_GL_ERROR_ENABLE_PROPERTY);
        System.clearProperty(OptimizationProperties.DEFERRED_GL_ERROR_ENABLE_PROPERTY);
        DirectTextureGlStateCache.refreshDeferredGlErrorCheckEnabled();
        ModelOpenFlowBridge.abortDocumentLoad();
        DirectTextureUploadBridge.releaseRetainedState();
        try {
            final FakeJoglEnv env = FakeJoglEnv.create(true);
            final BufferedImage oddImg = buildSyntheticLargeImage(37, 29, BufferedImage.TYPE_INT_ARGB);
            final BufferedImage evenImg = buildSyntheticLargeImage(48, 32, BufferedImage.TYPE_INT_ARGB);

            ModelOpenFlowBridge.beginFactoryOpen();
            ModelOpenFlowBridge.endDocumentLoad();
            env.resetRecording(8, 19, 4, 3);

            // First upload queries unpack state once (4 calls), applies & restores all 4 non-default parameters.
            assertEquals(
                    1L, DirectTextureUploadBridge.tryUploadFlagged(env.shader, env.gl3, oddImg, false, false) & 1L);
            assertEquals(4, env.glGetIntegervCalls);
            assertEquals(1, env.uploadObservedAlignment);
            assertEquals(0, env.uploadObservedRowLength);
            assertEquals(0, env.uploadObservedSkipRows);
            assertEquals(0, env.uploadObservedSkipPixels);
            assertEquals(8, env.unpackAlignment);
            assertEquals(19, env.unpackRowLength);
            assertEquals(4, env.unpackSkipRows);
            assertEquals(3, env.unpackSkipPixels);

            // Second upload reuses cached unpack baseline (still 4 glGetIntegerv calls) and still applies/restores.
            assertEquals(
                    1L, DirectTextureUploadBridge.tryUploadFlagged(env.shader, env.gl3, evenImg, false, false) & 1L);
            assertEquals(4, env.glGetIntegervCalls);
            assertEquals(8, env.uploadObservedAlignment);
            assertEquals(0, env.uploadObservedRowLength);
            assertEquals(0, env.uploadObservedSkipRows);
            assertEquals(0, env.uploadObservedSkipPixels);
            assertEquals(8, env.unpackAlignment);
            assertEquals(19, env.unpackRowLength);
            assertEquals(4, env.unpackSkipRows);
            assertEquals(3, env.unpackSkipPixels);

            // Third upload with odd width again resets alignment=1 during upload and restores alignment=8 afterward.
            assertEquals(
                    1L, DirectTextureUploadBridge.tryUploadFlagged(env.shader, env.gl3, oddImg, false, false) & 1L);
            assertEquals(4, env.glGetIntegervCalls);
            assertEquals(1, env.uploadObservedAlignment);
            assertEquals(8, env.unpackAlignment);
            assertEquals(19, env.unpackRowLength);
            assertEquals(4, env.unpackSkipRows);
            assertEquals(3, env.unpackSkipPixels);

            GlFrameLifecycleHooks.notifyRenderFrameCompleted();
            assertEquals(1, env.checkGlErrorCalls);
        } finally {
            restoreSystemProperty(OptimizationProperties.DEFERRED_GL_ERROR_ENABLE_PROPERTY, prevProp);
            ModelOpenFlowBridge.abortDocumentLoad();
            DirectTextureUploadBridge.releaseRetainedState();
        }
    }

    @Test
    void deferredGlErrorCheckFlagIsCachedUntilRefreshedWithoutHotPathPropertyReads() throws Exception {
        final String prevProp = System.getProperty(OptimizationProperties.DEFERRED_GL_ERROR_ENABLE_PROPERTY);
        ModelOpenFlowBridge.abortDocumentLoad();
        DirectTextureUploadBridge.releaseRetainedState();
        try {
            System.clearProperty(OptimizationProperties.DEFERRED_GL_ERROR_ENABLE_PROPERTY);
            DeferredGlErrorCheckTransformer.setConfiguredDefault(true);
            assertTrue(DirectTextureGlStateCache.isDeferredGlErrorCheckEnabled());

            // Dynamic property mutation is NOT observed on hot path until explicitly refreshed.
            System.setProperty(OptimizationProperties.DEFERRED_GL_ERROR_ENABLE_PROPERTY, "false");
            assertTrue(DirectTextureGlStateCache.isDeferredGlErrorCheckEnabled());

            final FakeJoglEnv env = FakeJoglEnv.create(true);
            final BufferedImage img = buildSyntheticLargeImage(32, 32, BufferedImage.TYPE_INT_ARGB);
            ModelOpenFlowBridge.beginFactoryOpen();
            ModelOpenFlowBridge.endDocumentLoad();
            env.resetRecording(4, 0, 0, 0);
            assertEquals(1L, DirectTextureUploadBridge.tryUploadFlagged(env.shader, env.gl3, img, true, false) & 1L);
            assertEquals(
                    0, env.checkGlErrorCalls, "hot path must use cached volatile flag, not live System.getProperty");

            // Explicit refresh observes the new property value and flushes pending checks on next upload.
            assertFalse(DirectTextureGlStateCache.refreshDeferredGlErrorCheckEnabled());
            assertFalse(DirectTextureGlStateCache.isDeferredGlErrorCheckEnabled());
            assertEquals(1L, DirectTextureUploadBridge.tryUploadFlagged(env.shader, env.gl3, img, true, false) & 1L);
            assertEquals(3, env.checkGlErrorCalls, "1 flushed pending check + 2 synchronous checks after disable");
            GlFrameLifecycleHooks.notifyRenderFrameCompleted();

            // Synchronized updates from DeferredGlErrorCheckTransformer propagate to DirectTextureGlStateCache.
            System.clearProperty(OptimizationProperties.DEFERRED_GL_ERROR_ENABLE_PROPERTY);
            DeferredGlErrorCheckTransformer.setConfiguredDefault(false);
            assertFalse(DirectTextureGlStateCache.isDeferredGlErrorCheckEnabled());
            DeferredGlErrorCheckTransformer.setConfiguredDefault(true);
            assertTrue(DirectTextureGlStateCache.isDeferredGlErrorCheckEnabled());
        } finally {
            restoreSystemProperty(OptimizationProperties.DEFERRED_GL_ERROR_ENABLE_PROPERTY, prevProp);
            DeferredGlErrorCheckTransformer.setConfiguredDefault(true);
            DirectTextureGlStateCache.refreshDeferredGlErrorCheckEnabled();
            ModelOpenFlowBridge.abortDocumentLoad();
            DirectTextureUploadBridge.releaseRetainedState();
        }
    }

    private static void restoreSystemProperty(final String key, final String previousValue) {
        if (previousValue == null) {
            System.clearProperty(key);
        } else {
            System.setProperty(key, previousValue);
        }
        if (OptimizationProperties.DEFERRED_GL_ERROR_ENABLE_PROPERTY.equals(key)) {
            DirectTextureGlStateCache.refreshDeferredGlErrorCheckEnabled();
        }
    }

    public static long prepackedCacheBytesForTest() {
        return DirectTextureUploadBridge.prepackedCacheBytes();
    }

    public static int pooledBufferCountForTest() {
        return DirectTextureUploadBridge.pooledBufferCount();
    }

    public static boolean hasTransientFallbackBufferForTest() {
        return DirectTextureUploadBridge.hasTransientFallbackBuffer();
    }

    public static final class OomWritableImageStub {
        @SuppressWarnings("unused")
        public BufferedImage getJBufferedImage() {
            throw new OutOfMemoryError("Simulated OOM during prepackDecodedImage");
        }
    }

    public static final class FatalWritableImageStub {
        @SuppressWarnings("unused")
        public BufferedImage getJBufferedImage() {
            throw new StackOverflowError("Simulated fatal error during prepackDecodedImage");
        }
    }

    private static BufferedImage buildSyntheticLargeImage(final int width, final int height, final int type) {
        final BufferedImage img = new BufferedImage(width, height, type);
        if (type == BufferedImage.TYPE_4BYTE_ABGR) {
            final byte[] data = ((DataBufferByte) img.getRaster().getDataBuffer()).getData();
            int idx = 0;
            for (int y = 0; y < height; y++) {
                final int a = (y * 13 + 7) & 0xFF;
                for (int x = 0; x < width; x++) {
                    data[idx++] = (byte) a;
                    data[idx++] = (byte) ((x * 29 + y) & 0xFF);
                    data[idx++] = (byte) ((x * 13 + y * 7) & 0xFF);
                    data[idx++] = (byte) ((x * 5 + 3) & 0xFF);
                }
            }
            return img;
        }
        final int[] data = ((DataBufferInt) img.getRaster().getDataBuffer()).getData();
        final boolean premul = type == BufferedImage.TYPE_INT_ARGB_PRE;
        for (int y = 0; y < height; y++) {
            final int a = (y * 13 + 7) & 0xFF;
            final int rowBase = y * width;
            for (int x = 0; x < width; x++) {
                final int r = (x * 5 + 3) & 0xFF;
                final int g = (x * 13 + y * 7) & 0xFF;
                final int b = (x * 29 + y) & 0xFF;
                if (premul) {
                    final int pr = (r * a + 127) / 255;
                    final int pg = (g * a + 127) / 255;
                    final int pb = (b * a + 127) / 255;
                    data[rowBase + x] = (a << 24) | (pr << 16) | (pg << 8) | pb;
                } else {
                    data[rowBase + x] = (a << 24) | (r << 16) | (g << 8) | b;
                }
            }
        }
        return img;
    }

    private static void assertBufferBytesEqual(final ByteBuffer expected, final ByteBuffer actual, final int length) {
        final byte[] expectedBytes = new byte[length];
        final byte[] actualBytes = new byte[length];
        expected.duplicate().get(expectedBytes);
        actual.duplicate().get(actualBytes);
        assertArrayEquals(expectedBytes, actualBytes);
    }

    private static final class RejectingExecutorService extends AbstractExecutorService {
        @Override
        public void execute(final Runnable command) {
            throw new RejectedExecutionException("saturated");
        }

        @Override
        public void shutdown() {}

        @Override
        public List<Runnable> shutdownNow() {
            return Collections.emptyList();
        }

        @Override
        public boolean isShutdown() {
            return false;
        }

        @Override
        public boolean isTerminated() {
            return false;
        }

        @Override
        public boolean awaitTermination(final long timeout, final TimeUnit unit) {
            return true;
        }
    }

    private static byte[] reassembleStrips(final List<byte[]> strips, final int width, final int height) {
        final byte[] out = new byte[width * height * 4];
        int offset = 0;
        for (final byte[] strip : strips) {
            System.arraycopy(strip, 0, out, offset, strip.length);
            offset += strip.length;
        }
        assertEquals(out.length, offset);
        return out;
    }

    private static final class FakeJoglEnv {
        final Object gl3;
        final Object shader;
        private final Class<?> shaderClass;
        private final BiConsumer<Object, String> errorCallback;
        final List<Long> allocSizes = new ArrayList<>();
        final List<byte[]> texImage2dUploads = new ArrayList<>();
        final List<byte[]> subImages = new ArrayList<>();
        final List<Integer> subImageYOffsets = new ArrayList<>();
        final List<Integer> subImageHeights = new ArrayList<>();
        final List<Integer> deletedTextures = new ArrayList<>();
        final List<String> checkGlErrorLabels = new ArrayList<>();
        int unpackAlignment = 4;
        int unpackRowLength;
        int unpackSkipRows;
        int unpackSkipPixels;
        int uploadObservedAlignment;
        int uploadObservedRowLength;
        int uploadObservedSkipRows;
        int uploadObservedSkipPixels;
        int glGetIntegervCalls;
        int checkGlErrorCalls;
        int pixelStoreCalls;
        int alignmentPixelStoreCalls;
        int glEnableCalls;
        int isGl3Calls;
        int isGl2Gl3Calls;
        int isGlCoreCalls;
        int isGl2Calls;
        int isExtensionAvailableCalls;
        int minFilter;
        int magFilter;
        int wrapS;
        int wrapT;
        int boundTexture;
        boolean mipmapGenerated;
        boolean throwOnTexImage2D;
        boolean throwOnSubImage;
        final AtomicInteger nextTexId = new AtomicInteger(100);

        private FakeJoglEnv(
                final Object gl3,
                final Object shader,
                final Class<?> shaderClass,
                final BiConsumer<Object, String> errorCallback) {
            this.gl3 = gl3;
            this.shader = shader;
            this.shaderClass = shaderClass;
            this.errorCallback = errorCallback;
        }

        Object newShader() throws Exception {
            return shaderClass.getConstructor(BiConsumer.class).newInstance(errorCallback);
        }

        void resetRecording(final int align, final int rowLen, final int skipRows, final int skipPixels) {
            allocSizes.clear();
            texImage2dUploads.clear();
            subImages.clear();
            subImageYOffsets.clear();
            subImageHeights.clear();
            deletedTextures.clear();
            checkGlErrorLabels.clear();
            unpackAlignment = align;
            unpackRowLength = rowLen;
            unpackSkipRows = skipRows;
            unpackSkipPixels = skipPixels;
            uploadObservedAlignment = -1;
            uploadObservedRowLength = -1;
            uploadObservedSkipRows = -1;
            uploadObservedSkipPixels = -1;
            glGetIntegervCalls = 0;
            checkGlErrorCalls = 0;
            pixelStoreCalls = 0;
            alignmentPixelStoreCalls = 0;
            glEnableCalls = 0;
            minFilter = 0;
            magFilter = 0;
            wrapS = 0;
            wrapT = 0;
            boundTexture = 0;
            mipmapGenerated = false;
        }

        static FakeJoglEnv create(final boolean isGl3Mode) throws Exception {
            return create(isGl3Mode, false, false, true);
        }

        static FakeJoglEnv create(
                final boolean isGl3Mode,
                final boolean isGlCoreMode,
                final boolean isGl2Mode,
                final boolean extGlVersion12Available)
                throws Exception {
            final Map<String, byte[]> stubClasses = buildJoglStubs();
            final ClassLoader stubLoader = new ClassLoader(DirectTextureUploadParityTest.class.getClassLoader()) {
                @Override
                protected Class<?> loadClass(final String name, final boolean resolve) throws ClassNotFoundException {
                    synchronized (getClassLoadingLock(name)) {
                        Class<?> loaded = findLoadedClass(name);
                        if (loaded == null) {
                            final byte[] bytes = stubClasses.get(name);
                            if (bytes != null) {
                                loaded = defineClass(name, bytes, 0, bytes.length);
                            } else {
                                return super.loadClass(name, resolve);
                            }
                        }
                        if (resolve) {
                            resolveClass(loaded);
                        }
                        return loaded;
                    }
                }
            };
            final Class<?> gl3Class = stubLoader.loadClass("com.jogamp.opengl.GL3");
            final Class<?> glProfileClass = stubLoader.loadClass("com.jogamp.opengl.GLProfile");
            final Class<?> textureClass = stubLoader.loadClass("com.jogamp.opengl.util.texture.Texture");
            final Class<?> textureIoClass = stubLoader.loadClass("com.jogamp.opengl.util.texture.TextureIO");
            final Class<?> shaderClass = stubLoader.loadClass("test.FakeShader");

            final FakeJoglEnv[] holder = new FakeJoglEnv[1];
            final Object glProfile = glProfileClass.getConstructor().newInstance();
            final Object texInstance = textureClass.getConstructor().newInstance();
            final Object gl3Proxy = java.lang.reflect.Proxy.newProxyInstance(
                    stubLoader, new Class<?>[] {gl3Class}, (proxy, method, args) -> {
                        final FakeJoglEnv env = holder[0];
                        return switch (method.getName()) {
                            case "getGLProfile" -> glProfile;
                            case "isGL3" -> {
                                env.isGl3Calls++;
                                yield isGl3Mode;
                            }
                            case "isGL2GL3" -> {
                                env.isGl2Gl3Calls++;
                                yield true;
                            }
                            case "isGLcore" -> {
                                env.isGlCoreCalls++;
                                yield isGlCoreMode;
                            }
                            case "isGL2" -> {
                                env.isGl2Calls++;
                                yield isGl2Mode;
                            }
                            case "isExtensionAvailable" -> {
                                env.isExtensionAvailableCalls++;
                                yield extGlVersion12Available;
                            }
                            case "glEnable" -> {
                                env.glEnableCalls++;
                                yield null;
                            }
                            case "glGenTextures" -> {
                                final int[] ids = (int[]) args[1];
                                ids[(int) args[2]] = env.nextTexId.getAndIncrement();
                                yield null;
                            }
                            case "glDeleteTextures" -> {
                                final int[] ids = (int[]) args[1];
                                env.deletedTextures.add(ids[(int) args[2]]);
                                yield null;
                            }
                            case "glBindTexture" -> {
                                env.boundTexture = (int) args[1];
                                yield null;
                            }
                            case "glTexImage2D" -> {
                                if (env.throwOnTexImage2D) {
                                    throw new RuntimeException("injected glTexImage2D failure");
                                }
                                env.allocSizes.add((long) (int) args[3] * (int) args[4] * 4L);
                                if (args[8] instanceof ByteBuffer buf) {
                                    env.uploadObservedAlignment = env.unpackAlignment;
                                    env.uploadObservedRowLength = env.unpackRowLength;
                                    env.uploadObservedSkipRows = env.unpackSkipRows;
                                    env.uploadObservedSkipPixels = env.unpackSkipPixels;
                                    final byte[] copy = new byte[buf.remaining()];
                                    buf.slice().get(copy);
                                    env.texImage2dUploads.add(copy);
                                }
                                yield null;
                            }
                            case "glTexSubImage2D" -> {
                                if (env.throwOnSubImage) {
                                    throw new RuntimeException("injected glTexSubImage2D failure");
                                }
                                env.uploadObservedAlignment = env.unpackAlignment;
                                env.uploadObservedRowLength = env.unpackRowLength;
                                env.uploadObservedSkipRows = env.unpackSkipRows;
                                env.uploadObservedSkipPixels = env.unpackSkipPixels;
                                final ByteBuffer buf = (ByteBuffer) args[8];
                                final byte[] copy = new byte[buf.remaining()];
                                buf.slice().get(copy);
                                env.subImageYOffsets.add((int) args[3]);
                                env.subImageHeights.add((int) args[5]);
                                env.subImages.add(copy);
                                yield null;
                            }
                            case "glGetIntegerv" -> {
                                env.glGetIntegervCalls++;
                                final int pname = (int) args[0];
                                final int[] out = (int[]) args[1];
                                final int off = (int) args[2];
                                out[off] = switch (pname) {
                                    case DirectTextureUploadBridge.GL_UNPACK_ALIGNMENT -> env.unpackAlignment;
                                    case DirectTextureUploadBridge.GL_UNPACK_ROW_LENGTH -> env.unpackRowLength;
                                    case DirectTextureUploadBridge.GL_UNPACK_SKIP_ROWS -> env.unpackSkipRows;
                                    case DirectTextureUploadBridge.GL_UNPACK_SKIP_PIXELS -> env.unpackSkipPixels;
                                    default -> 0;
                                };
                                yield null;
                            }
                            case "glPixelStorei" -> {
                                final int pname = (int) args[0];
                                final int val = (int) args[1];
                                env.pixelStoreCalls++;
                                switch (pname) {
                                    case DirectTextureUploadBridge.GL_UNPACK_ALIGNMENT -> {
                                        env.alignmentPixelStoreCalls++;
                                        env.unpackAlignment = val;
                                    }
                                    case DirectTextureUploadBridge.GL_UNPACK_ROW_LENGTH -> env.unpackRowLength = val;
                                    case DirectTextureUploadBridge.GL_UNPACK_SKIP_ROWS -> env.unpackSkipRows = val;
                                    case DirectTextureUploadBridge.GL_UNPACK_SKIP_PIXELS -> env.unpackSkipPixels = val;
                                    default -> {}
                                }
                                yield null;
                            }
                            case "glTexParameteri" -> {
                                final int pname = (int) args[1];
                                final int val = (int) args[2];
                                switch (pname) {
                                    case DirectTextureUploadBridge.GL_TEXTURE_MIN_FILTER -> env.minFilter = val;
                                    case DirectTextureUploadBridge.GL_TEXTURE_MAG_FILTER -> env.magFilter = val;
                                    case DirectTextureUploadBridge.GL_TEXTURE_WRAP_S -> env.wrapS = val;
                                    case DirectTextureUploadBridge.GL_TEXTURE_WRAP_T -> env.wrapT = val;
                                    default -> {}
                                }
                                yield null;
                            }
                            case "glGenerateMipmap" -> {
                                env.mipmapGenerated = true;
                                yield null;
                            }
                            default -> null;
                        };
                    });
            textureIoClass.getField("NEXT_TEXTURE").set(null, texInstance);
            final BiConsumer<Object, String> errorCallback = (gl, label) -> {
                final FakeJoglEnv env = holder[0];
                if (env != null) {
                    env.checkGlErrorCalls++;
                    env.checkGlErrorLabels.add(label);
                }
            };
            final Object shaderInstance =
                    shaderClass.getConstructor(BiConsumer.class).newInstance(errorCallback);
            final FakeJoglEnv env = new FakeJoglEnv(gl3Proxy, shaderInstance, shaderClass, errorCallback);
            holder[0] = env;
            return env;
        }

        private static Map<String, byte[]> buildJoglStubs() {
            final Map<String, byte[]> map = new HashMap<>();
            map.put("com.jogamp.opengl.GLProfile", emitSimpleClass("com/jogamp/opengl/GLProfile", null));
            map.put(
                    "com.jogamp.opengl.util.texture.TextureData$Flusher",
                    emitInterface("com/jogamp/opengl/util/texture/TextureData$Flusher"));
            map.put("com.jogamp.opengl.GL", emitGlInterface());
            map.put("com.jogamp.opengl.GL3", emitInterface("com/jogamp/opengl/GL3", "com/jogamp/opengl/GL"));
            map.put("com.jogamp.opengl.util.texture.TextureData", emitTextureDataStub());
            map.put("com.jogamp.opengl.util.texture.Texture", emitTextureStub());
            map.put("com.jogamp.opengl.util.texture.TextureIO", emitTextureIoStub());
            map.put("test.FakeShader", emitFakeShaderStub());
            return map;
        }

        private static byte[] emitSimpleClass(final String internalName, final String[] ifaces) {
            final org.objectweb.asm.ClassWriter cw = new org.objectweb.asm.ClassWriter(0);
            cw.visit(
                    org.objectweb.asm.Opcodes.V17,
                    org.objectweb.asm.Opcodes.ACC_PUBLIC,
                    internalName,
                    null,
                    "java/lang/Object",
                    ifaces);
            final var mv = cw.visitMethod(org.objectweb.asm.Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
            mv.visitCode();
            mv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 0);
            mv.visitMethodInsn(org.objectweb.asm.Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
            mv.visitInsn(org.objectweb.asm.Opcodes.RETURN);
            mv.visitMaxs(1, 1);
            mv.visitEnd();
            cw.visitEnd();
            return cw.toByteArray();
        }

        private static byte[] emitInterface(final String internalName, final String... parents) {
            final org.objectweb.asm.ClassWriter cw = new org.objectweb.asm.ClassWriter(0);
            cw.visit(
                    org.objectweb.asm.Opcodes.V17,
                    org.objectweb.asm.Opcodes.ACC_PUBLIC
                            | org.objectweb.asm.Opcodes.ACC_INTERFACE
                            | org.objectweb.asm.Opcodes.ACC_ABSTRACT,
                    internalName,
                    null,
                    "java/lang/Object",
                    parents);
            cw.visitEnd();
            return cw.toByteArray();
        }

        private static byte[] emitGlInterface() {
            final org.objectweb.asm.ClassWriter cw = new org.objectweb.asm.ClassWriter(0);
            cw.visit(
                    org.objectweb.asm.Opcodes.V17,
                    org.objectweb.asm.Opcodes.ACC_PUBLIC
                            | org.objectweb.asm.Opcodes.ACC_INTERFACE
                            | org.objectweb.asm.Opcodes.ACC_ABSTRACT,
                    "com/jogamp/opengl/GL",
                    null,
                    "java/lang/Object",
                    null);
            final String[][] methods = {
                {"getGLProfile", "()Lcom/jogamp/opengl/GLProfile;"},
                {"isGL3", "()Z"},
                {"isGL2GL3", "()Z"},
                {"isGLcore", "()Z"},
                {"isGL2", "()Z"},
                {"isExtensionAvailable", "(Ljava/lang/String;)Z"},
                {"glGenTextures", "(I[II)V"},
                {"glDeleteTextures", "(I[II)V"},
                {"glBindTexture", "(II)V"},
                {"glEnable", "(I)V"},
                {"glGenerateMipmap", "(I)V"},
                {"glGetIntegerv", "(I[II)V"},
                {"glPixelStorei", "(II)V"},
                {"glTexParameteri", "(III)V"},
                {"glTexImage2D", "(IIIIIIIILjava/nio/Buffer;)V"},
                {"glTexSubImage2D", "(IIIIIIIILjava/nio/Buffer;)V"},
            };
            for (final String[] sig : methods) {
                cw.visitMethod(
                                org.objectweb.asm.Opcodes.ACC_PUBLIC | org.objectweb.asm.Opcodes.ACC_ABSTRACT,
                                sig[0],
                                sig[1],
                                null,
                                null)
                        .visitEnd();
            }
            cw.visitEnd();
            return cw.toByteArray();
        }

        private static byte[] emitTextureDataStub() {
            final org.objectweb.asm.ClassWriter cw = new org.objectweb.asm.ClassWriter(0);
            cw.visit(
                    org.objectweb.asm.Opcodes.V17,
                    org.objectweb.asm.Opcodes.ACC_PUBLIC,
                    "com/jogamp/opengl/util/texture/TextureData",
                    null,
                    "java/lang/Object",
                    null);
            final var mv = cw.visitMethod(
                    org.objectweb.asm.Opcodes.ACC_PUBLIC,
                    "<init>",
                    "(Lcom/jogamp/opengl/GLProfile;IIIIIIZZZLjava/nio/Buffer;Lcom/jogamp/opengl/util/texture/TextureData$Flusher;)V",
                    null,
                    null);
            mv.visitCode();
            mv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 0);
            mv.visitMethodInsn(org.objectweb.asm.Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
            mv.visitInsn(org.objectweb.asm.Opcodes.RETURN);
            mv.visitMaxs(1, 13);
            mv.visitEnd();
            cw.visitEnd();
            return cw.toByteArray();
        }

        private static byte[] emitTextureStub() {
            final org.objectweb.asm.ClassWriter cw = new org.objectweb.asm.ClassWriter(0);
            cw.visit(
                    org.objectweb.asm.Opcodes.V17,
                    org.objectweb.asm.Opcodes.ACC_PUBLIC,
                    "com/jogamp/opengl/util/texture/Texture",
                    null,
                    "java/lang/Object",
                    null);
            final var init = cw.visitMethod(org.objectweb.asm.Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
            init.visitCode();
            init.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 0);
            init.visitMethodInsn(org.objectweb.asm.Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
            init.visitInsn(org.objectweb.asm.Opcodes.RETURN);
            init.visitMaxs(1, 1);
            init.visitEnd();
            final var auto = cw.visitMethod(
                    org.objectweb.asm.Opcodes.ACC_PUBLIC, "isUsingAutoMipmapGeneration", "()Z", null, null);
            auto.visitCode();
            auto.visitInsn(org.objectweb.asm.Opcodes.ICONST_0);
            auto.visitInsn(org.objectweb.asm.Opcodes.IRETURN);
            auto.visitMaxs(1, 1);
            auto.visitEnd();
            final var en = cw.visitMethod(
                    org.objectweb.asm.Opcodes.ACC_PUBLIC, "enable", "(Lcom/jogamp/opengl/GL;)V", null, null);
            en.visitCode();
            en.visitInsn(org.objectweb.asm.Opcodes.RETURN);
            en.visitMaxs(1, 2);
            en.visitEnd();
            final var bind = cw.visitMethod(
                    org.objectweb.asm.Opcodes.ACC_PUBLIC, "bind", "(Lcom/jogamp/opengl/GL;)V", null, null);
            bind.visitCode();
            bind.visitInsn(org.objectweb.asm.Opcodes.RETURN);
            bind.visitMaxs(1, 2);
            bind.visitEnd();
            final var getObj0 =
                    cw.visitMethod(org.objectweb.asm.Opcodes.ACC_PUBLIC, "getTextureObject", "()I", null, null);
            getObj0.visitCode();
            getObj0.visitIntInsn(org.objectweb.asm.Opcodes.BIPUSH, 77);
            getObj0.visitInsn(org.objectweb.asm.Opcodes.IRETURN);
            getObj0.visitMaxs(1, 1);
            getObj0.visitEnd();
            final var getObj1 = cw.visitMethod(
                    org.objectweb.asm.Opcodes.ACC_PUBLIC, "getTextureObject", "(Lcom/jogamp/opengl/GL;)I", null, null);
            getObj1.visitCode();
            getObj1.visitIntInsn(org.objectweb.asm.Opcodes.BIPUSH, 77);
            getObj1.visitInsn(org.objectweb.asm.Opcodes.IRETURN);
            getObj1.visitMaxs(1, 2);
            getObj1.visitEnd();
            cw.visitEnd();
            return cw.toByteArray();
        }

        private static byte[] emitTextureIoStub() {
            final org.objectweb.asm.ClassWriter cw = new org.objectweb.asm.ClassWriter(0);
            cw.visit(
                    org.objectweb.asm.Opcodes.V17,
                    org.objectweb.asm.Opcodes.ACC_PUBLIC,
                    "com/jogamp/opengl/util/texture/TextureIO",
                    null,
                    "java/lang/Object",
                    null);
            cw.visitField(
                            org.objectweb.asm.Opcodes.ACC_PUBLIC | org.objectweb.asm.Opcodes.ACC_STATIC,
                            "NEXT_TEXTURE",
                            "Lcom/jogamp/opengl/util/texture/Texture;",
                            null,
                            null)
                    .visitEnd();
            final var mv = cw.visitMethod(
                    org.objectweb.asm.Opcodes.ACC_PUBLIC | org.objectweb.asm.Opcodes.ACC_STATIC,
                    "newTexture",
                    "(Lcom/jogamp/opengl/GL;Lcom/jogamp/opengl/util/texture/TextureData;)Lcom/jogamp/opengl/util/texture/Texture;",
                    null,
                    null);
            mv.visitCode();
            mv.visitFieldInsn(
                    org.objectweb.asm.Opcodes.GETSTATIC,
                    "com/jogamp/opengl/util/texture/TextureIO",
                    "NEXT_TEXTURE",
                    "Lcom/jogamp/opengl/util/texture/Texture;");
            mv.visitInsn(org.objectweb.asm.Opcodes.ARETURN);
            mv.visitMaxs(1, 2);
            mv.visitEnd();
            cw.visitEnd();
            return cw.toByteArray();
        }

        private static byte[] emitFakeShaderStub() {
            final org.objectweb.asm.ClassWriter cw = new org.objectweb.asm.ClassWriter(0);
            cw.visit(
                    org.objectweb.asm.Opcodes.V17,
                    org.objectweb.asm.Opcodes.ACC_PUBLIC,
                    "test/FakeShader",
                    null,
                    "java/lang/Object",
                    null);
            cw.visitField(
                            org.objectweb.asm.Opcodes.ACC_PRIVATE | org.objectweb.asm.Opcodes.ACC_FINAL,
                            "callback",
                            "Ljava/util/function/BiConsumer;",
                            null,
                            null)
                    .visitEnd();
            final var init = cw.visitMethod(
                    org.objectweb.asm.Opcodes.ACC_PUBLIC, "<init>", "(Ljava/util/function/BiConsumer;)V", null, null);
            init.visitCode();
            init.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 0);
            init.visitMethodInsn(org.objectweb.asm.Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
            init.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 0);
            init.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 1);
            init.visitFieldInsn(
                    org.objectweb.asm.Opcodes.PUTFIELD,
                    "test/FakeShader",
                    "callback",
                    "Ljava/util/function/BiConsumer;");
            init.visitInsn(org.objectweb.asm.Opcodes.RETURN);
            init.visitMaxs(2, 2);
            init.visitEnd();
            final var err = cw.visitMethod(
                    org.objectweb.asm.Opcodes.ACC_PUBLIC,
                    "a",
                    "(Lcom/jogamp/opengl/GL;Ljava/lang/String;Z)I",
                    null,
                    null);
            err.visitCode();
            err.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 0);
            err.visitFieldInsn(
                    org.objectweb.asm.Opcodes.GETFIELD,
                    "test/FakeShader",
                    "callback",
                    "Ljava/util/function/BiConsumer;");
            err.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 1);
            err.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 2);
            err.visitMethodInsn(
                    org.objectweb.asm.Opcodes.INVOKEINTERFACE,
                    "java/util/function/BiConsumer",
                    "accept",
                    "(Ljava/lang/Object;Ljava/lang/Object;)V",
                    true);
            err.visitInsn(org.objectweb.asm.Opcodes.ICONST_0);
            err.visitInsn(org.objectweb.asm.Opcodes.IRETURN);
            err.visitMaxs(3, 4);
            err.visitEnd();
            cw.visitEnd();
            return cw.toByteArray();
        }
    }

    private static int[] drawReferenceArgb(final BufferedImage src) {
        final BufferedImage dst = new BufferedImage(src.getWidth(), src.getHeight(), BufferedImage.TYPE_INT_ARGB);
        final Graphics2D g = dst.createGraphics();
        g.setComposite(AlphaComposite.Src);
        g.drawImage(src, 0, 0, null);
        g.dispose();
        return dst.getRGB(0, 0, src.getWidth(), src.getHeight(), null, 0, src.getWidth());
    }

    private static byte[] referencePremulRgba(
            final BufferedImage src, final int dstW, final int dstH, final boolean flipY) {
        final ComponentColorModel rgbaPremul = new ComponentColorModel(
                ColorSpace.getInstance(ColorSpace.CS_sRGB),
                new int[] {8, 8, 8, 8},
                true,
                true,
                Transparency.TRANSLUCENT,
                DataBuffer.TYPE_BYTE);
        final BufferedImage canvas =
                new BufferedImage(rgbaPremul, rgbaPremul.createCompatibleWritableRaster(dstW, dstH), true, null);
        final Graphics2D g = canvas.createGraphics();
        g.setComposite(AlphaComposite.Src);
        if (flipY) {
            g.translate(0.0, src.getHeight());
            g.scale(1.0, -1.0);
        }
        g.drawImage(src, 0, 0, null);
        g.dispose();
        final Raster r = canvas.getRaster();
        return ((java.awt.image.DataBufferByte) r.getDataBuffer()).getData();
    }
}
