package dev.turboism.adapter.cubism.optimization.modelopen;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

final class ImageDecodeAndArchiveParityTest {

    private static final long AWAIT_SECONDS = 5L;

    @AfterEach
    void tearDown() {
        ModelOpenFlowBridge.abortDocumentLoad();
        DirectTextureUploadBridge.releaseRetainedState();
    }

    @Test
    void memoryCacheStreamDecodesPngIdenticallyWithoutChangingGlobalImageIoFlag() throws Exception {
        final boolean initialUseCache = ImageIO.getUseCache();
        final BufferedImage expected = new BufferedImage(37, 29, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < expected.getHeight(); y++) {
            for (int x = 0; x < expected.getWidth(); x++) {
                expected.setRGB(x, y, ((x * 7 + y * 13) & 0xFF) << 24 | (x * 5) << 16 | (y * 9) << 8 | 0xC3);
            }
        }
        final ByteArrayOutputStream pngOut = new ByteArrayOutputStream();
        assertTrue(ImageIO.write(expected, "png", pngOut));
        final byte[] pngBytes = pngOut.toByteArray();

        final ByteArrayInputStream bais = new ByteArrayInputStream(pngBytes);
        final BufferedImage decoded = ImageDecodeBridge.readBufferedImage(bais, bais);
        assertNotNull(decoded);
        assertArrayEquals(expected.getRGB(0, 0, 37, 29, null, 0, 37), decoded.getRGB(0, 0, 37, 29, null, 0, 37));

        final ByteArrayInputStream empty = new ByteArrayInputStream(new byte[] {1, 2, 3, 4});
        final var prepared = ImageDecodeBridge.preparePng(pngBytes);
        final var pixels = prepared.during(() -> {
            try {
                final var different = new ByteArrayInputStream(empty.readAllBytes());
                assertNull(ImageDecodeBridge.readBufferedImage(different, different, BufferedImage.TYPE_INT_ARGB));
                final var matching = new ByteArrayInputStream(pngBytes.clone());
                return ImageDecodeBridge.readBufferedImage(matching, matching, BufferedImage.TYPE_INT_ARGB);
            } catch (IOException failure) {
                throw new AssertionError(failure);
            }
        });
        assertArrayEquals(
                ((java.awt.image.DataBufferInt) expected.getRaster().getDataBuffer()).getData(),
                ((java.awt.image.DataBufferInt) pixels.getRaster().getDataBuffer()).getData());
        empty.reset();
        assertNull(ImageDecodeBridge.readBufferedImage(empty, empty));
        assertEquals(initialUseCache, ImageIO.getUseCache());
    }

    @Test
    void rawAndSizedZipReadsReturnExactBytesAndHandleShortOrUnknownEntries() throws Exception {
        final byte[] payload =
                "CubismArchivePayload_0123456789ABCDEF".repeat(250).getBytes(StandardCharsets.UTF_8);

        final InputStream rawStream = ArchiveReadBridge.wrapRawBytes(payload);
        final byte[] directClaim = ArchiveReadBridge.readAllBytes(rawStream);
        assertSame(payload, directClaim);
        assertEquals(-1, rawStream.read());

        final InputStream partialRaw = ArchiveReadBridge.wrapRawBytes(payload);
        assertEquals(payload[0] & 0xFF, partialRaw.read());
        final byte[] remainder = ArchiveReadBridge.readAllBytes(partialRaw);
        assertEquals(payload.length - 1, remainder.length);
        assertArrayEquals(java.util.Arrays.copyOfRange(payload, 1, payload.length), remainder);

        final ByteArrayOutputStream zipBuf = new ByteArrayOutputStream();
        try (ZipOutputStream zos = new ZipOutputStream(zipBuf)) {
            final ZipEntry entry = new ZipEntry("model.xml");
            entry.setSize(payload.length);
            zos.putNextEntry(entry);
            zos.write(payload);
            zos.closeEntry();
        }
        try (ZipInputStream zis = new ZipInputStream(new ByteArrayInputStream(zipBuf.toByteArray()))) {
            final ZipEntry entry = zis.getNextEntry();
            final InputStream wrapped = ArchiveReadBridge.wrapZipEntry(zis, entry);
            assertArrayEquals(payload, ArchiveReadBridge.readAllBytes(wrapped));
        }
    }

