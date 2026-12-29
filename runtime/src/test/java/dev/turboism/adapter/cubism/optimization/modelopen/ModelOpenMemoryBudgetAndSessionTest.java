package dev.turboism.adapter.cubism.optimization.modelopen;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.optimization.GlFrameLifecycleHooks;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Verifies load-session generation isolation, decode-to-prepack budget continuity, and the unified
 * cross-stage {@link ModelOpenMemoryBudget} coordinator across archive prefetching, image decoding,
 * and direct texture pre-packing/pooling.
 */
final class ModelOpenMemoryBudgetAndSessionTest {

    private static final long AWAIT_SECONDS = 5L;
    private static final long SHORT_WAIT_MILLIS = 120L;
    private static final int IMG_DIM = 64;
    private static final int IMG_BYTES = IMG_DIM * IMG_DIM * 4;

    @AfterEach
    void tearDown() {
        ModelOpenFlowBridge.abortDocumentLoad();
        DirectTextureUploadBridge.releaseRetainedState();
        ModelOpenMemoryBudget.setSharedForTest(null);
    }

    @Test
    void latePrepackAfterEndDocumentLoadNeverRetainsOffHeapCacheOrPoolBuffers() throws Exception {
        final ModelOpenMemoryBudget budget = new ModelOpenMemoryBudget(256L * 1024L);
        ModelOpenMemoryBudget.setSharedForTest(budget);

        final BufferedImage imgA = buildImage(IMG_DIM, IMG_DIM, 0xCC4488CC);
        final BufferedImage imgB = buildImage(IMG_DIM, IMG_DIM, 0xAA2266AA);

        // 1. Worker arrives at offerPrepackedRgba AFTER endDocumentLoad() (and even after a new session starts).
        ModelOpenFlowBridge.beginFactoryOpen();
        final long session1 = ModelOpenFlowBridge.loadSessionGeneration();
        assertTrue(ModelOpenFlowBridge.isLoadSessionActive(session1));

        final ExecutorService pool = ImageDecodeBridge.createPredecodePool(
                1, ImageDecodeBridge.MAX_PREDECODE_QUEUE_CAPACITY, getClass().getClassLoader());
        final CountDownLatch blockerEntered = new CountDownLatch(1);
        final CountDownLatch releaseBlocker = new CountDownLatch(1);
        final AtomicInteger queuedResourceDecodes = new AtomicInteger();
        try {
            pool.execute(() -> {
                blockerEntered.countDown();
                try {
                    releaseBlocker.await(AWAIT_SECONDS, TimeUnit.SECONDS);
                } catch (final InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                }
            });
            assertTrue(blockerEntered.await(AWAIT_SECONDS, TimeUnit.SECONDS));

            // Queue a predecode+prepack task bound to session1 behind the blocker.
            final StubImageResource queuedRes = new StubImageResource(
                    IMG_DIM, IMG_DIM, () -> queuedResourceDecodes.incrementAndGet(), new StubWritableImage(imgA));
            ImageDecodeBridge.schedulePredecodeWithPrepackForTest(queuedRes, 0, session1, pool);

            // Immediately abort document load (exceptional exit) before the queued task starts.
            ModelOpenFlowBridge.abortDocumentLoad();
            assertFalse(ModelOpenFlowBridge.isLoadSessionActive(session1));
            assertFalse(ModelOpenFlowBridge.isLoadSessionActive());
            assertTrue(ModelOpenFlowBridge.loadSessionGeneration() > session1);

            // Release worker and verify queued task was purged and never ran.
            releaseBlocker.countDown();
            final CountDownLatch drained = new CountDownLatch(1);
            pool.execute(drained::countDown);
            assertTrue(drained.await(AWAIT_SECONDS, TimeUnit.SECONDS));
            assertEquals(0, queuedResourceDecodes.get(), "Queued task for closed session must be purged");

            // Even if a laggy worker directly invokes offerPrepackedRgba with stale session1 after endDocumentLoad:
            DirectTextureUploadBridge.offerPrepackedRgba(imgA, IMG_DIM, IMG_DIM, false, session1);
            assertEquals(0, DirectTextureUploadBridge.prepackedCacheEntryCount());
            assertEquals(0L, DirectTextureUploadBridge.prepackedCacheBytes());
            assertEquals(0, DirectTextureUploadBridge.pooledBufferCount());
            assertEquals(0L, budget.totalUsedBytes());

            // 2. Worker is mid-flight inside bufferSupplier when endDocumentLoad() fires.
            ModelOpenFlowBridge.beginFactoryOpen();
            final long session2 = ModelOpenFlowBridge.loadSessionGeneration();
            assertTrue(session2 > session1);

            final CountDownLatch inSupplier = new CountDownLatch(1);
            final CountDownLatch allowSupplierFinish = new CountDownLatch(1);
            final ExecutorService single = Executors.newSingleThreadExecutor();
            try {
                final Future<?> inFlight = single.submit(() -> DirectTextureUploadBridge.offerPrepackedRgba(
                        imgB, IMG_DIM, IMG_DIM, false, session2, 0L, required -> {
                            inSupplier.countDown();
                            try {
                                allowSupplierFinish.await(AWAIT_SECONDS, TimeUnit.SECONDS);
                            } catch (final InterruptedException interrupted) {
                                Thread.currentThread().interrupt();
                            }
                            return ByteBuffer.allocateDirect(required).order(ByteOrder.nativeOrder());
                        }));

                assertTrue(inSupplier.await(AWAIT_SECONDS, TimeUnit.SECONDS));
                // Complete first frame while offerPrepackedRgba is mid-flight.
                ModelOpenFlowBridge.onFirstFrameRenderCompleted();
                allowSupplierFinish.countDown();
                inFlight.get(AWAIT_SECONDS, TimeUnit.SECONDS);
            } finally {
                allowSupplierFinish.countDown();
                single.shutdownNow();
            }

            assertEquals(0, DirectTextureUploadBridge.prepackedCacheEntryCount());
            assertEquals(0L, DirectTextureUploadBridge.prepackedCacheBytes());
            assertEquals(0, DirectTextureUploadBridge.pooledBufferCount());
            assertEquals(0L, budget.totalUsedBytes());
        } finally {
            releaseBlocker.countDown();
            pool.shutdownNow();
        }
    }