    @Test
    void factorySetupTokenConsumesOnlyMatchingUnmutatedModelAndPoolBoundsHold() {
        final Object modelA = new Object();
        final Object modelB = new Object();
        ModelOpenFlowBridge.beginFactoryOpen();
        ModelOpenFlowBridge.markFactorySetupCompleted(modelA);
        assertFalse(ModelOpenFlowBridge.consumeFactorySetupCompleted(modelB));
        assertFalse(ModelOpenFlowBridge.consumeFactorySetupCompleted(modelA));

        ModelOpenFlowBridge.markFactorySetupCompleted(modelA);
        assertTrue(ModelOpenFlowBridge.consumeFactorySetupCompleted(modelA));
        assertFalse(ModelOpenFlowBridge.consumeFactorySetupCompleted(modelA));

        ModelOpenFlowBridge.markFactorySetupCompleted(modelA);
        ModelOpenFlowBridge.beginFactoryOpen();
        assertFalse(ModelOpenFlowBridge.consumeFactorySetupCompleted(modelA));

        assertEquals(2, ImageDecodeBridge.computeWorkerCount(1));
        assertEquals(2, ImageDecodeBridge.computeWorkerCount(3));
        assertEquals(6, ImageDecodeBridge.computeWorkerCount(7));
        assertEquals(6, ImageDecodeBridge.computeWorkerCount(32));

        assertEquals(33_554_432L, ImageDecodeBridge.computeMaxInFlightPixels(0L));
        assertEquals(33_554_432L, ImageDecodeBridge.computeMaxInFlightPixels(512L << 20));
        assertEquals(33_554_432L, ImageDecodeBridge.computeMaxInFlightPixels(1L << 30));
        assertEquals(67_108_864L, ImageDecodeBridge.computeMaxInFlightPixels(2L << 30));
        assertEquals(134_217_728L, ImageDecodeBridge.computeMaxInFlightPixels(4L << 30));
        assertEquals(201_326_592L, ImageDecodeBridge.computeMaxInFlightPixels(6L << 30));
        assertEquals(201_326_592L, ImageDecodeBridge.computeMaxInFlightPixels(Long.MAX_VALUE));
    }

    @Test
    void immutableImageStreamClaimsBackingArrayZeroCopyAndPreservesProgressWrapper() throws Exception {
        final BufferedImage expected = new BufferedImage(23, 19, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < expected.getHeight(); y++) {
            for (int x = 0; x < expected.getWidth(); x++) {
                expected.setRGB(x, y, ((x * 9 + y * 3) & 0xFF) << 24 | (x * 11) << 16 | (y * 7) << 8 | 0x5A);
            }
        }
        final ByteArrayOutputStream pngOut = new ByteArrayOutputStream();
        assertTrue(ImageIO.write(expected, "png", pngOut));
        final byte[] pngBytes = pngOut.toByteArray();
        final byte[] snapshot = pngBytes.clone();

        final ByteArrayInputStream directStream = ImageDecodeBridge.wrapImmutableImageBytes(pngBytes);
        assertSame(pngBytes, ImageDecodeBridge.extractRawBytes(directStream));
        assertEquals(-1, directStream.read());

        final ByteArrayInputStream partialStream = ImageDecodeBridge.wrapImmutableImageBytes(pngBytes);
        assertEquals(pngBytes[0] & 0xFF, partialStream.read());
        assertArrayEquals(
                Arrays.copyOfRange(pngBytes, 1, pngBytes.length), ImageDecodeBridge.extractRawBytes(partialStream));

        final ByteArrayInputStream decodeStream = ImageDecodeBridge.wrapImmutableImageBytes(pngBytes);
        final BufferedImage directDecoded =
                ImageDecodeBridge.readBufferedImage(decodeStream, decodeStream, BufferedImage.TYPE_INT_ARGB);
        assertNotNull(directDecoded);
        assertEquals(BufferedImage.TYPE_INT_ARGB, directDecoded.getType());
        assertArrayEquals(expected.getRGB(0, 0, 23, 19, null, 0, 23), directDecoded.getRGB(0, 0, 23, 19, null, 0, 23));
        assertArrayEquals(snapshot, pngBytes);

        final AtomicInteger bytesThroughWrapper = new AtomicInteger();
        final ByteArrayInputStream originalStream = ImageDecodeBridge.wrapImmutableImageBytes(pngBytes);
        final InputStream progressWrapped = new FilterInputStream(originalStream) {
            @Override
            public int read() throws IOException {
                final int b = super.read();
                if (b >= 0) {
                    bytesThroughWrapper.incrementAndGet();
                }
                return b;
            }

            @Override
            public int read(final byte[] b, final int off, final int len) throws IOException {
                final int n = super.read(b, off, len);
                if (n > 0) {
                    bytesThroughWrapper.addAndGet(n);
                }
                return n;
            }
        };
        final BufferedImage wrappedDecoded =
                ImageDecodeBridge.readBufferedImage(progressWrapped, originalStream, BufferedImage.TYPE_INT_ARGB);
        assertNotNull(wrappedDecoded);
        assertEquals(pngBytes.length, bytesThroughWrapper.get());
        assertArrayEquals(expected.getRGB(0, 0, 23, 19, null, 0, 23), wrappedDecoded.getRGB(0, 0, 23, 19, null, 0, 23));
    }

    @Test
    void atlasModePostSetupPrepacksPremultipliedAtlasesAndSkipsNonPremultipliedAndOversized() throws Exception {
        DirectTextureUploadBridge.releaseRetainedState();
        ModelOpenFlowBridge.beginFactoryOpen();
        final long sessionId = ModelOpenFlowBridge.loadSessionGeneration();

        final PredecodePriorityOrderTest.StubTextureFixture fixture =
                new PredecodePriorityOrderTest.StubTextureFixture(true);
        final ExecutorService pool = ImageDecodeBridge.createPredecodePool(
                1, ImageDecodeBridge.MAX_PREDECODE_QUEUE_CAPACITY, fixture.loader);
        try {
            final BufferedImage premulAtlasImg = new BufferedImage(30, 18, BufferedImage.TYPE_INT_ARGB);
            premulAtlasImg.setRGB(0, 0, 0x80FF4020);
            final BufferedImage nonPremulAtlasImg = new BufferedImage(24, 24, BufferedImage.TYPE_INT_ARGB);
            nonPremulAtlasImg.setRGB(0, 0, 0xFF102030);
            // Aligning 16x16 to mipmapLevel=8192 yields 8192x8192 (256 MiB > 64 MiB MAX_SINGLE_PREPACK_BYTES).
            final BufferedImage oversizedAtlasImg = new BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB);
            oversizedAtlasImg.setRGB(0, 0, 0xFF445566);

            final AtomicInteger premulCalls = new AtomicInteger();
            final AtomicInteger nonPremulCalls = new AtomicInteger();
            final AtomicInteger oversizedCalls = new AtomicInteger();
            final AtomicInteger unusedModelImgCalls = new AtomicInteger();

            final Object premulAtlasRes = fixture.newImageResource(
                    30, 18, premulCalls::incrementAndGet, fixture.newWritableImage(premulAtlasImg));
            final Object nonPremulAtlasRes = fixture.newImageResource(
                    24, 24, nonPremulCalls::incrementAndGet, fixture.newWritableImage(nonPremulAtlasImg));
            final Object oversizedAtlasRes = fixture.newImageResource(
                    16, 16, oversizedCalls::incrementAndGet, fixture.newWritableImage(oversizedAtlasImg));
            final Object unusedModelImage =
                    fixture.newModelImage(fixture.newImageResource(32, 32, unusedModelImgCalls::incrementAndGet));

            final Object manager = fixture.newTextureManager(
                    List.of(
                            fixture.newAtlas(premulAtlasRes),
                            fixture.newAtlas(nonPremulAtlasRes),
                            fixture.newAtlas(oversizedAtlasRes)),
                    List.of(),
                    List.of(unusedModelImage),
                    Boolean.FALSE);

            final Object premulMesh = fixture.newArtMesh(null, fixture.newGTexture(premulAtlasRes, 16, true));
            final Object nonPremulMesh = fixture.newArtMesh(null, fixture.newGTexture(nonPremulAtlasRes, 16, false));
            final Object oversizedMesh = fixture.newArtMesh(null, fixture.newGTexture(oversizedAtlasRes, 8192, true));
            final Object modelSource =
                    fixture.newModelSource(manager, List.of(premulMesh, nonPremulMesh, oversizedMesh));

            // Pre-setup (afterSetup=false) in atlas mode decodes atlases in Tier 0 without prepacking.
            ImageDecodeBridge.scheduleModelSourcePredecode(modelSource, false, sessionId, pool);
            awaitPoolDrain(pool);
            assertEquals(1, premulCalls.get());
            assertEquals(1, nonPremulCalls.get());
            assertEquals(1, oversizedCalls.get());
            assertEquals(0, unusedModelImgCalls.get());
            assertEquals(0, DirectTextureUploadBridge.prepackedCacheEntryCount());

            // Post-setup (afterSetup=true) in atlas mode enqueues TIER_ACTIVE_PREPACK only for premultiplied atlases.
            ImageDecodeBridge.scheduleModelSourcePredecode(modelSource, true, sessionId, pool);
            awaitPoolDrain(pool);

            // Premultiplied resources ran TIER_ACTIVE_PREPACK (2nd getImage call); non-premultiplied was skipped.
            assertEquals(2, premulCalls.get());
            assertEquals(1, nonPremulCalls.get());
            assertEquals(2, oversizedCalls.get());
            assertEquals(0, unusedModelImgCalls.get());

            // Only the <=64 MiB premultiplied atlas is cached; non-premultiplied and >64 MiB fall back cleanly.
            assertEquals(1, DirectTextureUploadBridge.prepackedCacheEntryCount());
            final ByteBuffer prepacked =
                    DirectTextureUploadBridge.tryConsumePrepackedRgba(premulAtlasImg, 32, 32, false);
            assertNotNull(prepacked, "Expected prepacked RGBA buffer for premultiplied atlas texture");
            assertTrue(prepacked.isDirect());
            assertEquals(ByteOrder.nativeOrder(), prepacked.order());
            assertEquals(32 * 32 * 4, prepacked.remaining());

            final ByteBuffer expected = ByteBuffer.allocateDirect(32 * 32 * 4).order(ByteOrder.nativeOrder());
            assertTrue(DirectTextureUploadBridge.packRgbaPremultiplied(premulAtlasImg, 32, 32, false, expected));
            assertEquals(expected, prepacked);

            assertNull(DirectTextureUploadBridge.tryConsumePrepackedRgba(nonPremulAtlasImg, 32, 32, false));
            assertNull(DirectTextureUploadBridge.tryConsumePrepackedRgba(oversizedAtlasImg, 8192, 8192, false));
            assertEquals(0, DirectTextureUploadBridge.prepackedCacheEntryCount());
            assertEquals(0L, DirectTextureUploadBridge.prepackedCacheBytes());

            // Verify recordScheduledPrepackCount was reported with 2 (premul + oversized premultiplied tasks).
            ModelOpenFlowBridge.endDocumentLoad();
            assertTrue(ModelOpenFlowBridge.isAwaitingFirstFrame());
            ModelOpenFlowBridge.onTextureUploadCompleted(true);
            assertTrue(
                    ModelOpenFlowBridge.isLoadSessionActive(),
                    "Session must remain active until both scheduled prepacks are accounted for");
            ModelOpenFlowBridge.onTextureUploadCompleted(true);
            assertFalse(
                    ModelOpenFlowBridge.isLoadSessionActive(),
                    "Session must close once consumedPrepackCount reaches scheduledPrepackCount (2)");
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void atlasModePostSetupOrdersTier0DecodeBeforeTier1PrepackAndHonorsSessionCancellation() throws Exception {
        DirectTextureUploadBridge.releaseRetainedState();
        final PredecodePriorityOrderTest.StubTextureFixture fixture =
                new PredecodePriorityOrderTest.StubTextureFixture(true);
        final ExecutorService pool = ImageDecodeBridge.createPredecodePool(
                1, ImageDecodeBridge.MAX_PREDECODE_QUEUE_CAPACITY, fixture.loader);
        try {
            // Part 1: Tier 0 PNG decode executes before Tier 1 prepack in atlas mode after setup.
            ModelOpenFlowBridge.beginFactoryOpen();
            final long session1 = ModelOpenFlowBridge.loadSessionGeneration();
            final CountDownLatch workerBlocked1 = new CountDownLatch(1);
            final CountDownLatch releaseWorker1 = new CountDownLatch(1);
            pool.execute(() -> {
                workerBlocked1.countDown();
                try {
                    releaseWorker1.await(AWAIT_SECONDS, TimeUnit.SECONDS);
                } catch (final InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                }
            });
            assertTrue(workerBlocked1.await(AWAIT_SECONDS, TimeUnit.SECONDS));

            final List<String> order = Collections.synchronizedList(new ArrayList<>());
            final BufferedImage atlasImg1 = new BufferedImage(32, 32, BufferedImage.TYPE_INT_ARGB);
            atlasImg1.setRGB(0, 0, 0xCC224466);
            final BufferedImage atlasImg2 = new BufferedImage(32, 32, BufferedImage.TYPE_INT_ARGB);
            atlasImg2.setRGB(0, 0, 0xCC664422);

            final AtomicInteger img1Calls = new AtomicInteger();
            final AtomicInteger img2Calls = new AtomicInteger();
            final Object atlasRes1 = fixture.newImageResource(
                    32,
                    32,
                    () -> order.add("atlas1-" + img1Calls.incrementAndGet()),
                    fixture.newWritableImage(atlasImg1));
            final Object atlasRes2 = fixture.newImageResource(
                    32,
                    32,
                    () -> order.add("atlas2-" + img2Calls.incrementAndGet()),
                    fixture.newWritableImage(atlasImg2));

            final Object manager1 = fixture.newTextureManager(
                    List.of(fixture.newAtlas(atlasRes1), fixture.newAtlas(atlasRes2)),
                    List.of(),
                    List.of(),
                    Boolean.FALSE);
            final Object modelSource1 = fixture.newModelSource(
                    manager1,
                    List.of(
                            fixture.newArtMesh(null, fixture.newGTexture(atlasRes1, 16, true)),
                            fixture.newArtMesh(null, fixture.newGTexture(atlasRes2, 16, true))));

            ImageDecodeBridge.scheduleModelSourcePredecode(modelSource1, true, session1, pool);
            releaseWorker1.countDown();
            awaitPoolDrain(pool);

            // Both Tier 0 PNG decodes must run before either Tier 1 prepack task.
            assertEquals(List.of("atlas1-1", "atlas2-1"), order.subList(0, 2));
            assertEquals(4, order.size());
            assertNotNull(DirectTextureUploadBridge.tryConsumePrepackedRgba(atlasImg1, 32, 32, false));
            assertNotNull(DirectTextureUploadBridge.tryConsumePrepackedRgba(atlasImg2, 32, 32, false));

            // Part 2: Aborting the load session purges queued atlas predecode and prepack tasks.
            ModelOpenFlowBridge.beginFactoryOpen();
            final long session2 = ModelOpenFlowBridge.loadSessionGeneration();
            final CountDownLatch workerBlocked2 = new CountDownLatch(1);
            final CountDownLatch releaseWorker2 = new CountDownLatch(1);
            pool.execute(() -> {
                workerBlocked2.countDown();
                try {
                    releaseWorker2.await(AWAIT_SECONDS, TimeUnit.SECONDS);
                } catch (final InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                }
            });
            assertTrue(workerBlocked2.await(AWAIT_SECONDS, TimeUnit.SECONDS));

            final BufferedImage cancelledImg = new BufferedImage(32, 32, BufferedImage.TYPE_INT_ARGB);
            cancelledImg.setRGB(0, 0, 0xFF778899);
            final AtomicInteger cancelledCalls = new AtomicInteger();
            final Object cancelledAtlasRes = fixture.newImageResource(
                    32, 32, cancelledCalls::incrementAndGet, fixture.newWritableImage(cancelledImg));
            final Object manager2 = fixture.newTextureManager(
                    List.of(fixture.newAtlas(cancelledAtlasRes)), List.of(), List.of(), Boolean.FALSE);
            final Object modelSource2 = fixture.newModelSource(
                    manager2, List.of(fixture.newArtMesh(null, fixture.newGTexture(cancelledAtlasRes, 16, true))));

            ImageDecodeBridge.scheduleModelSourcePredecode(modelSource2, true, session2, pool);
            ModelOpenFlowBridge.abortDocumentLoad();
            assertFalse(ModelOpenFlowBridge.isLoadSessionActive(session2));

            releaseWorker2.countDown();
            awaitPoolDrain(pool);

            assertEquals(0, cancelledCalls.get(), "Cancelled atlas predecode and prepack tasks must be purged");
            assertEquals(0, DirectTextureUploadBridge.prepackedCacheEntryCount());
            assertNull(DirectTextureUploadBridge.tryConsumePrepackedRgba(cancelledImg, 32, 32, false));
        } finally {
            pool.shutdownNow();
        }
    }

    private static void awaitPoolDrain(final ExecutorService pool) throws InterruptedException {
        final CountDownLatch drained = new CountDownLatch(1);
        // Submit at lowest priority (Tier 2) so all Tier 0 and Tier 1 tasks run first.
        pool.execute(new PredecodeTaskQueue.PrioritizedPredecodeTask(
                ImageDecodeBridge.TIER_BACKGROUND_MODEL_IMAGE,
                Long.MAX_VALUE,
                ModelOpenFlowBridge.NO_LOAD_SESSION,
                drained::countDown,
                null));
        assertTrue(drained.await(AWAIT_SECONDS, TimeUnit.SECONDS));
    }
}