    @Test
    void decodeBudgetRemainsOccupiedThroughPrepackAndReleasesOnConsume() throws Exception {
        // Unified budget fits exactly one 64x64 ARGB/RGBA image (16 KiB).
        final ModelOpenMemoryBudget budget = new ModelOpenMemoryBudget(IMG_BYTES);
        ModelOpenMemoryBudget.setSharedForTest(budget);
        ModelOpenFlowBridge.beginFactoryOpen();
        final long sessionId = ModelOpenFlowBridge.loadSessionGeneration();

        final BufferedImage img1 = buildImage(IMG_DIM, IMG_DIM, 0xFF336699);
        final BufferedImage img2 = buildImage(IMG_DIM, IMG_DIM, 0xFF996633);

        final CountDownLatch img1Decoded = new CountDownLatch(1);
        final CountDownLatch img2EnteredDecode = new CountDownLatch(1);

        final StubImageResource res1 =
                new StubImageResource(IMG_DIM, IMG_DIM, img1Decoded::countDown, new StubWritableImage(img1));
        final StubImageResource res2 =
                new StubImageResource(IMG_DIM, IMG_DIM, img2EnteredDecode::countDown, new StubWritableImage(img2));

        final ExecutorService pool = ImageDecodeBridge.createPredecodePool(
                2, ImageDecodeBridge.MAX_PREDECODE_QUEUE_CAPACITY, getClass().getClassLoader());
        try {
            // Schedule res1 with prepack; its decode budget transfers atomically into TEXTURE_PREPACK.
            ImageDecodeBridge.schedulePredecodeWithPrepackForTest(res1, 0, sessionId, pool);
            assertTrue(img1Decoded.await(AWAIT_SECONDS, TimeUnit.SECONDS));

            // Wait until res1 finishes prepack and commits into PREPACK_CACHE.
            final long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(AWAIT_SECONDS);
            while (DirectTextureUploadBridge.prepackedCacheEntryCount() < 1 && System.nanoTime() < deadline) {
                Thread.yield();
            }
            assertEquals(1, DirectTextureUploadBridge.prepackedCacheEntryCount());
            assertEquals(IMG_BYTES, budget.texturePrepackBytes());
            assertEquals(IMG_BYTES, budget.totalUsedBytes());

            // Schedule res2; because budget is fully occupied by res1's prepack, res2 must wait.
            ImageDecodeBridge.schedulePredecodeWithPrepackForTest(res2, 0, sessionId, pool);
            assertFalse(
                    img2EnteredDecode.await(SHORT_WAIT_MILLIS, TimeUnit.MILLISECONDS),
                    "Second worker must not preempt budget while first image's prepack holds quota");

            // Consuming res1's prepacked entry immediately releases budget and wakes res2.
            final ByteBuffer consumed =
                    DirectTextureUploadBridge.tryConsumePrepackedRgba(img1, IMG_DIM, IMG_DIM, false);
            assertNotNull(consumed);
            assertTrue(
                    img2EnteredDecode.await(AWAIT_SECONDS, TimeUnit.SECONDS),
                    "Second worker must wake immediately when tryConsumePrepackedRgba releases quota");

            // Wait until res2 commits to PREPACK_CACHE, then release via endDocumentLoad().
            final long deadline2 = System.nanoTime() + TimeUnit.SECONDS.toNanos(AWAIT_SECONDS);
            while (DirectTextureUploadBridge.prepackedCacheEntryCount() < 1 && System.nanoTime() < deadline2) {
                Thread.yield();
            }
            assertEquals(1, DirectTextureUploadBridge.prepackedCacheEntryCount());
            assertEquals(IMG_BYTES, budget.peakTotalBytes(), "Combined peak must never exceed 1 image slot");

            // Normal endDocumentLoad() retains res2 until first-frame completion releases it.
            ModelOpenFlowBridge.endDocumentLoad();
            assertTrue(ModelOpenFlowBridge.isAwaitingFirstFrame());
            assertEquals(1, DirectTextureUploadBridge.prepackedCacheEntryCount());
            ModelOpenFlowBridge.onFirstFrameRenderCompleted();
            pool.shutdown();
            assertTrue(pool.awaitTermination(AWAIT_SECONDS, TimeUnit.SECONDS));
            assertEquals(0L, budget.totalUsedBytes());
            assertEquals(0, DirectTextureUploadBridge.prepackedCacheEntryCount());
            assertEquals(0, DirectTextureUploadBridge.pooledBufferCount());
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void unifiedThreeStageStressNeverExceedsBudgetAndNeverDeadlocks(@TempDir final Path tempDir) throws Exception {
        // Tight 128 KiB unified budget shared across ArchivePrefetch (ceiling 64 KiB),
        // ImageDecodeBridge (16 KiB per image), and DirectTextureUploadBridge (PREPACK_CACHE + DIRECT_BUFFER_POOL).
        final long unifiedLimitBytes = 128L * 1024L;
        final ModelOpenMemoryBudget budget = new ModelOpenMemoryBudget(unifiedLimitBytes);
        ModelOpenMemoryBudget.setSharedForTest(budget);
        ModelOpenFlowBridge.beginFactoryOpen();
        final long sessionId = ModelOpenFlowBridge.loadSessionGeneration();

        // Prepare archive with 16 entries * 16 KiB = 256 KiB (> unifiedLimitBytes).
        final int entryCount = 16;
        final int entrySize = 16 * 1024;
        final byte[] payload = new byte[entrySize];
        for (int i = 0; i < payload.length; i++) {
            payload[i] = (byte) (i * 13 + 5);
        }
        final ByteArrayOutputStream archiveOut = new ByteArrayOutputStream();
        final List<ArchivePrefetchSession.PrefetchEntrySpec> specs = new ArrayList<>(entryCount);
        for (int i = 0; i < entryCount; i++) {
            final long offset = archiveOut.size();
            archiveOut.write(payload);
            specs.add(new ArchivePrefetchSession.PrefetchEntrySpec("entry_" + i + ".bin", offset, entrySize, false));
        }
        final Path archiveFile = tempDir.resolve("stress.cmo3");
        Files.write(archiveFile, archiveOut.toByteArray());

        final int imageCount = 16;
        final List<BufferedImage> images = new ArrayList<>(imageCount);
        final CountDownLatch allImagesDecoded = new CountDownLatch(imageCount);
        final ExecutorService decodePool = ImageDecodeBridge.createPredecodePool(
                4, ImageDecodeBridge.MAX_PREDECODE_QUEUE_CAPACITY, getClass().getClassLoader());
        final ExecutorService consumers = Executors.newFixedThreadPool(2);
        final Object fakeReader = new Object();
        final ArchivePrefetchSession prefetchSession =
                ArchivePrefetchSession.startForEntries(archiveFile, 0, unifiedLimitBytes, specs);
        ArchiveReadBridge.registerPrefetchSessionForTest(fakeReader, prefetchSession);
        try {
            // Stage 2 + 3 producer: submit 16 images (256 KiB total) for decode + prepack.
            for (int i = 0; i < imageCount; i++) {
                final BufferedImage img = buildImage(IMG_DIM, IMG_DIM, 0xFF000000 | (i * 0x0F1117));
                images.add(img);
                final StubImageResource res = new StubImageResource(
                        IMG_DIM, IMG_DIM, allImagesDecoded::countDown, new StubWritableImage(img));
                ImageDecodeBridge.schedulePredecodeWithPrepackForTest(res, 0, sessionId, decodePool);
            }

            // Stage 1 consumer: drain prefetched archive entries.
            final Future<?> archiveConsumer = consumers.submit(() -> {
                for (int i = 0; i < entryCount; i++) {
                    try (InputStream stream =
                            ArchiveReadBridge.tryTakePrefetchedStream(fakeReader, "entry_" + i + ".bin")) {
                        if (stream != null) {
                            ArchiveReadBridge.readAllBytes(stream);
                        }
                    } catch (final Exception failure) {
                        throw new RuntimeException(failure);
                    }
                }
            });

            // Stage 3 consumer: continuously consume prepacked textures so downstream frees budget.
            final AtomicBoolean stopConsuming = new AtomicBoolean(false);
            final Future<?> textureConsumer = consumers.submit(() -> {
                final boolean[] consumedFlags = new boolean[imageCount];
                int consumedTotal = 0;
                while (!stopConsuming.get() && consumedTotal < imageCount) {
                    boolean progress = false;
                    for (int i = 0; i < imageCount; i++) {
                        if (!consumedFlags[i]) {
                            final ByteBuffer buf = DirectTextureUploadBridge.tryConsumePrepackedRgba(
                                    images.get(i), IMG_DIM, IMG_DIM, false);
                            if (buf != null) {
                                consumedFlags[i] = true;
                                consumedTotal++;
                                progress = true;
                            }
                        }
                    }
                    if (!progress) {
                        Thread.yield();
                    }
                }
            });

            archiveConsumer.get(AWAIT_SECONDS, TimeUnit.SECONDS);
            assertTrue(
                    allImagesDecoded.await(AWAIT_SECONDS, TimeUnit.SECONDS),
                    "All decode+prepack tasks must finish without deadlock or starvation");
            stopConsuming.set(true);
            textureConsumer.get(AWAIT_SECONDS, TimeUnit.SECONDS);

            assertTrue(
                    budget.peakTotalBytes() <= unifiedLimitBytes,
                    "Combined peak (" + budget.peakTotalBytes() + ") must not exceed unified limit ("
                            + unifiedLimitBytes + ")");

            ArchiveReadBridge.closeArchivePrefetch(fakeReader);
            ModelOpenFlowBridge.endDocumentLoad();
            ModelOpenFlowBridge.onFirstFrameRenderCompleted();
            decodePool.shutdown();
            assertTrue(
                    decodePool.awaitTermination(AWAIT_SECONDS, TimeUnit.SECONDS),
                    "In-flight decode workers must finish and release decode budget after endDocumentLoad");

            assertEquals(0L, budget.archivePrefetchBytes());
            assertEquals(0L, budget.imageDecodeBytes());
            assertEquals(0L, budget.texturePrepackBytes());
            assertEquals(0L, budget.directPoolBytes());
            assertEquals(0L, budget.totalUsedBytes());
            assertEquals(0, DirectTextureUploadBridge.prepackedCacheEntryCount());
            assertEquals(0L, DirectTextureUploadBridge.prepackedCacheBytes());
            assertEquals(0, DirectTextureUploadBridge.pooledBufferCount());
        } finally {
            ArchiveReadBridge.closeArchivePrefetch(fakeReader);
            decodePool.shutdownNow();
            consumers.shutdownNow();
        }
    }

    @Test
    void releaseRetainedStateImmediatelyWakesBlockedUpstreamWorker() throws Exception {
        final ModelOpenMemoryBudget budget = new ModelOpenMemoryBudget(IMG_BYTES);
        ModelOpenMemoryBudget.setSharedForTest(budget);
        ModelOpenFlowBridge.beginFactoryOpen();
        final long sessionId = ModelOpenFlowBridge.loadSessionGeneration();

        final BufferedImage img = buildImage(IMG_DIM, IMG_DIM, 0xFF112233);
        DirectTextureUploadBridge.offerPrepackedRgba(img, IMG_DIM, IMG_DIM, false, sessionId);
        assertEquals(IMG_BYTES, budget.texturePrepackBytes());

        final CountDownLatch waiterStarted = new CountDownLatch(1);
        final CountDownLatch waiterAcquired = new CountDownLatch(1);
        final AtomicBoolean cancelled = new AtomicBoolean(false);
        final ExecutorService upstream = Executors.newSingleThreadExecutor();
        try {
            final Future<Boolean> future = upstream.submit(() -> {
                waiterStarted.countDown();
                final boolean ok = budget.acquireArchivePrefetch(IMG_BYTES / 2, cancelled::get);
                if (ok) {
                    waiterAcquired.countDown();
                    budget.releaseArchivePrefetch(IMG_BYTES / 2);
                }
                return ok;
            });

            assertTrue(waiterStarted.await(AWAIT_SECONDS, TimeUnit.SECONDS));
            assertFalse(
                    waiterAcquired.await(SHORT_WAIT_MILLIS, TimeUnit.MILLISECONDS),
                    "Upstream prefetch must wait while texture prepack holds unified budget");

            // First-frame completion -> releaseRetainedState() immediately frees budget and wakes upstream.
            ModelOpenFlowBridge.onFirstFrameRenderCompleted();
            assertTrue(future.get(AWAIT_SECONDS, TimeUnit.SECONDS));
            assertTrue(waiterAcquired.await(AWAIT_SECONDS, TimeUnit.SECONDS));
            assertEquals(0L, budget.totalUsedBytes());
        } finally {
            cancelled.set(true);
            budget.signalAll();
            upstream.shutdownNow();
        }
    }

    @Test
    void consecutiveBeginFactoryOpenRecyclesPrepackedBuffersAndCancelsStaleTasks() throws Exception {
        final ModelOpenMemoryBudget budget = new ModelOpenMemoryBudget(256L * 1024L);
        ModelOpenMemoryBudget.setSharedForTest(budget);

        final BufferedImage img1 = buildImage(IMG_DIM, IMG_DIM, 0xFF114477);
        final BufferedImage img2 = buildImage(IMG_DIM, IMG_DIM, 0xFF225588);
        final BufferedImage img3 = buildImage(IMG_DIM, IMG_DIM, 0xFF336699);

        ModelOpenFlowBridge.beginFactoryOpen();
        final long session1 = ModelOpenFlowBridge.loadSessionGeneration();
        DirectTextureUploadBridge.offerPrepackedRgba(img1, IMG_DIM, IMG_DIM, false, session1);
        DirectTextureUploadBridge.offerPrepackedRgba(img2, IMG_DIM, IMG_DIM, false, session1);
        DirectTextureUploadBridge.offerPrepackedRgba(img3, IMG_DIM, IMG_DIM, false, session1);
        ModelOpenFlowBridge.endDocumentLoad();
        assertTrue(ModelOpenFlowBridge.isAwaitingFirstFrame());
        assertEquals(3L * IMG_BYTES, budget.texturePrepackBytes());

        final ExecutorService pool = ImageDecodeBridge.createPredecodePool(
                1, ImageDecodeBridge.MAX_PREDECODE_QUEUE_CAPACITY, getClass().getClassLoader());
        final CountDownLatch blockerEntered = new CountDownLatch(1);
        final CountDownLatch releaseBlocker = new CountDownLatch(1);
        final AtomicInteger staleTaskRuns = new AtomicInteger();
        try {
            pool.execute(() -> {
                blockerEntered.countDown();
                try {
                    releaseBlocker.await(AWAIT_SECONDS, TimeUnit.SECONDS);
                } catch (final InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                }
            });
            assertTrue(blockerEntered.await(AWAIT_SECONDS, TimeUnit.SECONDS));

            final StubImageResource staleRes = new StubImageResource(
                    IMG_DIM, IMG_DIM, staleTaskRuns::incrementAndGet, new StubWritableImage(img1));
            ImageDecodeBridge.schedulePredecodeWithPrepackForTest(staleRes, 0, session1, pool);

            // Opening a second model before first-frame completion advances generation, cancels stale tasks,
            // clears PREPACK_CACHE, and recycles up to MAX_POOLED_BUFFERS (2) direct buffers into the pool.
            ModelOpenFlowBridge.beginFactoryOpen();
            final long session2 = ModelOpenFlowBridge.loadSessionGeneration();
            assertTrue(session2 > session1);
            assertFalse(ModelOpenFlowBridge.isLoadSessionActive(session1));
            assertTrue(ModelOpenFlowBridge.isLoadSessionActive(session2));
            assertFalse(ModelOpenFlowBridge.isAwaitingFirstFrame());
            assertEquals(0, DirectTextureUploadBridge.prepackedCacheEntryCount());
            assertEquals(0L, budget.texturePrepackBytes());
            assertEquals(2, DirectTextureUploadBridge.pooledBufferCount());
            assertEquals(2L * IMG_BYTES, budget.directPoolBytes());

            releaseBlocker.countDown();
            final CountDownLatch drained = new CountDownLatch(1);
            pool.execute(drained::countDown);
            assertTrue(drained.await(AWAIT_SECONDS, TimeUnit.SECONDS));
            assertEquals(0, staleTaskRuns.get(), "Queued predecode task from prior session must be purged");

            // Frame completion for session2 releases all remaining budget back to 0.
            ModelOpenFlowBridge.endDocumentLoad();
            GlFrameLifecycleHooks.notifyRenderFrameCompleted();
            assertFalse(ModelOpenFlowBridge.isLoadSessionActive());
            assertEquals(0L, budget.totalUsedBytes());
            assertEquals(0, DirectTextureUploadBridge.pooledBufferCount());
        } finally {
            releaseBlocker.countDown();
            pool.shutdownNow();
        }
    }

    @Test
    void defaultUnifiedBudgetScalesWithinConfiguredBounds() {
        assertEquals(
                ModelOpenMemoryBudget.MIN_TOTAL_BUDGET_BYTES, ModelOpenMemoryBudget.computeDefaultMaxTotalBytes(0L));
        assertEquals(
                ModelOpenMemoryBudget.MIN_TOTAL_BUDGET_BYTES,
                ModelOpenMemoryBudget.computeDefaultMaxTotalBytes(512L << 20));
        assertEquals(256L << 20, ModelOpenMemoryBudget.computeDefaultMaxTotalBytes(2L << 30));
        assertEquals(
                ModelOpenMemoryBudget.MAX_TOTAL_BUDGET_BYTES,
                ModelOpenMemoryBudget.computeDefaultMaxTotalBytes(8L << 30));
    }

    private static BufferedImage buildImage(final int width, final int height, final int argb) {
        final BufferedImage img = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                img.setRGB(x, y, argb);
            }
        }
        return img;
    }

    /** Minimal public stub matching {@code CWritableImage#getJBufferedImage()}. */
    public static final class StubWritableImage {
        private final BufferedImage image;

        StubWritableImage(final BufferedImage image) {
            this.image = image;
        }

        public BufferedImage getJBufferedImage() {
            return this.image;
        }
    }

    /** Minimal public stub matching {@code CImageResource} methods used by {@link ImageDecodeBridge}. */
    public static final class StubImageResource {
        private final int width;
        private final int height;
        private final Runnable onDecode;
        private final Object decoded;

        StubImageResource(final int width, final int height, final Runnable onDecode, final Object decoded) {
            this.width = width;
            this.height = height;
            this.onDecode = onDecode;
            this.decoded = decoded;
        }

        public boolean isDisposed() {
            return false;
        }

        public int getWidth() {
            return this.width;
        }

        public int getHeight() {
            return this.height;
        }

        public Object getImageOrNullIfDisposed() {
            if (this.onDecode != null) {
                this.onDecode.run();
            }
            return this.decoded;
        }
    }
}
