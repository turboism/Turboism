package dev.turboism.adapter.cubism.optimization.save;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.optimization.FastPngEncoder;
import dev.turboism.adapter.cubism.optimization.OptimizationPersistenceHostNames;
import dev.turboism.mapping.verification.ReviewedResourceTable;
import dev.turboism.runtime.exec.RuntimeThreads;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import java.awt.image.WritableRaster;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.io.RandomAccessFile;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.StringJoiner;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;
import java.util.zip.CRC32;
import java.util.zip.Deflater;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipInputStream;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/**
 * Verifies exact functional parity for primitive array formatting, parallel ZIP construction,
 * zero-copy entry buffering, buffered random-access file writes, and multi-format lossless PNG
 * encoding.
 */
final class SaveOptimizationParityTest {

    private static final int PRE_ENCODE_CANDIDATE_COUNT = 4;

    @Test
    void floatAndIntFormattingMatchesJavaToStringAcrossEdgeCases() {
        final float[] edgeFloats = {
            0.0f,
            -0.0f,
            1.0f,
            -1.0f,
            Float.NaN,
            Float.POSITIVE_INFINITY,
            Float.NEGATIVE_INFINITY,
            Float.MIN_VALUE,
            Float.MIN_NORMAL,
            Float.MAX_VALUE,
            1e-7f,
            12345.678f
        };
        final StringJoiner expectedFloats = new StringJoiner(" ");
        for (final float v : edgeFloats) {
            expectedFloats.add(Float.toString(v));
        }
        assertEquals(expectedFloats.toString(), PrimitiveArraySerializerBridge.formatFloatArray(edgeFloats, " "));
        assertEquals("", PrimitiveArraySerializerBridge.formatFloatArray(new float[0], " "));
        assertEquals("-0.0", PrimitiveArraySerializerBridge.formatFloatArray(new float[] {-0.0f}, " "));

        final Random rng = new Random(0x5A17BEEFL);
        final float[] randomFloats = new float[4_000];
        final StringJoiner expectedRandomFloats = new StringJoiner(" ");
        for (int i = 0; i < randomFloats.length; i++) {
            final float f = Float.intBitsToFloat(rng.nextInt());
            randomFloats[i] = f;
            expectedRandomFloats.add(Float.toString(f));
        }
        assertEquals(
                expectedRandomFloats.toString(), PrimitiveArraySerializerBridge.formatFloatArray(randomFloats, " "));

        final int[] edgeInts = {
            Integer.MIN_VALUE,
            Integer.MIN_VALUE + 1,
            -1_000_000_000,
            -999_999,
            -100,
            -10,
            -9,
            -1,
            0,
            1,
            9,
            10,
            99,
            100,
            999,
            1000,
            99_999_999,
            1_000_000_000,
            Integer.MAX_VALUE
        };
        final StringJoiner expectedInts = new StringJoiner(" ");
        for (final int v : edgeInts) {
            expectedInts.add(Integer.toString(v));
        }
        assertEquals(expectedInts.toString(), PrimitiveArraySerializerBridge.formatIntArray(edgeInts, " "));
        assertEquals("", PrimitiveArraySerializerBridge.formatIntArray(new int[0], " "));
        assertEquals(
                Integer.toString(Integer.MIN_VALUE),
                PrimitiveArraySerializerBridge.formatIntArray(new int[] {Integer.MIN_VALUE}, " "));

        final int[] randomInts = new int[4_000];
        final StringJoiner expectedRandomInts = new StringJoiner(", ");
        for (int i = 0; i < randomInts.length; i++) {
            final int v = rng.nextInt();
            randomInts[i] = v;
            expectedRandomInts.add(Integer.toString(v));
        }
        assertEquals(expectedRandomInts.toString(), PrimitiveArraySerializerBridge.formatIntArray(randomInts, ", "));
    }

    @Test
    void parallelZipEntryBuilderProducesStandardReadableZipAcrossAllSizes(@TempDir final Path tempDir)
            throws IOException {
        final Random rng = new Random(0xCAFEBABEL);
        final int[] sizes = {0, 17, 100 * 1024, 512 * 1024, 512 * 1024 + 1, 1_300_000, 2_700_000};
        final int[] levels = {Deflater.NO_COMPRESSION, 1, 5, 9};
        for (int sIdx = 0; sIdx < sizes.length; sIdx++) {
            final int size = sizes[sIdx];
            final byte[] payload = new byte[size];
            for (int i = 0; i < size; i++) {
                payload[i] = (i & 3) == 0 ? (byte) rng.nextInt(96) : (byte) ('0' + (i % 10));
            }

            for (final int level : levels) {
                final byte[] zipBytes;
                try (ParallelZipEntryBuilder builder = new ParallelZipEntryBuilder(level)) {
                    int pos = 0;
                    while (pos < payload.length) {
                        final int step = Math.min(payload.length - pos, 13_337);
                        builder.write(payload, pos, step);
                        pos += step;
                    }
                    zipBytes = builder.toZipBytes();
                }

                try (ZipInputStream zis = new ZipInputStream(new ByteArrayInputStream(zipBytes))) {
                    final ZipEntry entry = zis.getNextEntry();
                    assertNotNull(entry, "Missing contents entry for size=" + size + " level=" + level);
                    assertEquals("contents", entry.getName());
                    final byte[] actual = zis.readAllBytes();
                    assertArrayEquals(payload, actual, "Payload mismatch for size=" + size + " level=" + level);
                    assertNull(zis.getNextEntry());
                }

                final Path zipFilePath = tempDir.resolve("test-" + size + "-lvl-" + level + ".zip");
                Files.write(zipFilePath, zipBytes);
                try (ZipFile zipFile = new ZipFile(zipFilePath.toFile())) {
                    final ZipEntry entry = zipFile.getEntry("contents");
                    assertNotNull(entry);
                    final CRC32 expectedCrc = new CRC32();
                    expectedCrc.update(payload);
                    assertEquals(expectedCrc.getValue(), entry.getCrc());
                    assertArrayEquals(payload, zipFile.getInputStream(entry).readAllBytes());
                }
            }
        }
    }

    @Test
    void parallelZipEntryBuilderTrimsCompressedChunksAndReusesWorkerDeflaters() throws Exception {
        final byte[] xmlPattern =
                "<Part Id=\"ArtMesh_001\" Opacity=\"1.0\" DrawOrder=\"500\"/>\n".getBytes(StandardCharsets.UTF_8);
        final byte[] payload = new byte[2_700_000];
        for (int i = 0; i < payload.length; i++) {
            payload[i] = xmlPattern[i % xmlPattern.length];
        }

        for (final int level : new int[] {1, 5}) {
            try (ParallelZipEntryBuilder builder = new ParallelZipEntryBuilder(level)) {
                builder.write(payload);
                final List<ParallelZipEntryBuilder.CompressedChunk> chunks = builder.collectAllChunks();
                assertTrue(chunks.size() >= 5, "Expected at least 5 chunks for 2.7 MB payload");
                for (final ParallelZipEntryBuilder.CompressedChunk chunk : chunks) {
                    assertEquals(
                            chunk.compressedLen(),
                            chunk.compressedBytes().length,
                            "CompressedChunk must be trimmed to exact compressedLen");
                    assertTrue(
                            chunk.compressedBytes().length < 64 * 1024,
                            "Compressible XML chunk should not retain ~514 KiB tail buffer, got "
                                    + chunk.compressedBytes().length);
                }
            }
        }

        assertNull(
                ParallelZipEntryBuilder.currentWorkerDeflater(),
                "Caller thread must never retain a worker-local Deflater");

        final ExecutorService pool = ParallelZipEntryBuilder.getOrCreatePool();
        final Map<Thread, Deflater> deflaterByWorker = new ConcurrentHashMap<>();
        final AtomicInteger reuseHits = new AtomicInteger();
        final byte[] sampleChunk = new byte[64 * 1024];
        for (int i = 0; i < sampleChunk.length; i++) {
            sampleChunk[i] = xmlPattern[i % xmlPattern.length];
        }
        final int taskCount = ParallelZipEntryBuilder.poolWorkerCount() * 6;
        for (int i = 0; i < taskCount; i++) {
            final int level = (i & 1) == 0 ? 1 : 5;
            final Future<?> done = pool.submit(() -> {
                final ParallelZipEntryBuilder.CompressedChunk chunk =
                        ParallelZipEntryBuilder.compressChunk(sampleChunk, sampleChunk.length, level, false);
                assertEquals(chunk.compressedLen(), chunk.compressedBytes().length);
                final Deflater workerDeflater = ParallelZipEntryBuilder.currentWorkerDeflater();
                assertNotNull(workerDeflater, "Worker thread must own a reusable Deflater");
                final Deflater previous = deflaterByWorker.putIfAbsent(Thread.currentThread(), workerDeflater);
                if (previous != null) {
                    assertSame(previous, workerDeflater, "Worker thread must reuse the same Deflater across chunks");
                    reuseHits.incrementAndGet();
                }
            });
            done.get(10, TimeUnit.SECONDS);
        }
        assertTrue(reuseHits.get() > 0, "Expected worker Deflater reuse across multiple submitted chunks");
        assertNull(
                ParallelZipEntryBuilder.currentWorkerDeflater(),
                "Caller thread must remain free of worker-local Deflater state");
    }

    @Test
    void parallelZipEntryBuilderCloseCancelsQueuedTasksAndClearsBuffers() throws Exception {
        final ThreadPoolExecutor testPool =
                RuntimeThreads.fixedLane(1, 16, RuntimeThreads.daemonThreads("test-zip-cancel"));
        final CountDownLatch workerEntered = new CountDownLatch(1);
        final CountDownLatch releaseWorker = new CountDownLatch(1);
        final AtomicBoolean workerInterrupted = new AtomicBoolean();
        final AtomicInteger executedChunkTasks = new AtomicInteger();
        try {
            final Future<?> blocker = testPool.submit(() -> {
                workerEntered.countDown();
                try {
                    assertTrue(releaseWorker.await(10, TimeUnit.SECONDS));
                } catch (final InterruptedException interrupted) {
                    workerInterrupted.set(true);
                    Thread.currentThread().interrupt();
                }
            });
            assertTrue(workerEntered.await(10, TimeUnit.SECONDS));

            final ExecutorService countingPool = new java.util.concurrent.AbstractExecutorService() {
                @Override
                public void shutdown() {
                    testPool.shutdown();
                }

                @Override
                public List<Runnable> shutdownNow() {
                    return testPool.shutdownNow();
                }

                @Override
                public boolean isShutdown() {
                    return testPool.isShutdown();
                }

                @Override
                public boolean isTerminated() {
                    return testPool.isTerminated();
                }

                @Override
                public boolean awaitTermination(final long timeout, final TimeUnit unit) throws InterruptedException {
                    return testPool.awaitTermination(timeout, unit);
                }

                @Override
                public void execute(final Runnable command) {
                    testPool.execute(() -> {
                        if (!Thread.currentThread().isInterrupted()) {
                            executedChunkTasks.incrementAndGet();
                        }
                        command.run();
                    });
                }
            };

            final ParallelZipEntryBuilder builder = new ParallelZipEntryBuilder(1, countingPool, 4);
            final byte[] chunk = new byte[512 * 1024];
            builder.write(chunk);
            builder.write(chunk);
            builder.write(chunk);
            builder.write(new byte[1024]);

            final List<CompletableFuture<ParallelZipEntryBuilder.CompressedChunk>> queuedFutures =
                    builder.snapshotAsyncChunks();
            assertEquals(2, queuedFutures.size(), "Expected 2 queued intermediate chunk futures");
            assertEquals(2, builder.pendingAsyncChunkCount(), "Expected 2 queued intermediate chunk futures");
            assertTrue(builder.hasBufferedChunkData(), "Expected buffered current/pending chunks before close");

            builder.close();

            assertTrue(builder.isCancelled(), "close() must mark builder cancelled");
            for (final CompletableFuture<ParallelZipEntryBuilder.CompressedChunk> future : queuedFutures) {
                assertTrue(future.isCancelled(), "close() must cancel every incomplete queued chunk future");
            }
            assertEquals(0, builder.pendingAsyncChunkCount(), "close() must clear asyncChunks list");
            assertFalse(builder.hasBufferedChunkData(), "close() must release currentBuf and pendingFullChunk");
            assertThrows(IOException.class, () -> builder.write(new byte[1]));
            assertThrows(IOException.class, builder::toZipBytes);

            releaseWorker.countDown();
            blocker.get(10, TimeUnit.SECONDS);
            testPool.shutdown();
            assertTrue(testPool.awaitTermination(10, TimeUnit.SECONDS));
            assertFalse(workerInterrupted.get(), "close() must cancel with mayInterruptIfRunning=false");
            assertEquals(2, executedChunkTasks.get(), "Queued wrapper runnables drain without compressing");
        } finally {
            releaseWorker.countDown();
            testPool.shutdownNow();
        }
    }

    @Test
    void parallelZipEntryBuilderEnforcesBoundedQueueAndInlineBackpressure() throws Exception {
        final int workers = ParallelZipEntryBuilder.poolWorkerCount();
        final int queueCapacity = ParallelZipEntryBuilder.poolQueueCapacity();
        assertTrue(queueCapacity > 0 && queueCapacity <= workers * 4, "Queue capacity must stay tightly bounded");
        final ThreadPoolExecutor sharedPool =
                assertInstanceOf(ThreadPoolExecutor.class, ParallelZipEntryBuilder.getOrCreatePool());
        assertEquals(
                queueCapacity,
                sharedPool.getQueue().size() + sharedPool.getQueue().remainingCapacity(),
                "Shared pool queue capacity must match bounded poolQueueCapacity()");

        final ThreadPoolExecutor testPool =
                RuntimeThreads.fixedLane(1, 16, RuntimeThreads.daemonThreads("test-zip-backpressure"));
        final CountDownLatch workerEntered = new CountDownLatch(1);
        final CountDownLatch releaseWorker = new CountDownLatch(1);
        final AtomicInteger submittedToPool = new AtomicInteger();
        try {
            final Future<?> blocker = testPool.submit(() -> {
                workerEntered.countDown();
                try {
                    assertTrue(releaseWorker.await(10, TimeUnit.SECONDS));
                } catch (final InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                }
            });
            assertTrue(workerEntered.await(10, TimeUnit.SECONDS));

            final ExecutorService trackingPool = new java.util.concurrent.AbstractExecutorService() {
                @Override
                public void shutdown() {
                    testPool.shutdown();
                }

                @Override
                public List<Runnable> shutdownNow() {
                    return testPool.shutdownNow();
                }

                @Override
                public boolean isShutdown() {
                    return testPool.isShutdown();
                }

                @Override
                public boolean isTerminated() {
                    return testPool.isTerminated();
                }

                @Override
                public boolean awaitTermination(final long timeout, final TimeUnit unit) throws InterruptedException {
                    return testPool.awaitTermination(timeout, unit);
                }

                @Override
                public void execute(final Runnable command) {
                    submittedToPool.incrementAndGet();
                    testPool.execute(command);
                }
            };

            final int permitBound = 2;
            final byte[] payload = new byte[6 * 512 * 1024 + 1024];
            final Random rng = new Random(0x13579BDFL);
            for (int i = 0; i < payload.length; i++) {
                payload[i] = (byte) ((i % 29 == 0) ? rng.nextInt(96) : ('A' + (i % 26)));
            }

            final byte[] zipBytes;
            try (ParallelZipEntryBuilder builder = new ParallelZipEntryBuilder(1, trackingPool, permitBound)) {
                builder.write(payload);
                assertEquals(5, builder.pendingAsyncChunkCount(), "Expected 5 intermediate chunks for 6+ chunk write");
                assertEquals(
                        permitBound,
                        submittedToPool.get(),
                        "Burst writes must not submit more than permitBound tasks to executor");
                assertEquals(
                        5 - permitBound,
                        builder.completedAsyncChunkCount(),
                        "Chunks beyond permitBound must execute inline on the caller thread");

                releaseWorker.countDown();
                blocker.get(10, TimeUnit.SECONDS);
                zipBytes = builder.toZipBytes();
            }

            try (ZipInputStream zis = new ZipInputStream(new ByteArrayInputStream(zipBytes))) {
                final ZipEntry entry = zis.getNextEntry();
                assertNotNull(entry);
                assertEquals("contents", entry.getName());
                assertArrayEquals(payload, zis.readAllBytes());
                assertNull(zis.getNextEntry());
            }
        } finally {
            releaseWorker.countDown();
            testPool.shutdownNow();
        }
    }

    @Test
    void zeroCopyRawEntryStreamReusesSingleArrayAndFallsBackOnMultipleWrites() throws IOException {
        final byte[] owned = "png-payload-0123456789".getBytes(StandardCharsets.UTF_8);
        try (ByteArrayOutputStream rawStream = ArchiveWriterSaveBridge.newEntryBufferStream("RAW")) {
            rawStream.write(owned);
            assertSame(owned, rawStream.toByteArray());
        }

        try (ByteArrayOutputStream multiStream = ArchiveWriterSaveBridge.newEntryBufferStream("RAW")) {
            multiStream.write(owned);
            multiStream.write('-');
            multiStream.write(owned, 4, 7);
            final byte[] actual = multiStream.toByteArray();
            assertEquals("png-payload-0123456789-payload", new String(actual, StandardCharsets.UTF_8));
        }

        try (ByteArrayOutputStream fastStream = ArchiveWriterSaveBridge.newEntryBufferStream("FAST")) {
            fastStream.write(owned);
            assertArrayEquals(owned, fastStream.toByteArray());
        }
    }

    @Test
    void bufferedRandomAccessWriterMatchesUnbufferedFileLayoutAndLeavesPayloadImmutable(@TempDir final Path tempDir)
            throws IOException {
        final Path bufferedFile = tempDir.resolve("buffered.dat");
        final Path stockFile = tempDir.resolve("stock.dat");

        final byte[] largePayload = new byte[300_000];
        new Random(0x11223344L).nextBytes(largePayload);
        final byte[] snapshotBefore = largePayload.clone();
        final int negativeKey = 0x80123456;

        final long bufferedOffsetSlot;
        try (RandomAccessFile raf = new RandomAccessFile(bufferedFile.toFile(), "rw")) {
            final BufferedRandomAccessWriter writer = new BufferedRandomAccessWriter(raf);
            writer.writeByte((byte) 0x5A, 0);
            writer.writeShort((short) 0x1234, negativeKey);
            writer.writeInt(0xDEADBEEF, negativeKey);
            writer.writeZeros(7);
            bufferedOffsetSlot = writer.getFilePointer();
            writer.writeLong(0L, negativeKey);
            final long payloadStart = writer.getFilePointer();
            writer.writeBytes(largePayload, 0, largePayload.length, negativeKey, false);
            assertArrayEquals(snapshotBefore, largePayload, "Input array must stay immutable when obfuscated");
            writer.writeBytes(largePayload, 100, 50_000, 0, false);
            writer.writeByte((byte) 98, 0);
            writer.writeByte((byte) 99, 0);
            writer.seek(bufferedOffsetSlot);
            writer.writeLong(payloadStart, negativeKey);
            writer.flushAndGetFile().getChannel().force(true);
            writer.close();
        }

        final long stockOffsetSlot;
        try (RandomAccessFile raf = new RandomAccessFile(stockFile.toFile(), "rw")) {
            raf.writeByte((byte) (0x5A ^ 0));
            raf.writeShort((short) (0x1234 ^ negativeKey));
            raf.writeInt(0xDEADBEEF ^ negativeKey);
            for (int i = 0; i < 7; i++) {
                raf.writeByte(0);
            }
            stockOffsetSlot = raf.getFilePointer();
            final long mask = (((long) negativeKey) << 32) | ((long) negativeKey);
            raf.writeLong(0L ^ mask);
            final long payloadStart = raf.getFilePointer();
            final byte[] tmp = largePayload.clone();
            for (int i = 0; i < tmp.length; i++) {
                tmp[i] = (byte) (tmp[i] ^ negativeKey);
            }
            raf.write(tmp);
            raf.write(largePayload, 100, 50_000);
            raf.writeByte(98);
            raf.writeByte(99);
            raf.seek(stockOffsetSlot);
            raf.writeLong(payloadStart ^ mask);
            raf.getChannel().force(true);
        }

        assertEquals(stockOffsetSlot, bufferedOffsetSlot);
        assertArrayEquals(Files.readAllBytes(stockFile), Files.readAllBytes(bufferedFile));
    }

    @Test
    void bufferedRandomAccessWriterTracksNonZeroInitialOffsetAndExternalHandleMutations(@TempDir final Path tempDir)
            throws IOException {
        final Path bufferedFile = tempDir.resolve("buffered-desync.dat");
        final Path stockFile = tempDir.resolve("stock-desync.dat");
        final byte[] prefix = new byte[48];
        for (int i = 0; i < prefix.length; i++) {
            prefix[i] = (byte) (0x20 + i);
        }
        Files.write(bufferedFile, prefix);
        Files.write(stockFile, prefix);

        final byte[] smallChunk = new byte[] {11, 22, 33, 44, 55};
        final byte[] largeUnmasked = new byte[262_144 + 19];
        new Random(0x2468ACE0L).nextBytes(largeUnmasked);
        final int key = 0x5A;

        try (RandomAccessFile bufferedRaf = new RandomAccessFile(bufferedFile.toFile(), "rw");
                RandomAccessFile stockRaf = new RandomAccessFile(stockFile.toFile(), "rw")) {
            // Start both handles at a non-zero initial offset.
            bufferedRaf.seek(16L);
            stockRaf.seek(16L);

            final BufferedRandomAccessWriter writer = new BufferedRandomAccessWriter(bufferedRaf);
            assertEquals(16L, writer.getFilePointer());
            assertEquals(stockRaf.getFilePointer(), writer.getFilePointer());

            writer.writeInt(0x11223344, key);
            stockRaf.writeInt(0x11223344 ^ key);
            assertEquals(stockRaf.getFilePointer(), writer.getFilePointer());

            // Expose raw handle, mutate externally via seek + write, and verify getFilePointer and zero-length no-ops.
            final long preMutationOffset = writer.getFilePointer();
            final RandomAccessFile raw1 = writer.flushAndGetFile();
            assertSame(bufferedRaf, raw1);
            raw1.seek(4L);
            stockRaf.seek(4L);
            raw1.write(new byte[] {(byte) 0xAA, (byte) 0xBB, (byte) 0xCC});
            stockRaf.write(new byte[] {(byte) 0xAA, (byte) 0xBB, (byte) 0xCC});
            assertEquals(stockRaf.getFilePointer(), writer.getFilePointer());

            // Zero-length writes while desynced must remain safe no-ops and preserve desync tracking.
            writer.writeZeros(0);
            writer.writeBytes(smallChunk, 0, 0, key, false);
            assertEquals(stockRaf.getFilePointer(), writer.getFilePointer());

            // Repeated flushAndGetFile() calls must keep desync tracking intact without corrupting offset.
            final RandomAccessFile raw2 = writer.flushAndGetFile();
            assertSame(bufferedRaf, raw2);
            raw2.seek(32L);
            stockRaf.seek(32L);
            raw2.writeByte(0x7F);
            stockRaf.writeByte(0x7F);
            assertEquals(stockRaf.getFilePointer(), writer.getFilePointer());

            // Seeking back to the pre-mutation offset must not be skipped due to stale bufferStartOffset.
            writer.seek(preMutationOffset);
            stockRaf.seek(preMutationOffset);
            assertEquals(stockRaf.getFilePointer(), writer.getFilePointer());
            writer.writeShort((short) 0x5566, key);
            stockRaf.writeShort((short) (0x5566 ^ key));
            assertEquals(stockRaf.getFilePointer(), writer.getFilePointer());

            // Resync via buffered writeZeros after external seek.
            final RandomAccessFile raw3 = writer.flushAndGetFile();
            raw3.seek(40L);
            stockRaf.seek(40L);
            writer.writeZeros(4);
            stockRaf.write(new byte[4]);
            assertEquals(stockRaf.getFilePointer(), writer.getFilePointer());

            // Resync via buffered writeByte (ensureSpace) after external write.
            final RandomAccessFile raw4 = writer.flushAndGetFile();
            raw4.seek(48L);
            stockRaf.seek(48L);
            raw4.writeByte(0x19);
            stockRaf.writeByte(0x19);
            writer.writeByte((byte) 0x2A, key);
            stockRaf.writeByte((byte) (0x2A ^ key));
            assertEquals(stockRaf.getFilePointer(), writer.getFilePointer());

            // Resync via large unmasked writeBytes after external seek.
            final RandomAccessFile raw5 = writer.flushAndGetFile();
            raw5.seek(64L);
            stockRaf.seek(64L);
            writer.writeBytes(largeUnmasked, 0, largeUnmasked.length, 0, false);
            stockRaf.write(largeUnmasked);
            assertEquals(stockRaf.getFilePointer(), writer.getFilePointer());

            // Resync via masked writeBytes after external seek.
            final RandomAccessFile raw6 = writer.flushAndGetFile();
            raw6.seek(12L);
            stockRaf.seek(12L);
            writer.writeBytes(smallChunk, 0, smallChunk.length, key, false);
            final byte[] maskedSmall = smallChunk.clone();
            for (int i = 0; i < maskedSmall.length; i++) {
                maskedSmall[i] = (byte) (maskedSmall[i] ^ key);
            }
            stockRaf.write(maskedSmall);
            assertEquals(stockRaf.getFilePointer(), writer.getFilePointer());

            writer.close();
        }

        assertArrayEquals(Files.readAllBytes(stockFile), Files.readAllBytes(bufferedFile));
    }

    @Test
    void losslessPngEncoderMatchesImageIoAcrossSupportedBufferedImageTypes(@TempDir final Path tempDir)
            throws IOException {
        final Random rng = new Random(0x98765432L);
        final int[] types = {
            BufferedImage.TYPE_INT_ARGB,
            BufferedImage.TYPE_4BYTE_ABGR,
            BufferedImage.TYPE_INT_RGB,
            BufferedImage.TYPE_3BYTE_BGR
        };
        for (final int imageType : types) {
            final int w = 73;
            final int h = 41;
            final BufferedImage img = new BufferedImage(w, h, imageType);
            final int[] expected = new int[w * h];
            for (int y = 0; y < h; y++) {
                for (int x = 0; x < w; x++) {
                    final int argb =
                            imageType == BufferedImage.TYPE_INT_RGB || imageType == BufferedImage.TYPE_3BYTE_BGR
                                    ? (0xFF000000 | rng.nextInt(0x01000000))
                                    : rng.nextInt();
                    img.setRGB(x, y, argb);
                    expected[y * w + x] = img.getRGB(x, y);
                }
            }

            final ByteArrayOutputStream streamOut = new ByteArrayOutputStream();
            assertTrue(ImageSaveFastPngSupport.trySavePng(img, streamOut, "PNG"));
            final BufferedImage fromStream = ImageIO.read(new ByteArrayInputStream(streamOut.toByteArray()));
            assertNotNull(fromStream);
            assertArrayEquals(expected, fromStream.getRGB(0, 0, w, h, null, 0, w), "Stream mismatch for " + imageType);

            final Path fileOut = tempDir.resolve("img-" + imageType + ".png");
            assertTrue(ImageSaveFastPngSupport.trySavePng(img, fileOut.toFile(), "png"));
            final BufferedImage fromFile = ImageIO.read(fileOut.toFile());
            assertNotNull(fromFile);
            assertArrayEquals(expected, fromFile.getRGB(0, 0, w, h, null, 0, w), "File mismatch for " + imageType);

            assertArrayEquals(streamOut.toByteArray(), ImageSaveFastPngSupport.encodePngIfSupported(img));
            assertArrayEquals(streamOut.toByteArray(), ImageSaveFastPngSupport.encodePngSequentialIfSupported(img));
        }

        final BufferedImage premul = new BufferedImage(4, 4, BufferedImage.TYPE_INT_ARGB_PRE);
        final Path untouched = tempDir.resolve("premul.png");
        assertFalse(ImageSaveFastPngSupport.trySavePng(premul, untouched.toFile(), "png"));
        assertFalse(Files.exists(untouched));
    }

    @Test
    void fastPngSupportTriStateStatusIsolatesIoFailuresFromFallback(@TempDir final Path tempDir) {
        final BufferedImage img = new BufferedImage(32, 32, BufferedImage.TYPE_INT_ARGB);
        final BufferedImage premul = new BufferedImage(4, 4, BufferedImage.TYPE_INT_ARGB_PRE);
        final ByteArrayOutputStream okStream = new ByteArrayOutputStream();

        assertEquals(
                ImageSaveFastPngSupport.RESULT_FALLBACK,
                ImageSaveFastPngSupport.trySavePngStatus(null, okStream, "png"));
        assertEquals(
                ImageSaveFastPngSupport.RESULT_FALLBACK, ImageSaveFastPngSupport.trySavePngStatus(img, null, "png"));
        assertEquals(
                ImageSaveFastPngSupport.RESULT_FALLBACK, ImageSaveFastPngSupport.trySavePngStatus(img, okStream, null));
        assertEquals(
                ImageSaveFastPngSupport.RESULT_FALLBACK,
                ImageSaveFastPngSupport.trySavePngStatus(img, okStream, "jpg"));
        assertEquals(
                ImageSaveFastPngSupport.RESULT_FALLBACK,
                ImageSaveFastPngSupport.trySavePngStatus(premul, okStream, "png"));
        assertEquals(0, okStream.size());

        final FailingMidStreamOutputStream midStreamFail = new FailingMidStreamOutputStream(16);
        assertEquals(
                ImageSaveFastPngSupport.RESULT_IO_FAILURE,
                ImageSaveFastPngSupport.trySavePngStatus(img, midStreamFail, "png"));
        assertTrue(midStreamFail.bytesWritten() > 0, "Expected partial PNG bytes before simulated I/O error");

        final OutputStream flushFail = new ByteArrayOutputStream() {
            @Override
            public void flush() throws IOException {
                throw new IOException("simulated flush failure");
            }
        };
        assertEquals(
                ImageSaveFastPngSupport.RESULT_IO_FAILURE,
                ImageSaveFastPngSupport.trySavePngStatus(img, flushFail, "png"));

        try {
            ImageSaveFastPngSupport.registerPreparedPngConsumer(out -> {
                out.write(new byte[] {(byte) 0x89, 'P', 'N', 'G'});
                throw new IOException("simulated prepared consumer failure");
            });
            final ByteArrayOutputStream consumerTarget = new ByteArrayOutputStream();
            assertEquals(
                    ImageSaveFastPngSupport.RESULT_IO_FAILURE,
                    ImageSaveFastPngSupport.trySavePngStatus(img, consumerTarget, "png"));
            assertEquals(4, consumerTarget.size());
        } finally {
            ImageSaveFastPngSupport.registerPreparedPngConsumer(null);
        }

        assertEquals(
                ImageSaveFastPngSupport.RESULT_IO_FAILURE,
                ImageSaveFastPngSupport.trySavePngStatus(img, tempDir.toFile(), "png"));
    }

    @Test
    void utImagePngPatcherReturnsFalseWithoutFallbackOnIoFailure(@TempDir final Path tempDir) throws Exception {
        final Map<String, byte[]> stubs = new HashMap<>();
        stubs.put("jp/noids/framework/e/c", emptyStubClass("jp/noids/framework/e/c"));
        final byte[] rawUtImage = syntheticUtImageBytes();
        final InMemoryClassLoader loader = new InMemoryClassLoader(getClass().getClassLoader(), stubs);
        final byte[] patchedUtImage = UtImagePngPatcher.tryPatch(UtImagePngPatcher.TARGET, loader, rawUtImage);
        assertNotNull(patchedUtImage);
        loader.define(UtImagePngPatcher.TARGET, patchedUtImage);

        final Class<?> utImageClass = loader.loadClass(UtImagePngPatcher.TARGET.replace('/', '.'));
        final Class<?> paramClass = loader.loadClass("jp.noids.framework.e.c");
        final Method saveImageExe = utImageClass.getMethod(
                "saveImage_exe", BufferedImage.class, Object.class, String.class, float.class, paramClass);
        final Field fallbackCalls = utImageClass.getField("fallbackCalls");

        final BufferedImage img = new BufferedImage(24, 24, BufferedImage.TYPE_INT_ARGB);
        final ByteArrayOutputStream okOut = new ByteArrayOutputStream();
        assertTrue((boolean) saveImageExe.invoke(null, img, okOut, "png", 1.0f, null));
        assertEquals(0, fallbackCalls.getInt(null));
        assertNotNull(ImageIO.read(new ByteArrayInputStream(okOut.toByteArray())));

        final FailingMidStreamOutputStream failingOut = new FailingMidStreamOutputStream(16);
        assertFalse((boolean) saveImageExe.invoke(null, img, failingOut, "png", 1.0f, null));
        assertEquals(0, fallbackCalls.getInt(null), "Stock fallback must not run after mid-stream OutputStream error");
        assertEquals(16, failingOut.bytesWritten(), "Fallback must not append additional bytes to failing stream");

        assertFalse((boolean) saveImageExe.invoke(null, img, tempDir.toFile(), "png", 1.0f, null));
        assertEquals(0, fallbackCalls.getInt(null), "Stock fallback must not run after File write I/O error");

        final BufferedImage premul = new BufferedImage(4, 4, BufferedImage.TYPE_INT_ARGB_PRE);
        assertTrue((boolean) saveImageExe.invoke(null, premul, new ByteArrayOutputStream(), "png", 1.0f, null));
        assertEquals(1, fallbackCalls.getInt(null));

        assertTrue((boolean) saveImageExe.invoke(null, img, new ByteArrayOutputStream(), "jpg", 1.0f, null));
        assertEquals(2, fallbackCalls.getInt(null));
    }

    @Test
    void streamingXmlArchivePatcherClearsPendingDocumentOnException() throws Exception {
        StreamingXmlArchiveBridge.clearPendingDocument();
        final AtomicBoolean pendingSeenBeforeThrow = new AtomicBoolean();

        final Map<String, byte[]> stubs = new HashMap<>();
        stubs.put("org/jdom/Document", emptyStubClass("org/jdom/Document"));
        stubs.put("com/live2d/util/aL", syntheticXmlUtilBytes());
        stubs.put("com/live2d/serialize/CompressOption", emptyStubClass("com/live2d/serialize/CompressOption"));
        stubs.put("com/live2d/graphics/CWritableImage", emptyStubClass("com/live2d/graphics/CWritableImage"));
        stubs.put("com/live2d/serialize/XmlWriter", emptyStubClass("com/live2d/serialize/XmlWriter"));
        stubs.put("kotlin/jvm/functions/Function2", emptyInterfaceStub("kotlin/jvm/functions/Function2"));
        stubs.put(
                "com/live2d/serialize/archiver/ArchiveWriter",
                syntheticArchiveWriterBytes("com/live2d/serialize/archiver/ArchiveWriter"));

        final InMemoryClassLoader loader = new InMemoryClassLoader(getClass().getClassLoader(), stubs);
        final byte[] rawSerializer = syntheticThrowingSerializeExeBytes();
        final byte[] patchedSerializer =
                StreamingXmlArchivePatcher.tryPatch(StreamingXmlArchivePatcher.TARGET, loader, rawSerializer);
        assertNotNull(patchedSerializer);
        loader.define(StreamingXmlArchivePatcher.TARGET, patchedSerializer);

        final Class<?> serializerClass = loader.loadClass(StreamingXmlArchivePatcher.TARGET.replace('/', '.'));
        final Object serializer = serializerClass.getDeclaredConstructor().newInstance();
        final Method serializeExe = serializerClass.getMethod(
                "serialize_exe",
                Object.class,
                boolean.class,
                loader.loadClass("com.live2d.serialize.CompressOption"),
                loader.loadClass("com.live2d.graphics.CWritableImage"),
                HashMap.class,
                boolean.class,
                int.class);

        final Runnable probeBeforeThrow = () -> pendingSeenBeforeThrow.set(readPendingDocumentThreadLocal() != null);
        final InvocationTargetException thrown = assertThrows(
                InvocationTargetException.class,
                () -> serializeExe.invoke(serializer, probeBeforeThrow, true, null, null, null, false, 0));
        final IllegalStateException cause = assertInstanceOf(IllegalStateException.class, thrown.getCause());
        assertEquals("simulated xml archive failure", cause.getMessage());
        assertTrue(
                pendingSeenBeforeThrow.get(),
                "Expected captureDocumentForArchive to populate PENDING_DOCUMENT before throwing");
        assertNull(
                readPendingDocumentThreadLocal(),
                "Expected StreamingXmlArchivePatcher catch-all handler to clear PENDING_DOCUMENT on exception");
    }

    @Test
    void streamingXmlArchiveFallbackProxyHandlesObjectMethodsInvokeAndUnsupportedMethods() throws Throwable {
        StreamingXmlArchiveBridge.clearPendingDocument();
        final String expectedXml = "<root/>";
        final Map<String, byte[]> stubs = syntheticFallbackArchiveStubs(expectedXml);
        final InMemoryClassLoader loader = new InMemoryClassLoader(getClass().getClassLoader(), stubs, true);

        final Object document =
                loader.loadClass("org.jdom.Document").getDeclaredConstructor().newInstance();
        final Object compressOption = loader.loadClass("com.live2d.serialize.CompressOption")
                .getDeclaredConstructor()
                .newInstance();
        final Class<?> archiveWriterClass = loader.loadClass("com.live2d.serialize.archiver.ArchiveWriter");
        final Object archiveWriter = archiveWriterClass.getDeclaredConstructor().newInstance();
        final Class<?> function2Class = loader.loadClass("kotlin.jvm.functions.Function2");

        try {
            StreamingXmlArchiveBridge.captureDocumentForArchive(null, document, "  ", true);
            final String resolvedPath = StreamingXmlArchiveBridge.addMainXmlEntry(
                    archiveWriter, "main.xml", "MAIN_XML", compressOption, null);
            assertEquals("main.xml", resolvedPath);

            final Object proxy = archiveWriterClass.getField("capturedLambda").get(archiveWriter);
            assertNotNull(proxy);
            assertTrue(Proxy.isProxyClass(proxy.getClass()));

            assertEquals("StreamingXmlArchiveFallbackWriter", proxy.toString());
            assertEquals(System.identityHashCode(proxy), proxy.hashCode());
            assertTrue(proxy.equals(proxy));
            assertFalse(proxy.equals(new Object()));
            assertFalse(proxy.equals(null));

            final InvocationHandler handler = Proxy.getInvocationHandler(proxy);
            final Method equalsMethod = Object.class.getMethod("equals", Object.class);
            assertEquals(Boolean.FALSE, handler.invoke(proxy, equalsMethod, null));
            assertEquals(Boolean.FALSE, handler.invoke(proxy, equalsMethod, new Object[0]));

            final Method invokeMethod = function2Class.getMethod("invoke", Object.class, Object.class);
            final ByteArrayOutputStream out = new ByteArrayOutputStream();
            assertNull(invokeMethod.invoke(proxy, "main.xml", out));
            assertEquals(expectedXml, out.toString(StandardCharsets.UTF_8));
            final UnsupportedOperationException wrongArityFailure = assertThrows(
                    UnsupportedOperationException.class,
                    () -> handler.invoke(proxy, invokeMethod, new Object[] {"main.xml"}));
            assertEquals("invoke", wrongArityFailure.getMessage());

            final Method unexpectedMethod = function2Class.getMethod("unexpectedMethod");
            final InvocationTargetException directFailure =
                    assertThrows(InvocationTargetException.class, () -> unexpectedMethod.invoke(proxy));
            final UnsupportedOperationException directCause =
                    assertInstanceOf(UnsupportedOperationException.class, directFailure.getCause());
            assertEquals("unexpectedMethod", directCause.getMessage());

            archiveWriterClass.getField("invokeUnexpected").setBoolean(archiveWriter, true);
            StreamingXmlArchiveBridge.captureDocumentForArchive(null, document, "  ", true);
            final IllegalStateException wrappedFailure = assertThrows(
                    IllegalStateException.class,
                    () -> StreamingXmlArchiveBridge.addMainXmlEntry(
                            archiveWriter, "main.xml", "MAIN_XML", compressOption, null));
            assertEquals("Failed fallback XML serialization", wrappedFailure.getMessage());
            final InvocationTargetException wrappedInvocationFailure =
                    assertInstanceOf(InvocationTargetException.class, wrappedFailure.getCause());
            final UnsupportedOperationException wrappedCause =
                    assertInstanceOf(UnsupportedOperationException.class, wrappedInvocationFailure.getCause());
            assertEquals("unexpectedMethod", wrappedCause.getMessage());
        } finally {
            StreamingXmlArchiveBridge.clearPendingDocument();
        }
    }

    @Test
    void preEncoderEncodesMultipleLargeImagesSequentiallyWithoutStripLaneFanOut() throws Exception {
        final InMemoryClassLoader loader = newPreEncoderStubLoader();
        final Random rng = new Random(0x5A7E1234L);
        final int width = 1024;
        final int height = 1024;
        final List<BufferedImage> images = new ArrayList<>();
        final List<int[]> expectedPixels = new ArrayList<>();
        final List<Object> resources = new ArrayList<>();
        for (int i = 0; i < 3; i++) {
            final BufferedImage img = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
            final int[] expected = new int[width * height];
            for (int y = 0; y < height; y++) {
                final int rowBase = y * width;
                for (int x = 0; x < width; x++) {
                    final int argb = ((0x80 + ((x + y + i) & 0x7F)) << 24) | (rng.nextInt() & 0x00FFFFFF);
                    img.setRGB(x, y, argb);
                    expected[rowBase + x] = argb;
                }
            }
            images.add(img);
            expectedPixels.add(expected);
            resources.add(newSyntheticImageResource(loader, img, () -> {
                throw new AssertionError("Supported ARGB image should not fall back to getPngBytes");
            }));
        }

        final Object modelSource = newSyntheticModelSource(loader, resources);
        final ThreadPoolExecutor testPool =
                RuntimeThreads.fixedLane(3, 16, RuntimeThreads.daemonThreads("test-preencode-seq"));
        final long stripTasksBefore = readFastPngStripLaneTaskCount();
        try {
            ImageSavePreEncoder.preEncodeBeforeSerialize(modelSource, testPool);
            assertEquals(0L, ImageSavePreEncoder.currentInFlightPixels(), "inFlightPixels must return to zero");
            assertEquals(
                    stripTasksBefore,
                    readFastPngStripLaneTaskCount(),
                    "Multi-image pre-encoding must not fan out strip tasks to FastPngEncoder.STRIP_LANE");

            final Method getImageFileBuf = loader.loadClass("com.live2d.graphics.CImageResource")
                    .getMethod("access$getImageFileBuf$p", loader.loadClass("com.live2d.graphics.CImageResource"));
            for (int i = 0; i < resources.size(); i++) {
                final byte[] encoded = (byte[]) getImageFileBuf.invoke(null, resources.get(i));
                assertNotNull(encoded, "Pre-encoded PNG bytes must be populated for resource " + i);
                final BufferedImage decoded = ImageIO.read(new ByteArrayInputStream(encoded));
                assertNotNull(decoded);
                assertArrayEquals(
                        expectedPixels.get(i),
                        decoded.getRGB(0, 0, width, height, null, 0, width),
                        "Decoded pixels must match source for resource " + i);
            }
        } finally {
            testPool.shutdownNow();
            assertTrue(testPool.awaitTermination(10, TimeUnit.SECONDS));
        }
    }

    @Test
    void preEncoderCancelsRemainingFuturesAndReleasesBudgetOnInterrupt() throws Exception {
        final InMemoryClassLoader loader = newPreEncoderStubLoader();
        final CountDownLatch firstTaskStarted = new CountDownLatch(1);
        final CountDownLatch allTasksSubmitted = new CountDownLatch(PRE_ENCODE_CANDIDATE_COUNT);
        final CountDownLatch releaseFallback = new CountDownLatch(1);
        final AtomicBoolean runningTaskInterrupted = new AtomicBoolean();
        final AtomicInteger queuedFallbackCalls = new AtomicInteger();

        final BufferedImage unsupported = new BufferedImage(32, 32, BufferedImage.TYPE_INT_ARGB_PRE);
        final List<Object> resources = new ArrayList<>();
        resources.add(newSyntheticImageResource(loader, unsupported, () -> {
            firstTaskStarted.countDown();
            try {
                releaseFallback.await(10, TimeUnit.SECONDS);
            } catch (final InterruptedException interrupted) {
                runningTaskInterrupted.set(true);
                Thread.currentThread().interrupt();
            }
            return null;
        }));
        for (int i = 1; i < PRE_ENCODE_CANDIDATE_COUNT; i++) {
            resources.add(newSyntheticImageResource(loader, unsupported, () -> {
                queuedFallbackCalls.incrementAndGet();
                return new byte[] {1, 2, 3};
            }));
        }

        final Object modelSource = newSyntheticModelSource(loader, resources);
        final ThreadPoolExecutor rawPool =
                RuntimeThreads.fixedLane(1, 16, RuntimeThreads.daemonThreads("test-preencode-cancel"));
        final List<Future<?>> trackedFutures = new CopyOnWriteArrayList<>();
        final ExecutorService trackingPool = new java.util.concurrent.AbstractExecutorService() {
            @Override
            public void shutdown() {
                rawPool.shutdown();
            }

            @Override
            public List<Runnable> shutdownNow() {
                return rawPool.shutdownNow();
            }

            @Override
            public boolean isShutdown() {
                return rawPool.isShutdown();
            }

            @Override
            public boolean isTerminated() {
                return rawPool.isTerminated();
            }

            @Override
            public boolean awaitTermination(final long timeout, final TimeUnit unit) throws InterruptedException {
                return rawPool.awaitTermination(timeout, unit);
            }

            @Override
            public void execute(final Runnable command) {
                rawPool.execute(command);
            }

            @Override
            public <T> Future<T> submit(final Callable<T> task) {
                final Future<T> future = rawPool.submit(task);
                trackedFutures.add(future);
                allTasksSubmitted.countDown();
                return future;
            }
        };

        final AtomicBoolean callerInterruptRestored = new AtomicBoolean();
        final AtomicReference<Throwable> callerFailure = new AtomicReference<>();
        final Thread caller = new Thread(
                () -> {
                    try {
                        ImageSavePreEncoder.preEncodeBeforeSerialize(modelSource, trackingPool);
                        callerInterruptRestored.set(Thread.currentThread().isInterrupted());
                    } catch (final Throwable failure) {
                        callerFailure.set(failure);
                    }
                },
                "test-preencode-interrupt-caller");

        try {
            caller.start();
            assertTrue(firstTaskStarted.await(10, TimeUnit.SECONDS), "First worker task should start");
            assertTrue(
                    allTasksSubmitted.await(10, TimeUnit.SECONDS),
                    "All candidate tasks should be submitted before interruption");
            caller.interrupt();
            caller.join(10_000L);
            assertFalse(caller.isAlive(), "Caller thread should exit promptly after interrupt");
            assertNull(callerFailure.get(), "Interrupted pre-encode must not throw");
            assertTrue(callerInterruptRestored.get(), "Caller interrupt flag must be restored");
            assertEquals(
                    PRE_ENCODE_CANDIDATE_COUNT,
                    trackedFutures.size(),
                    "All 4 candidate tasks should have been submitted");
            for (final Future<?> future : trackedFutures) {
                assertTrue(future.isDone(), "Every submitted future must be done or cancelled");
                assertTrue(future.isCancelled(), "Incomplete futures must be cancelled on interrupt");
            }

            rawPool.shutdown();
            assertTrue(rawPool.awaitTermination(10, TimeUnit.SECONDS));
            assertTrue(runningTaskInterrupted.get(), "In-flight worker task must be interrupted via cancel(true)");
            assertEquals(0, queuedFallbackCalls.get(), "Cancelled queued tasks must not invoke host getPngBytes");
            assertEquals(
                    0L,
                    ImageSavePreEncoder.currentInFlightPixels(),
                    "inFlightPixels must return to zero after cancellation");
        } finally {
            releaseFallback.countDown();
            rawPool.shutdownNow();
            rawPool.awaitTermination(10, TimeUnit.SECONDS);
        }
    }

    @Test
    void preEncoderCancelsRemainingFuturesAndReleasesBudgetOnFatalError() throws Exception {
        final InMemoryClassLoader loader = newPreEncoderStubLoader();
        final CountDownLatch secondTaskStarted = new CountDownLatch(1);
        final CountDownLatch releaseSecondTask = new CountDownLatch(1);
        final AtomicBoolean secondTaskInterrupted = new AtomicBoolean();
        final AtomicInteger queuedFallbackCalls = new AtomicInteger();

        final BufferedImage unsupported = new BufferedImage(32, 32, BufferedImage.TYPE_INT_ARGB_PRE);
        final List<Object> resources = new ArrayList<>();
        resources.add(newSyntheticImageResource(loader, unsupported, () -> {
            try {
                assertTrue(secondTaskStarted.await(10, TimeUnit.SECONDS));
            } catch (final InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            }
            throw new OutOfMemoryError("simulated fatal encode error");
        }));
        resources.add(newSyntheticImageResource(loader, unsupported, () -> {
            secondTaskStarted.countDown();
            try {
                releaseSecondTask.await(10, TimeUnit.SECONDS);
            } catch (final InterruptedException interrupted) {
                secondTaskInterrupted.set(true);
                Thread.currentThread().interrupt();
            }
            return null;
        }));
        resources.add(newSyntheticImageResource(loader, unsupported, () -> {
            try {
                releaseSecondTask.await(10, TimeUnit.SECONDS);
            } catch (final InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            }
            return null;
        }));
        resources.add(newSyntheticImageResource(loader, unsupported, () -> {
            queuedFallbackCalls.incrementAndGet();
            return new byte[] {4, 5, 6};
        }));

        final Object modelSource = newSyntheticModelSource(loader, resources);
        final ThreadPoolExecutor testPool =
                RuntimeThreads.fixedLane(2, 16, RuntimeThreads.daemonThreads("test-preencode-fatal"));
        try {
            final OutOfMemoryError error = assertThrows(
                    OutOfMemoryError.class, () -> ImageSavePreEncoder.preEncodeBeforeSerialize(modelSource, testPool));
            assertEquals("simulated fatal encode error", error.getMessage());

            testPool.shutdown();
            assertTrue(testPool.awaitTermination(10, TimeUnit.SECONDS));
            assertTrue(secondTaskInterrupted.get(), "Sibling in-flight task must be interrupted on fatal error");
            assertEquals(0, queuedFallbackCalls.get(), "Queued tasks must be cancelled on fatal error");
            assertEquals(
                    0L,
                    ImageSavePreEncoder.currentInFlightPixels(),
                    "inFlightPixels must return to zero after fatal error");
        } finally {
            releaseSecondTask.countDown();
            testPool.shutdownNow();
            testPool.awaitTermination(10, TimeUnit.SECONDS);
        }
    }

    @Test
    void preEncoderDelegatesLargeAtlasesToStripLaneAndPreservesPixelParity() throws Exception {
        final InMemoryClassLoader loader = newPreEncoderStubLoader();
        final Random rng = new Random(0x4A71A501L);
        final int width = 4096;
        final int height = 4096;
        final List<int[]> expectedPixels = new ArrayList<>();
        final List<Object> resources = new ArrayList<>();
        for (int i = 0; i < 2; i++) {
            final BufferedImage img = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
            final int[] data = ((DataBufferInt) img.getRaster().getDataBuffer()).getData();
            final int seedOffset = i * 31;
            for (int y = 0; y < height; y++) {
                final int rowBase = y * width;
                final int rowColor = ((0x80 + ((y + seedOffset) & 0x7F)) << 24) | (rng.nextInt() & 0x00FFFFFF);
                for (int x = 0; x < width; x++) {
                    data[rowBase + x] = rowColor ^ ((x & 0xFF) << 8) ^ ((x + y) & 0xFF);
                }
            }
            expectedPixels.add(data.clone());
            resources.add(newSyntheticImageResource(loader, img, () -> {
                throw new AssertionError("Supported 4K ARGB atlas should not fall back to getPngBytes");
            }));
        }

        final Object modelSource = newSyntheticModelSource(loader, resources);
        final ThreadPoolExecutor testPool =
                RuntimeThreads.fixedLane(2, 16, RuntimeThreads.daemonThreads("test-preencode-4k"));
        final long stripTasksBefore = readFastPngStripLaneTaskCount();
        try {
            ImageSavePreEncoder.preEncodeBeforeSerialize(modelSource, testPool);
            assertEquals(0L, ImageSavePreEncoder.currentInFlightPixels(), "inFlightPixels must return to zero");
            if (Runtime.getRuntime().availableProcessors() > 1) {
                assertTrue(
                        readFastPngStripLaneTaskCount() > stripTasksBefore,
                        "Large 4K atlases must dispatch strip tasks to FastPngEncoder.STRIP_LANE");
            }

            final Method getImageFileBuf = loader.loadClass("com.live2d.graphics.CImageResource")
                    .getMethod("access$getImageFileBuf$p", loader.loadClass("com.live2d.graphics.CImageResource"));
            for (int i = 0; i < resources.size(); i++) {
                final byte[] encoded = (byte[]) getImageFileBuf.invoke(null, resources.get(i));
                assertNotNull(encoded, "Pre-encoded PNG bytes must be populated for 4K atlas " + i);
                final BufferedImage decoded = ImageIO.read(new ByteArrayInputStream(encoded));
                assertNotNull(decoded);
                assertArrayEquals(
                        expectedPixels.get(i),
                        decoded.getRGB(0, 0, width, height, null, 0, width),
                        "Decoded pixels must match source for 4K atlas " + i);
            }
        } finally {
            testPool.shutdownNow();
            assertTrue(testPool.awaitTermination(10, TimeUnit.SECONDS));
        }
    }

    @Test
    void preEncoderMixedWorkloadAdvancesSmallLayersWithoutBlockingOnLargeAtlas() throws Exception {
        final InMemoryClassLoader loader = newPreEncoderStubLoader();
        final int smallCount = 4;
        final CountDownLatch smallLayersEncoded = new CountDownLatch(smallCount);
        final AtomicBoolean atlasObservedSmallLayersDoneBeforeFinishing = new AtomicBoolean();

        // 8192x8192 TYPE_BYTE_BINARY has 67,108,864 pixels (> old 64M global cap) while using ~8 MiB heap.
        final BufferedImage atlas8k = new BufferedImage(8192, 8192, BufferedImage.TYPE_BYTE_BINARY);
        final byte[] atlasBytes = new byte[] {9, 8, 7, 6};
        final List<Object> resources = new ArrayList<>();
        resources.add(newSyntheticImageResource(loader, atlas8k, () -> {
            try {
                atlasObservedSmallLayersDoneBeforeFinishing.set(smallLayersEncoded.await(10, TimeUnit.SECONDS));
            } catch (final InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            }
            return atlasBytes;
        }));

        final Random rng = new Random(0x51A11256L);
        final List<int[]> expectedSmallPixels = new ArrayList<>(smallCount);
        for (int i = 0; i < smallCount; i++) {
            final BufferedImage small = new BufferedImage(256, 256, BufferedImage.TYPE_INT_ARGB);
            final int[] data = ((DataBufferInt) small.getRaster().getDataBuffer()).getData();
            for (int p = 0; p < data.length; p++) {
                data[p] = ((0x80 + ((p + i) & 0x7F)) << 24) | (rng.nextInt() & 0x00FFFFFF);
            }
            expectedSmallPixels.add(data.clone());
            resources.add(newSyntheticImageResource(loader, small, () -> {
                throw new AssertionError("Supported 256x256 ARGB layer should not fall back to getPngBytes");
            }));
        }

        final Object modelSource = newSyntheticModelSource(loader, resources);
        final ThreadPoolExecutor rawPool =
                RuntimeThreads.fixedLane(2, 16, RuntimeThreads.daemonThreads("test-preencode-mixed"));
        final ExecutorService trackingPool = new java.util.concurrent.AbstractExecutorService() {
            @Override
            public void shutdown() {
                rawPool.shutdown();
            }

            @Override
            public List<Runnable> shutdownNow() {
                return rawPool.shutdownNow();
            }

            @Override
            public boolean isShutdown() {
                return rawPool.isShutdown();
            }

            @Override
            public boolean isTerminated() {
                return rawPool.isTerminated();
            }

            @Override
            public boolean awaitTermination(final long timeout, final TimeUnit unit) throws InterruptedException {
                return rawPool.awaitTermination(timeout, unit);
            }

            @Override
            public void execute(final Runnable command) {
                rawPool.execute(command);
            }

            @Override
            public <T> Future<T> submit(final Callable<T> task) {
                return rawPool.submit(() -> {
                    try {
                        return task.call();
                    } finally {
                        smallLayersEncoded.countDown();
                    }
                });
            }
        };

        try {
            ImageSavePreEncoder.preEncodeBeforeSerialize(modelSource, trackingPool);
            assertTrue(
                    atlasObservedSmallLayersDoneBeforeFinishing.get(),
                    "Small layers must advance and finish on the regular pool while 8K atlas is in flight");
            assertEquals(0L, ImageSavePreEncoder.currentInFlightPixels(), "inFlightPixels must return to zero");

            final Method getImageFileBuf = loader.loadClass("com.live2d.graphics.CImageResource")
                    .getMethod("access$getImageFileBuf$p", loader.loadClass("com.live2d.graphics.CImageResource"));
            assertArrayEquals(atlasBytes, (byte[]) getImageFileBuf.invoke(null, resources.get(0)));
            for (int i = 0; i < smallCount; i++) {
                final byte[] encoded = (byte[]) getImageFileBuf.invoke(null, resources.get(i + 1));
                assertNotNull(encoded, "Small layer " + i + " must be pre-encoded");
                final BufferedImage decoded = ImageIO.read(new ByteArrayInputStream(encoded));
                assertNotNull(decoded);
                assertArrayEquals(
                        expectedSmallPixels.get(i),
                        decoded.getRGB(0, 0, 256, 256, null, 0, 256),
                        "Decoded pixels must match source for small layer " + i);
            }
        } finally {
            rawPool.shutdownNow();
            assertTrue(rawPool.awaitTermination(10, TimeUnit.SECONDS));
        }
    }

    @Test
    void preEncoderCancelsLargeAtlasStripEncodingAndResetsInFlightPixelsOnInterrupt() throws Exception {
        final InMemoryClassLoader loader = newPreEncoderStubLoader();
        final CountDownLatch atlasEncodeStarted = new CountDownLatch(1);
        final CountDownLatch releaseAtlas = new CountDownLatch(1);
        final AtomicInteger fallbackCalls = new AtomicInteger();

        final BufferedImage firstAtlas = new BufferedImage(4096, 4096, BufferedImage.TYPE_INT_ARGB) {
            @Override
            public WritableRaster getRaster() {
                atlasEncodeStarted.countDown();
                try {
                    releaseAtlas.await(10, TimeUnit.SECONDS);
                } catch (final InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                }
                return super.getRaster();
            }
        };
        final BufferedImage secondAtlas = new BufferedImage(4096, 4096, BufferedImage.TYPE_INT_ARGB);
        final List<Object> resources = new ArrayList<>();
        resources.add(newSyntheticImageResource(loader, firstAtlas, () -> {
            fallbackCalls.incrementAndGet();
            return new byte[] {1, 2, 3};
        }));
        resources.add(newSyntheticImageResource(loader, secondAtlas, () -> {
            fallbackCalls.incrementAndGet();
            return new byte[] {4, 5, 6};
        }));

        final Object modelSource = newSyntheticModelSource(loader, resources);
        final ThreadPoolExecutor testPool =
                RuntimeThreads.fixedLane(2, 16, RuntimeThreads.daemonThreads("test-preencode-atlas-cancel"));
        final AtomicBoolean callerInterruptRestored = new AtomicBoolean();
        final AtomicReference<Throwable> callerFailure = new AtomicReference<>();
        final Thread caller = new Thread(
                () -> {
                    try {
                        ImageSavePreEncoder.preEncodeBeforeSerialize(modelSource, testPool);
                        callerInterruptRestored.set(Thread.currentThread().isInterrupted());
                    } catch (final Throwable failure) {
                        callerFailure.set(failure);
                    }
                },
                "test-preencode-atlas-interrupt-caller");
        try {
            caller.start();
            assertTrue(atlasEncodeStarted.await(10, TimeUnit.SECONDS), "Large atlas strip encoding should start");
            caller.interrupt();
            caller.join(10_000L);
            assertFalse(caller.isAlive(), "Caller thread should exit promptly after interrupt");
            assertNull(callerFailure.get(), "Interrupted large-atlas pre-encode must not throw");
            assertTrue(callerInterruptRestored.get(), "Caller interrupt flag must be restored");
            assertEquals(0, fallbackCalls.get(), "Interrupted large-atlas encode must not fall back to getPngBytes");

            testPool.shutdown();
            assertTrue(testPool.awaitTermination(10, TimeUnit.SECONDS));
            assertEquals(
                    0L,
                    ImageSavePreEncoder.currentInFlightPixels(),
                    "inFlightPixels must return to zero after large-atlas interruption");

            final Method getImageFileBuf = loader.loadClass("com.live2d.graphics.CImageResource")
                    .getMethod("access$getImageFileBuf$p", loader.loadClass("com.live2d.graphics.CImageResource"));
            assertNull(
                    getImageFileBuf.invoke(null, resources.get(1)),
                    "Second large atlas must not be written back after interruption");
        } finally {
            releaseAtlas.countDown();
            testPool.shutdownNow();
            assertTrue(testPool.awaitTermination(10, TimeUnit.SECONDS));
        }
    }

    @Test
    void preEncoderEncodesMultipleLargeAtlasesInParallelWithinBudget() throws Exception {
        final InMemoryClassLoader loader = newPreEncoderStubLoader();
        final int atlasCount = ImageSavePreEncoder.MAX_LARGE_ATLAS_CONCURRENCY;
        final CountDownLatch allEntered = new CountDownLatch(atlasCount);
        final AtomicInteger active = new AtomicInteger();
        final AtomicInteger maxConcurrent = new AtomicInteger();

        final List<Object> resources = new ArrayList<>(atlasCount);
        final List<byte[]> expectedPayloads = new ArrayList<>(atlasCount);
        for (int i = 0; i < atlasCount; i++) {
            final byte[] payload = new byte[] {(byte) (0x40 + i), (byte) (0x50 + i), (byte) (0x60 + i)};
            expectedPayloads.add(payload);
            // 4096x4096 TYPE_BYTE_BINARY has 16,777,216 pixels (>= LARGE_ATLAS_PIXEL_THRESHOLD) with ~2 MiB heap.
            final BufferedImage atlas = new BufferedImage(4096, 4096, BufferedImage.TYPE_BYTE_BINARY);
            resources.add(newSyntheticImageResource(loader, atlas, () -> {
                final int concurrent = active.incrementAndGet();
                maxConcurrent.accumulateAndGet(concurrent, Math::max);
                try {
                    allEntered.countDown();
                    assertTrue(
                            allEntered.await(10, TimeUnit.SECONDS),
                            "Expected all " + atlasCount + " large atlases to encode concurrently within budget");
                    return payload;
                } catch (final InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    return null;
                } finally {
                    active.decrementAndGet();
                }
            }));
        }

        final Object modelSource = newSyntheticModelSource(loader, resources);
        final ThreadPoolExecutor testPool =
                RuntimeThreads.fixedLane(atlasCount, 16, RuntimeThreads.daemonThreads("test-preencode-atlas-par"));
        try {
            final long ampleHeapBytes = 1024L * 1024L * 1024L;
            ImageSavePreEncoder.preEncodeBeforeSerialize(modelSource, testPool, () -> ampleHeapBytes);
            assertEquals(
                    atlasCount,
                    maxConcurrent.get(),
                    "Large atlases must run concurrently up to MAX_LARGE_ATLAS_CONCURRENCY when heap budget permits");
            assertEquals(0L, ImageSavePreEncoder.currentInFlightPixels(), "inFlightPixels must return to zero");

            final Method getImageFileBuf = loader.loadClass("com.live2d.graphics.CImageResource")
                    .getMethod("access$getImageFileBuf$p", loader.loadClass("com.live2d.graphics.CImageResource"));
            for (int i = 0; i < atlasCount; i++) {
                assertArrayEquals(
                        expectedPayloads.get(i),
                        (byte[]) getImageFileBuf.invoke(null, resources.get(i)),
                        "Large atlas " + i + " must be written back in order");
            }
        } finally {
            testPool.shutdownNow();
            assertTrue(testPool.awaitTermination(10, TimeUnit.SECONDS));
        }
    }

    @Test
    void preEncoderThrottlesLargeAtlasConcurrencyUnderTightHeapAndReleasesOnFailure() throws Exception {
        final InMemoryClassLoader loader = newPreEncoderStubLoader();
        final long tightHeapBytes = 192L * 1024L * 1024L;
        assertTrue(
                ImageSavePreEncoder.effectiveLargeAtlasPixelBudget(tightHeapBytes)
                        < ImageSavePreEncoder.LARGE_ATLAS_PIXEL_THRESHOLD,
                "Tight heap budget must fall below a single 4K atlas to force concurrency=1");

        final AtomicInteger active = new AtomicInteger();
        final AtomicInteger maxConcurrent = new AtomicInteger();
        final List<Object> tightResources = new ArrayList<>();
        for (int i = 0; i < 4; i++) {
            final byte[] payload = new byte[] {(byte) (i + 1)};
            final BufferedImage atlas = new BufferedImage(4096, 4096, BufferedImage.TYPE_BYTE_BINARY);
            tightResources.add(newSyntheticImageResource(loader, atlas, () -> {
                final int concurrent = active.incrementAndGet();
                maxConcurrent.accumulateAndGet(concurrent, Math::max);
                try {
                    long checksum = 0L;
                    for (int k = 0; k < 200_000; k++) {
                        checksum += (k ^ concurrent);
                    }
                    if (checksum == Long.MIN_VALUE) {
                        return null;
                    }
                    return payload;
                } finally {
                    active.decrementAndGet();
                }
            }));
        }

        final ThreadPoolExecutor testPool =
                RuntimeThreads.fixedLane(3, 16, RuntimeThreads.daemonThreads("test-preencode-atlas-tight"));
        try {
            ImageSavePreEncoder.preEncodeBeforeSerialize(
                    newSyntheticModelSource(loader, tightResources), testPool, () -> tightHeapBytes);
            assertEquals(1, maxConcurrent.get(), "Tight heap must contract large-atlas concurrency to 1");
            assertEquals(0L, ImageSavePreEncoder.currentInFlightPixels(), "inFlightPixels must return to zero");

            // Verify fatal error in a large-atlas task cancels siblings and releases budget cleanly.
            final CountDownLatch secondStarted = new CountDownLatch(1);
            final CountDownLatch releaseSecond = new CountDownLatch(1);
            final AtomicBoolean secondInterrupted = new AtomicBoolean();
            final List<Object> fatalResources = new ArrayList<>();
            fatalResources.add(newSyntheticImageResource(
                    loader, new BufferedImage(4096, 4096, BufferedImage.TYPE_BYTE_BINARY), () -> {
                        try {
                            assertTrue(secondStarted.await(10, TimeUnit.SECONDS));
                        } catch (final InterruptedException interrupted) {
                            Thread.currentThread().interrupt();
                        }
                        throw new OutOfMemoryError("simulated large-atlas fatal error");
                    }));
            fatalResources.add(newSyntheticImageResource(
                    loader, new BufferedImage(4096, 4096, BufferedImage.TYPE_BYTE_BINARY), () -> {
                        secondStarted.countDown();
                        try {
                            releaseSecond.await(10, TimeUnit.SECONDS);
                        } catch (final InterruptedException interrupted) {
                            secondInterrupted.set(true);
                            Thread.currentThread().interrupt();
                        }
                        return null;
                    }));

            final long ampleHeapBytes = 1024L * 1024L * 1024L;
            final OutOfMemoryError fatal = assertThrows(
                    OutOfMemoryError.class,
                    () -> ImageSavePreEncoder.preEncodeBeforeSerialize(
                            newSyntheticModelSource(loader, fatalResources), testPool, () -> ampleHeapBytes));
            assertEquals("simulated large-atlas fatal error", fatal.getMessage());

            testPool.shutdown();
            assertTrue(testPool.awaitTermination(10, TimeUnit.SECONDS));
            assertTrue(secondInterrupted.get(), "Sibling large-atlas task must be interrupted on fatal error");
            assertEquals(
                    0L,
                    ImageSavePreEncoder.currentInFlightPixels(),
                    "inFlightPixels must return to zero after large-atlas fatal error");
            releaseSecond.countDown();

            // Verify subsequent save with ample heap can still run 2 large atlases concurrently (no leaked permits).
            final CountDownLatch recoveredBoth = new CountDownLatch(2);
            final List<Object> recoveryResources = new ArrayList<>();
            for (int i = 0; i < 2; i++) {
                final byte[] payload = new byte[] {(byte) (0x70 + i)};
                recoveryResources.add(newSyntheticImageResource(
                        loader, new BufferedImage(4096, 4096, BufferedImage.TYPE_BYTE_BINARY), () -> {
                            recoveredBoth.countDown();
                            try {
                                assertTrue(recoveredBoth.await(10, TimeUnit.SECONDS));
                            } catch (final InterruptedException interrupted) {
                                Thread.currentThread().interrupt();
                                return null;
                            }
                            return payload;
                        }));
            }
            final ThreadPoolExecutor recoveryPool =
                    RuntimeThreads.fixedLane(2, 16, RuntimeThreads.daemonThreads("test-preencode-atlas-recover"));
            try {
                ImageSavePreEncoder.preEncodeBeforeSerialize(
                        newSyntheticModelSource(loader, recoveryResources), recoveryPool, () -> ampleHeapBytes);
                assertEquals(0L, ImageSavePreEncoder.currentInFlightPixels());
            } finally {
                recoveryPool.shutdownNow();
                assertTrue(recoveryPool.awaitTermination(10, TimeUnit.SECONDS));
            }
        } finally {
            testPool.shutdownNow();
            assertTrue(testPool.awaitTermination(10, TimeUnit.SECONDS));
        }
    }

    @Test
    void bufferedRandomAccessWriterWordXorMatchesScalarReferenceAcrossOffsetsLengthsKeysAndBufferBoundaries(
            @TempDir final Path tempDir) throws IOException {
        final byte[] source = new byte[524_320];
        new Random(0x64B17A0AL).nextBytes(source);
        final byte[] snapshot = source.clone();

        final int[] offsets = {0, 1, 3, 7, 8, 9, 15};
        final int[] lengths = {
            0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 15, 16, 17, 31, 32, 33, 63, 64, 65, 262_143, 262_144, 262_145, 524_295
        };
        final int[] keys = {0, 1, 0x5A, 0x7F, 0x80, 0xFF, -1, 0x80123456, 0xFFFFFF00};

        for (final int key : keys) {
            final Path actualPath = tempDir.resolve("xor-actual-" + Integer.toUnsignedString(key) + ".bin");
            final ByteArrayOutputStream expectedOut = new ByteArrayOutputStream();
            try (RandomAccessFile raf = new RandomAccessFile(actualPath.toFile(), "rw")) {
                final BufferedRandomAccessWriter writer = new BufferedRandomAccessWriter(raf);
                int prefixLen = 1;
                for (final int off : offsets) {
                    // Misalign internal bufferPos before each batch so 8-byte writes cross buffer boundaries unaligned.
                    for (int p = 0; p < prefixLen; p++) {
                        final byte b = (byte) (0xA0 + p);
                        writer.writeByte(b, key);
                        expectedOut.write((byte) (b ^ key));
                    }
                    prefixLen = (prefixLen % 7) + 1;

                    for (final int len : lengths) {
                        if (off + len > source.length) {
                            continue;
                        }
                        writer.writeBytes(source, off, len, key, false);
                        for (int i = 0; i < len; i++) {
                            expectedOut.write((byte) (source[off + i] ^ key));
                        }
                    }
                }
                writer.close();
            }
            assertArrayEquals(snapshot, source, "Source array must remain immutable for key=" + key);
            assertArrayEquals(
                    expectedOut.toByteArray(),
                    Files.readAllBytes(actualPath),
                    "64-bit VarHandle XOR output must match scalar reference byte-for-byte for key=" + key);
        }
    }

    @Test
    void preEncoderReadsCachedFilteredImageWithoutTriggeringLazyGetFilteredImage() throws Exception {
        final InMemoryClassLoader loader = newPreEncoderStubLoader(true);
        final Random rng = new Random(0xF117E201L);
        final int width = 128;
        final int height = 96;

        final BufferedImage atlasImg = newRandomArgbImage(width, height, rng);
        final BufferedImage cachedImgA = newRandomArgbImage(width, height, rng);
        final BufferedImage cachedImgB = newRandomArgbImage(width, height, rng);
        final BufferedImage lazyImgA = newRandomArgbImage(width, height, rng);
        final BufferedImage lazyImgB = newRandomArgbImage(width, height, rng);

        final byte[] expectedAtlasPng = ImageSaveFastPngSupport.encodePngSequentialIfSupported(atlasImg);
        final byte[] expectedCachedAPng = ImageSaveFastPngSupport.encodePngSequentialIfSupported(cachedImgA);
        final byte[] expectedCachedBPng = ImageSaveFastPngSupport.encodePngSequentialIfSupported(cachedImgB);
        assertNotNull(expectedAtlasPng);
        assertNotNull(expectedCachedAPng);
        assertNotNull(expectedCachedBPng);

        final Object atlasResource = newSyntheticImageResource(loader, atlasImg, () -> {
            throw new AssertionError("Supported ARGB atlas should not fall back to getPngBytes");
        });
        final Object cachedResA = newSyntheticImageResource(loader, cachedImgA, () -> {
            throw new AssertionError("Supported cached filtered image A should not fall back to getPngBytes");
        });
        final Object cachedResB = newSyntheticImageResource(loader, cachedImgB, () -> {
            throw new AssertionError("Supported cached filtered image B should not fall back to getPngBytes");
        });
        final Object lazyResA = newSyntheticImageResource(loader, lazyImgA, () -> {
            throw new AssertionError("Un-evaluated model image A must never be encoded");
        });
        final Object lazyResB = newSyntheticImageResource(loader, lazyImgB, () -> {
            throw new AssertionError("Un-evaluated model image B must never be encoded");
        });

        final Object unevaluatedModelImageA = newSyntheticModelImage(loader, null, lazyResA);
        final Object cachedModelImageA = newSyntheticModelImage(loader, cachedResA, lazyResA);
        final Object unevaluatedModelImageB = newSyntheticModelImage(loader, null, lazyResB);
        final Object cachedModelImageB = newSyntheticModelImage(loader, cachedResB, lazyResB);

        final List<Object> modelImages =
                List.of(unevaluatedModelImageA, cachedModelImageA, unevaluatedModelImageB, cachedModelImageB);
        final Object modelSource = newSyntheticModelSource(loader, List.of(atlasResource), modelImages);

        final ThreadPoolExecutor testPool =
                RuntimeThreads.fixedLane(2, 16, RuntimeThreads.daemonThreads("test-preencode-raw-filter"));
        try {
            ImageSavePreEncoder.preEncodeBeforeSerialize(modelSource, testPool);
            assertEquals(0L, ImageSavePreEncoder.currentInFlightPixels(), "inFlightPixels must return to zero");

            final Class<?> modelImageClass =
                    loader.loadClass("com.live2d.cubism.doc.model.texture.modelImage.CModelImage");
            final Field lazyFilterCalls = modelImageClass.getField("lazyFilterCalls");
            for (final Object modelImage : modelImages) {
                assertEquals(
                        0,
                        lazyFilterCalls.getInt(modelImage),
                        "Pre-encoder must never invoke lazy CModelImage.getFilteredImage()");
            }

            final Class<?> resourceClass = loader.loadClass("com.live2d.graphics.CImageResource");
            final Method getImageFileBuf = resourceClass.getMethod("access$getImageFileBuf$p", resourceClass);

            assertNull(
                    getImageFileBuf.invoke(null, lazyResA),
                    "Un-evaluated lazy filtered image A must not be pre-encoded");
            assertNull(
                    getImageFileBuf.invoke(null, lazyResB),
                    "Un-evaluated lazy filtered image B must not be pre-encoded");

            final byte[] actualAtlasPng = (byte[]) getImageFileBuf.invoke(null, atlasResource);
            final byte[] actualCachedAPng = (byte[]) getImageFileBuf.invoke(null, cachedResA);
            final byte[] actualCachedBPng = (byte[]) getImageFileBuf.invoke(null, cachedResB);
            assertArrayEquals(expectedAtlasPng, actualAtlasPng, "Atlas PNG bytes must match fast PNG encoder");
            assertArrayEquals(
                    expectedCachedAPng, actualCachedAPng, "Cached filtered image A PNG bytes must match parity");
            assertArrayEquals(
                    expectedCachedBPng, actualCachedBPng, "Cached filtered image B PNG bytes must match parity");

            assertDecodedPixelsMatch(atlasImg, actualAtlasPng);
            assertDecodedPixelsMatch(cachedImgA, actualCachedAPng);
            assertDecodedPixelsMatch(cachedImgB, actualCachedBPng);
        } finally {
            testPool.shutdownNow();
            assertTrue(testPool.awaitTermination(10, TimeUnit.SECONDS));
        }
    }

    @Test
    void preEncoderSkipsModelImagesWithoutFallbackWhenRawFilteredFieldUnavailable() throws Exception {
        final InMemoryClassLoader loader = newPreEncoderStubLoader(false);
        final Random rng = new Random(0xF117E202L);
        final BufferedImage atlasA = newRandomArgbImage(64, 64, rng);
        final BufferedImage atlasB = newRandomArgbImage(64, 64, rng);
        final BufferedImage lazyImg = newRandomArgbImage(64, 64, rng);

        final byte[] expectedAtlasAPng = ImageSaveFastPngSupport.encodePngSequentialIfSupported(atlasA);
        final byte[] expectedAtlasBPng = ImageSaveFastPngSupport.encodePngSequentialIfSupported(atlasB);

        final Object atlasResA = newSyntheticImageResource(loader, atlasA, () -> {
            throw new AssertionError("Supported ARGB atlas A should not fall back to getPngBytes");
        });
        final Object atlasResB = newSyntheticImageResource(loader, atlasB, () -> {
            throw new AssertionError("Supported ARGB atlas B should not fall back to getPngBytes");
        });
        final Object lazyRes = newSyntheticImageResource(loader, lazyImg, () -> {
            throw new AssertionError("Lazy model image must not be encoded when raw field is unavailable");
        });

        final Object modelImage = newSyntheticModelImage(loader, null, lazyRes);
        final Object modelSource = newSyntheticModelSource(loader, List.of(atlasResA, atlasResB), List.of(modelImage));

        final ThreadPoolExecutor testPool =
                RuntimeThreads.fixedLane(2, 16, RuntimeThreads.daemonThreads("test-preencode-missing-field"));
        try {
            ImageSavePreEncoder.preEncodeBeforeSerialize(modelSource, testPool);
            assertEquals(0L, ImageSavePreEncoder.currentInFlightPixels(), "inFlightPixels must return to zero");

            final Class<?> modelImageClass =
                    loader.loadClass("com.live2d.cubism.doc.model.texture.modelImage.CModelImage");
            assertEquals(
                    0,
                    modelImageClass.getField("lazyFilterCalls").getInt(modelImage),
                    "Missing _filteredImage field must skip model images without falling back to getFilteredImage()");

            final Class<?> resourceClass = loader.loadClass("com.live2d.graphics.CImageResource");
            final Method getImageFileBuf = resourceClass.getMethod("access$getImageFileBuf$p", resourceClass);
            assertNull(getImageFileBuf.invoke(null, lazyRes), "Skipped model image resource must remain unencoded");
            assertArrayEquals(expectedAtlasAPng, (byte[]) getImageFileBuf.invoke(null, atlasResA));
            assertArrayEquals(expectedAtlasBPng, (byte[]) getImageFileBuf.invoke(null, atlasResB));
        } finally {
            testPool.shutdownNow();
            assertTrue(testPool.awaitTermination(10, TimeUnit.SECONDS));
        }
    }

    @Test
    void preEncoderSubmitsLargeAtlasesBeforeRegularCandidatesWithByteParity() throws Exception {
        final InMemoryClassLoader loader = newPreEncoderStubLoader(true);
        final Random rng = new Random(0xA71A5F12L);
        final AtomicBoolean recordEnabled = new AtomicBoolean(false);
        final List<String> executionOrder = new CopyOnWriteArrayList<>();

        final BufferedImage reg0 =
                newRecordingRandomArgbImage(128, 128, rng, "regular-0", recordEnabled, executionOrder);
        final BufferedImage reg1 =
                newRecordingRandomArgbImage(128, 128, rng, "regular-1", recordEnabled, executionOrder);
        final BufferedImage large0 =
                newRecordingRandomArgbImage(4096, 4096, rng, "large-0", recordEnabled, executionOrder);
        final BufferedImage reg2 =
                newRecordingRandomArgbImage(128, 128, rng, "regular-2", recordEnabled, executionOrder);
        final BufferedImage large1 =
                newRecordingRandomArgbImage(4096, 4096, rng, "large-1", recordEnabled, executionOrder);

        final byte[] expectedReg0 = ImageSaveFastPngSupport.encodePngSequentialIfSupported(reg0);
        final byte[] expectedReg1 = ImageSaveFastPngSupport.encodePngSequentialIfSupported(reg1);
        final byte[] expectedLarge0 = ImageSaveFastPngSupport.encodePngInterruptibleIfSupported(large0);
        final byte[] expectedReg2 = ImageSaveFastPngSupport.encodePngSequentialIfSupported(reg2);
        final byte[] expectedLarge1 = ImageSaveFastPngSupport.encodePngInterruptibleIfSupported(large1);

        // Interleave regular candidates ahead of large atlases in collection order.
        final List<Object> resources = List.of(
                newSyntheticImageResource(loader, reg0, () -> {
                    throw new AssertionError("reg0 should use fast PNG encoder");
                }),
                newSyntheticImageResource(loader, reg1, () -> {
                    throw new AssertionError("reg1 should use fast PNG encoder");
                }),
                newSyntheticImageResource(loader, large0, () -> {
                    throw new AssertionError("large0 should use fast PNG encoder");
                }),
                newSyntheticImageResource(loader, reg2, () -> {
                    throw new AssertionError("reg2 should use fast PNG encoder");
                }),
                newSyntheticImageResource(loader, large1, () -> {
                    throw new AssertionError("large1 should use fast PNG encoder");
                }));

        final Object modelSource = newSyntheticModelSource(loader, resources);
        // Single-threaded FIFO pool ensures execution order deterministically matches submission order.
        final ThreadPoolExecutor fifoPool =
                RuntimeThreads.fixedLane(1, 16, RuntimeThreads.daemonThreads("test-preencode-atlas-first"));
        try {
            recordEnabled.set(true);
            final long ampleHeapBytes = 1024L * 1024L * 1024L;
            ImageSavePreEncoder.preEncodeBeforeSerialize(modelSource, fifoPool, () -> ampleHeapBytes);
            assertEquals(0L, ImageSavePreEncoder.currentInFlightPixels(), "inFlightPixels must return to zero");
            assertEquals(
                    List.of("large-0", "large-1", "regular-0", "regular-1", "regular-2"),
                    executionOrder,
                    "Large atlases must be submitted to the shared pool before regular candidates");

            final Class<?> resourceClass = loader.loadClass("com.live2d.graphics.CImageResource");
            final Method getImageFileBuf = resourceClass.getMethod("access$getImageFileBuf$p", resourceClass);
            assertArrayEquals(expectedReg0, (byte[]) getImageFileBuf.invoke(null, resources.get(0)));
            assertArrayEquals(expectedReg1, (byte[]) getImageFileBuf.invoke(null, resources.get(1)));
            assertArrayEquals(expectedLarge0, (byte[]) getImageFileBuf.invoke(null, resources.get(2)));
            assertArrayEquals(expectedReg2, (byte[]) getImageFileBuf.invoke(null, resources.get(3)));
            assertArrayEquals(expectedLarge1, (byte[]) getImageFileBuf.invoke(null, resources.get(4)));
        } finally {
            fifoPool.shutdownNow();
            assertTrue(fifoPool.awaitTermination(10, TimeUnit.SECONDS));
        }
    }

    private static BufferedImage newRandomArgbImage(final int width, final int height, final Random rng) {
        final BufferedImage img = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        fillRandomArgb(img, rng);
        return img;
    }

    private static BufferedImage newRecordingRandomArgbImage(
            final int width,
            final int height,
            final Random rng,
            final String tag,
            final AtomicBoolean recordEnabled,
            final List<String> executionOrder) {
        final AtomicBoolean recorded = new AtomicBoolean();
        final BufferedImage img = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB) {
            @Override
            public WritableRaster getRaster() {
                if (recordEnabled.get() && recorded.compareAndSet(false, true)) {
                    executionOrder.add(tag);
                }
                return super.getRaster();
            }
        };
        fillRandomArgb(img, rng);
        return img;
    }

    private static void fillRandomArgb(final BufferedImage img, final Random rng) {
        final int width = img.getWidth();
        final int height = img.getHeight();
        final int[] data = ((DataBufferInt) img.getRaster().getDataBuffer()).getData();
        for (int y = 0; y < height; y++) {
            final int rowBase = y * width;
            final int rowColor = ((0x80 + (y & 0x7F)) << 24) | (rng.nextInt() & 0x00FFFFFF);
            for (int x = 0; x < width; x++) {
                data[rowBase + x] = rowColor ^ ((x & 0xFF) << 8) ^ ((x + y) & 0xFF);
            }
        }
    }

    private static void assertDecodedPixelsMatch(final BufferedImage expected, final byte[] pngBytes)
            throws IOException {
        assertNotNull(pngBytes, "Pre-encoded PNG bytes must be populated");
        final BufferedImage decoded = ImageIO.read(new ByteArrayInputStream(pngBytes));
        assertNotNull(decoded, "Encoded PNG bytes must decode via ImageIO");
        final int w = expected.getWidth();
        final int h = expected.getHeight();
        assertArrayEquals(
                expected.getRGB(0, 0, w, h, null, 0, w),
                decoded.getRGB(0, 0, w, h, null, 0, w),
                "Decoded pixels must match source image");
    }

    private static long readFastPngStripLaneTaskCount() {
        try {
            final Field stripLaneField = FastPngEncoder.class.getDeclaredField("STRIP_LANE");
            stripLaneField.setAccessible(true);
            return ((ThreadPoolExecutor) stripLaneField.get(null)).getTaskCount();
        } catch (final ReflectiveOperationException failure) {
            throw new AssertionError("Failed to inspect FastPngEncoder.STRIP_LANE", failure);
        }
    }

    private static InMemoryClassLoader newPreEncoderStubLoader() {
        return newPreEncoderStubLoader(true);
    }

    private static InMemoryClassLoader newPreEncoderStubLoader(final boolean includeRawFilteredField) {
        final Map<String, byte[]> stubs = new HashMap<>();
        stubs.put("com/live2d/type/CArrayList", emptyStubClass("com/live2d/type/CArrayList"));
        stubs.put(
                "com/live2d/cubism/doc/model/texture/TextureImageGroup",
                emptyStubClass("com/live2d/cubism/doc/model/texture/TextureImageGroup"));
        stubs.put(
                "com/live2d/cubism/doc/model/texture/CTextureImage",
                emptyStubClass("com/live2d/cubism/doc/model/texture/CTextureImage"));
        stubs.put(
                "com/live2d/cubism/doc/model/texture/LayeredImageWrapper",
                emptyStubClass("com/live2d/cubism/doc/model/texture/LayeredImageWrapper"));
        stubs.put(
                "com/live2d/cubism/doc/resources/CLayeredImage",
                emptyStubClass("com/live2d/cubism/doc/resources/CLayeredImage"));
        stubs.put(
                "com/live2d/cubism/doc/resources/LayerSet", emptyStubClass("com/live2d/cubism/doc/resources/LayerSet"));
        stubs.put("com/live2d/cubism/doc/resources/CLayer", emptyStubClass("com/live2d/cubism/doc/resources/CLayer"));
        stubs.put("com/live2d/graphics/CWritableImage", syntheticWritableImageBytes());
        stubs.put("com/live2d/graphics/CImageResource", syntheticImageResourceBytes());
        stubs.put("com/live2d/cubism/doc/model/texture/textureAtlas/CTextureAtlas", syntheticTextureAtlasBytes());
        stubs.put(
                "com/live2d/cubism/doc/model/texture/modelImage/CModelImage",
                syntheticModelImageBytes(includeRawFilteredField));
        stubs.put("com/live2d/cubism/doc/model/texture/CTextureManager", syntheticTextureManagerBytes());
        stubs.put("com/live2d/cubism/doc/model/CModelSource", syntheticModelSourceBytes());
        return new InMemoryClassLoader(SaveOptimizationParityTest.class.getClassLoader(), stubs, true);
    }

    private static Object newSyntheticModelImage(
            final InMemoryClassLoader loader, final Object cachedFilteredResource, final Object lazyResource)
            throws Exception {
        final Class<?> resourceClass = loader.loadClass("com.live2d.graphics.CImageResource");
        final Class<?> modelImageClass = loader.loadClass("com.live2d.cubism.doc.model.texture.modelImage.CModelImage");
        return modelImageClass
                .getConstructor(resourceClass, resourceClass)
                .newInstance(cachedFilteredResource, lazyResource);
    }

    private static Object newSyntheticImageResource(
            final InMemoryClassLoader loader, final BufferedImage image, final Supplier<byte[]> pngBytesSupplier)
            throws Exception {
        final Class<?> writableClass = loader.loadClass("com.live2d.graphics.CWritableImage");
        final Object writable = writableClass
                .getConstructor(BufferedImage.class, Supplier.class)
                .newInstance(image, pngBytesSupplier);
        final Class<?> resourceClass = loader.loadClass("com.live2d.graphics.CImageResource");
        return resourceClass.getConstructor(writableClass).newInstance(writable);
    }

    private static Object newSyntheticModelSource(final InMemoryClassLoader loader, final List<Object> resources)
            throws Exception {
        return newSyntheticModelSource(loader, resources, List.of());
    }

    private static Object newSyntheticModelSource(
            final InMemoryClassLoader loader, final List<Object> atlasResources, final List<Object> modelImages)
            throws Exception {
        final Class<?> resourceClass = loader.loadClass("com.live2d.graphics.CImageResource");
        final Class<?> atlasClass = loader.loadClass("com.live2d.cubism.doc.model.texture.textureAtlas.CTextureAtlas");
        final List<Object> atlases = new ArrayList<>(atlasResources.size());
        for (final Object resource : atlasResources) {
            atlases.add(atlasClass.getConstructor(resourceClass).newInstance(resource));
        }
        final Class<?> managerClass = loader.loadClass("com.live2d.cubism.doc.model.texture.CTextureManager");
        final Object manager =
                managerClass.getConstructor(List.class, List.class).newInstance(atlases, modelImages);
        final Class<?> modelSourceClass = loader.loadClass("com.live2d.cubism.doc.model.CModelSource");
        return modelSourceClass.getConstructor(managerClass).newInstance(manager);
    }

    private static byte[] syntheticWritableImageBytes() {
        final String owner = "com/live2d/graphics/CWritableImage";
        final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, owner, null, "java/lang/Object", null);
        cw.visitField(Opcodes.ACC_PRIVATE | Opcodes.ACC_FINAL, "image", "Ljava/awt/image/BufferedImage;", null, null)
                .visitEnd();
        cw.visitField(
                        Opcodes.ACC_PRIVATE | Opcodes.ACC_FINAL,
                        "pngSupplier",
                        "Ljava/util/function/Supplier;",
                        null,
                        null)
                .visitEnd();

        final MethodVisitor init = cw.visitMethod(
                Opcodes.ACC_PUBLIC,
                "<init>",
                "(Ljava/awt/image/BufferedImage;Ljava/util/function/Supplier;)V",
                null,
                null);
        init.visitCode();
        init.visitVarInsn(Opcodes.ALOAD, 0);
        init.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        init.visitVarInsn(Opcodes.ALOAD, 0);
        init.visitVarInsn(Opcodes.ALOAD, 1);
        init.visitFieldInsn(Opcodes.PUTFIELD, owner, "image", "Ljava/awt/image/BufferedImage;");
        init.visitVarInsn(Opcodes.ALOAD, 0);
        init.visitVarInsn(Opcodes.ALOAD, 2);
        init.visitFieldInsn(Opcodes.PUTFIELD, owner, "pngSupplier", "Ljava/util/function/Supplier;");
        init.visitInsn(Opcodes.RETURN);
        init.visitMaxs(0, 0);
        init.visitEnd();

        final MethodVisitor getImage =
                cw.visitMethod(Opcodes.ACC_PUBLIC, "getJBufferedImage", "()Ljava/awt/image/BufferedImage;", null, null);
        getImage.visitCode();
        getImage.visitVarInsn(Opcodes.ALOAD, 0);
        getImage.visitFieldInsn(Opcodes.GETFIELD, owner, "image", "Ljava/awt/image/BufferedImage;");
        getImage.visitInsn(Opcodes.ARETURN);
        getImage.visitMaxs(0, 0);
        getImage.visitEnd();

        final MethodVisitor getPngBytes = cw.visitMethod(Opcodes.ACC_PUBLIC, "getPngBytes", "()[B", null, null);
        getPngBytes.visitCode();
        getPngBytes.visitVarInsn(Opcodes.ALOAD, 0);
        getPngBytes.visitFieldInsn(Opcodes.GETFIELD, owner, "pngSupplier", "Ljava/util/function/Supplier;");
        getPngBytes.visitMethodInsn(
                Opcodes.INVOKEINTERFACE, "java/util/function/Supplier", "get", "()Ljava/lang/Object;", true);
        getPngBytes.visitTypeInsn(Opcodes.CHECKCAST, "[B");
        getPngBytes.visitInsn(Opcodes.ARETURN);
        getPngBytes.visitMaxs(0, 0);
        getPngBytes.visitEnd();

        cw.visitEnd();
        return cw.toByteArray();
    }

    private static byte[] syntheticImageResourceBytes() {
        final String owner = "com/live2d/graphics/CImageResource";
        final String writableDesc = "Lcom/live2d/graphics/CWritableImage;";
        final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, owner, null, "java/lang/Object", null);
        cw.visitField(Opcodes.ACC_PRIVATE | Opcodes.ACC_FINAL, "writable", writableDesc, null, null)
                .visitEnd();
        cw.visitField(Opcodes.ACC_PRIVATE, "imageFileBuf", "[B", null, null).visitEnd();

        final MethodVisitor init = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "(" + writableDesc + ")V", null, null);
        init.visitCode();
        init.visitVarInsn(Opcodes.ALOAD, 0);
        init.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        init.visitVarInsn(Opcodes.ALOAD, 0);
        init.visitVarInsn(Opcodes.ALOAD, 1);
        init.visitFieldInsn(Opcodes.PUTFIELD, owner, "writable", writableDesc);
        init.visitInsn(Opcodes.RETURN);
        init.visitMaxs(0, 0);
        init.visitEnd();

        final MethodVisitor isDisposed = cw.visitMethod(Opcodes.ACC_PUBLIC, "isDisposed", "()Z", null, null);
        isDisposed.visitCode();
        isDisposed.visitInsn(Opcodes.ICONST_0);
        isDisposed.visitInsn(Opcodes.IRETURN);
        isDisposed.visitMaxs(0, 0);
        isDisposed.visitEnd();

        final MethodVisitor getImage =
                cw.visitMethod(Opcodes.ACC_PUBLIC, "getImageOrNullIfDisposed", "()" + writableDesc, null, null);
        getImage.visitCode();
        getImage.visitVarInsn(Opcodes.ALOAD, 0);
        getImage.visitFieldInsn(Opcodes.GETFIELD, owner, "writable", writableDesc);
        getImage.visitInsn(Opcodes.ARETURN);
        getImage.visitMaxs(0, 0);
        getImage.visitEnd();

        final MethodVisitor getBuf = cw.visitMethod(
                Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "access$getImageFileBuf$p", "(L" + owner + ";)[B", null, null);
        getBuf.visitCode();
        getBuf.visitVarInsn(Opcodes.ALOAD, 0);
        getBuf.visitFieldInsn(Opcodes.GETFIELD, owner, "imageFileBuf", "[B");
        getBuf.visitInsn(Opcodes.ARETURN);
        getBuf.visitMaxs(0, 0);
        getBuf.visitEnd();

        final MethodVisitor setBuf = cw.visitMethod(
                Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC,
                "access$setImageFileBuf$p",
                "(L" + owner + ";[B)V",
                null,
                null);
        setBuf.visitCode();
        setBuf.visitVarInsn(Opcodes.ALOAD, 0);
        setBuf.visitVarInsn(Opcodes.ALOAD, 1);
        setBuf.visitFieldInsn(Opcodes.PUTFIELD, owner, "imageFileBuf", "[B");
        setBuf.visitInsn(Opcodes.RETURN);
        setBuf.visitMaxs(0, 0);
        setBuf.visitEnd();

        cw.visitEnd();
        return cw.toByteArray();
    }

    private static byte[] syntheticTextureAtlasBytes() {
        final String owner = "com/live2d/cubism/doc/model/texture/textureAtlas/CTextureAtlas";
        final String resDesc = "Lcom/live2d/graphics/CImageResource;";
        final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, owner, null, "java/lang/Object", null);
        cw.visitField(Opcodes.ACC_PRIVATE | Opcodes.ACC_FINAL, "resource", resDesc, null, null)
                .visitEnd();

        final MethodVisitor init = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "(" + resDesc + ")V", null, null);
        init.visitCode();
        init.visitVarInsn(Opcodes.ALOAD, 0);
        init.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        init.visitVarInsn(Opcodes.ALOAD, 0);
        init.visitVarInsn(Opcodes.ALOAD, 1);
        init.visitFieldInsn(Opcodes.PUTFIELD, owner, "resource", resDesc);
        init.visitInsn(Opcodes.RETURN);
        init.visitMaxs(0, 0);
        init.visitEnd();

        final MethodVisitor getter =
                cw.visitMethod(Opcodes.ACC_PUBLIC, "getCachedAtlasImage", "()" + resDesc, null, null);
        getter.visitCode();
        getter.visitVarInsn(Opcodes.ALOAD, 0);
        getter.visitFieldInsn(Opcodes.GETFIELD, owner, "resource", resDesc);
        getter.visitInsn(Opcodes.ARETURN);
        getter.visitMaxs(0, 0);
        getter.visitEnd();

        cw.visitEnd();
        return cw.toByteArray();
    }

    private static byte[] syntheticModelImageBytes(final boolean includeRawFilteredField) {
        final String owner = "com/live2d/cubism/doc/model/texture/modelImage/CModelImage";
        final String resDesc = "Lcom/live2d/graphics/CImageResource;";
        final String rawFilteredFieldName = ReviewedResourceTable.hostSymbol("modelImage.filteredImageField");
        final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, owner, null, "java/lang/Object", null);
        if (includeRawFilteredField) {
            cw.visitField(Opcodes.ACC_PRIVATE, rawFilteredFieldName, resDesc, null, null)
                    .visitEnd();
        }
        cw.visitField(Opcodes.ACC_PRIVATE | Opcodes.ACC_FINAL, "lazyResource", resDesc, null, null)
                .visitEnd();
        cw.visitField(Opcodes.ACC_PUBLIC, "lazyFilterCalls", "I", null, null).visitEnd();

        final MethodVisitor init = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
        init.visitCode();
        init.visitVarInsn(Opcodes.ALOAD, 0);
        init.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        init.visitVarInsn(Opcodes.ALOAD, 0);
        init.visitInsn(Opcodes.ACONST_NULL);
        init.visitFieldInsn(Opcodes.PUTFIELD, owner, "lazyResource", resDesc);
        init.visitInsn(Opcodes.RETURN);
        init.visitMaxs(0, 0);
        init.visitEnd();

        final MethodVisitor initWithResources =
                cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "(" + resDesc + resDesc + ")V", null, null);
        initWithResources.visitCode();
        initWithResources.visitVarInsn(Opcodes.ALOAD, 0);
        initWithResources.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        if (includeRawFilteredField) {
            initWithResources.visitVarInsn(Opcodes.ALOAD, 0);
            initWithResources.visitVarInsn(Opcodes.ALOAD, 1);
            initWithResources.visitFieldInsn(Opcodes.PUTFIELD, owner, rawFilteredFieldName, resDesc);
        }
        initWithResources.visitVarInsn(Opcodes.ALOAD, 0);
        initWithResources.visitVarInsn(Opcodes.ALOAD, 2);
        initWithResources.visitFieldInsn(Opcodes.PUTFIELD, owner, "lazyResource", resDesc);
        initWithResources.visitInsn(Opcodes.RETURN);
        initWithResources.visitMaxs(0, 0);
        initWithResources.visitEnd();

        final MethodVisitor getter = cw.visitMethod(Opcodes.ACC_PUBLIC, "getFilteredImage", "()" + resDesc, null, null);
        getter.visitCode();
        getter.visitVarInsn(Opcodes.ALOAD, 0);
        getter.visitInsn(Opcodes.DUP);
        getter.visitFieldInsn(Opcodes.GETFIELD, owner, "lazyFilterCalls", "I");
        getter.visitInsn(Opcodes.ICONST_1);
        getter.visitInsn(Opcodes.IADD);
        getter.visitFieldInsn(Opcodes.PUTFIELD, owner, "lazyFilterCalls", "I");
        getter.visitVarInsn(Opcodes.ALOAD, 0);
        getter.visitFieldInsn(Opcodes.GETFIELD, owner, "lazyResource", resDesc);
        getter.visitInsn(Opcodes.ARETURN);
        getter.visitMaxs(0, 0);
        getter.visitEnd();

        cw.visitEnd();
        return cw.toByteArray();
    }

    private static byte[] syntheticTextureManagerBytes() {
        final String owner = "com/live2d/cubism/doc/model/texture/CTextureManager";
        final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, owner, null, "java/lang/Object", null);
        cw.visitField(Opcodes.ACC_PRIVATE | Opcodes.ACC_FINAL, "atlases", "Ljava/util/List;", null, null)
                .visitEnd();
        cw.visitField(Opcodes.ACC_PRIVATE | Opcodes.ACC_FINAL, "modelImages", "Ljava/util/List;", null, null)
                .visitEnd();

        final MethodVisitor init =
                cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "(Ljava/util/List;Ljava/util/List;)V", null, null);
        init.visitCode();
        init.visitVarInsn(Opcodes.ALOAD, 0);
        init.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        init.visitVarInsn(Opcodes.ALOAD, 0);
        init.visitVarInsn(Opcodes.ALOAD, 1);
        init.visitFieldInsn(Opcodes.PUTFIELD, owner, "atlases", "Ljava/util/List;");
        init.visitVarInsn(Opcodes.ALOAD, 0);
        init.visitVarInsn(Opcodes.ALOAD, 2);
        init.visitFieldInsn(Opcodes.PUTFIELD, owner, "modelImages", "Ljava/util/List;");
        init.visitInsn(Opcodes.RETURN);
        init.visitMaxs(0, 0);
        init.visitEnd();

        final MethodVisitor getAtlases =
                cw.visitMethod(Opcodes.ACC_PUBLIC, "getTextureAtlases", "()Ljava/util/List;", null, null);
        getAtlases.visitCode();
        getAtlases.visitVarInsn(Opcodes.ALOAD, 0);
        getAtlases.visitFieldInsn(Opcodes.GETFIELD, owner, "atlases", "Ljava/util/List;");
        getAtlases.visitInsn(Opcodes.ARETURN);
        getAtlases.visitMaxs(0, 0);
        getAtlases.visitEnd();

        final MethodVisitor getModelImages =
                cw.visitMethod(Opcodes.ACC_PUBLIC, "getAllModelImages", "()Ljava/util/List;", null, null);
        getModelImages.visitCode();
        getModelImages.visitVarInsn(Opcodes.ALOAD, 0);
        getModelImages.visitFieldInsn(Opcodes.GETFIELD, owner, "modelImages", "Ljava/util/List;");
        getModelImages.visitInsn(Opcodes.ARETURN);
        getModelImages.visitMaxs(0, 0);
        getModelImages.visitEnd();

        cw.visitEnd();
        return cw.toByteArray();
    }

    private static byte[] syntheticModelSourceBytes() {
        final String owner = "com/live2d/cubism/doc/model/CModelSource";
        final String managerDesc = "Lcom/live2d/cubism/doc/model/texture/CTextureManager;";
        final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, owner, null, "java/lang/Object", null);
        cw.visitField(Opcodes.ACC_PRIVATE | Opcodes.ACC_FINAL, "textureManager", managerDesc, null, null)
                .visitEnd();

        final MethodVisitor init = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "(" + managerDesc + ")V", null, null);
        init.visitCode();
        init.visitVarInsn(Opcodes.ALOAD, 0);
        init.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        init.visitVarInsn(Opcodes.ALOAD, 0);
        init.visitVarInsn(Opcodes.ALOAD, 1);
        init.visitFieldInsn(Opcodes.PUTFIELD, owner, "textureManager", managerDesc);
        init.visitInsn(Opcodes.RETURN);
        init.visitMaxs(0, 0);
        init.visitEnd();

        final MethodVisitor getter =
                cw.visitMethod(Opcodes.ACC_PUBLIC, "getTextureManager", "()" + managerDesc, null, null);
        getter.visitCode();
        getter.visitVarInsn(Opcodes.ALOAD, 0);
        getter.visitFieldInsn(Opcodes.GETFIELD, owner, "textureManager", managerDesc);
        getter.visitInsn(Opcodes.ARETURN);
        getter.visitMaxs(0, 0);
        getter.visitEnd();

        cw.visitEnd();
        return cw.toByteArray();
    }

    private static Object readPendingDocumentThreadLocal() {
        try {
            final Field field = StreamingXmlArchiveBridge.class.getDeclaredField("PENDING_DOCUMENT");
            field.setAccessible(true);
            return ((ThreadLocal<?>) field.get(null)).get();
        } catch (final ReflectiveOperationException failure) {
            throw new AssertionError("Failed to inspect PENDING_DOCUMENT", failure);
        }
    }

    private static byte[] syntheticUtImageBytes() {
        final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, UtImagePngPatcher.TARGET, null, "java/lang/Object", null);
        cw.visitField(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "fallbackCalls", "I", null, 0)
                .visitEnd();
        final MethodVisitor mv = cw.visitMethod(
                Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC,
                "saveImage_exe",
                OptimizationPersistenceHostNames.SAVE_IMAGE_EXE_DESC,
                null,
                null);
        mv.visitCode();
        mv.visitFieldInsn(Opcodes.GETSTATIC, UtImagePngPatcher.TARGET, "fallbackCalls", "I");
        mv.visitInsn(Opcodes.ICONST_1);
        mv.visitInsn(Opcodes.IADD);
        mv.visitFieldInsn(Opcodes.PUTSTATIC, UtImagePngPatcher.TARGET, "fallbackCalls", "I");
        mv.visitInsn(Opcodes.ICONST_1);
        mv.visitInsn(Opcodes.IRETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static byte[] syntheticXmlUtilBytes() {
        final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, "com/live2d/util/aL", null, "java/lang/Object", null);
        cw.visitField(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "a", "Lcom/live2d/util/aL;", null, null)
                .visitEnd();

        final MethodVisitor clinit = cw.visitMethod(Opcodes.ACC_STATIC, "<clinit>", "()V", null, null);
        clinit.visitCode();
        clinit.visitTypeInsn(Opcodes.NEW, "com/live2d/util/aL");
        clinit.visitInsn(Opcodes.DUP);
        clinit.visitMethodInsn(Opcodes.INVOKESPECIAL, "com/live2d/util/aL", "<init>", "()V", false);
        clinit.visitFieldInsn(Opcodes.PUTSTATIC, "com/live2d/util/aL", "a", "Lcom/live2d/util/aL;");
        clinit.visitInsn(Opcodes.RETURN);
        clinit.visitMaxs(0, 0);
        clinit.visitEnd();

        final MethodVisitor init = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
        init.visitCode();
        init.visitVarInsn(Opcodes.ALOAD, 0);
        init.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        init.visitInsn(Opcodes.RETURN);
        init.visitMaxs(0, 0);
        init.visitEnd();

        final MethodVisitor xmlToString = cw.visitMethod(
                Opcodes.ACC_PUBLIC,
                OptimizationPersistenceHostNames.XML_STRING_METHOD_NAME,
                "(Lorg/jdom/Document;Ljava/lang/String;Z)Ljava/lang/String;",
                null,
                null);
        xmlToString.visitCode();
        xmlToString.visitLdcInsn("");
        xmlToString.visitInsn(Opcodes.ARETURN);
        xmlToString.visitMaxs(0, 0);
        xmlToString.visitEnd();

        cw.visitEnd();
        return cw.toByteArray();
    }

    private static byte[] syntheticArchiveWriterBytes(final String internalName) {
        final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, internalName, null, "java/lang/Object", null);
        final MethodVisitor init = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
        init.visitCode();
        init.visitVarInsn(Opcodes.ALOAD, 0);
        init.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        init.visitInsn(Opcodes.RETURN);
        init.visitMaxs(0, 0);
        init.visitEnd();

        final MethodVisitor addFileEntry = cw.visitMethod(
                Opcodes.ACC_PUBLIC,
                "addFileEntry",
                "(Ljava/lang/String;Ljava/lang/String;Lcom/live2d/serialize/CompressOption;"
                        + "Lkotlin/jvm/functions/Function2;)Ljava/lang/String;",
                null,
                null);
        addFileEntry.visitCode();
        addFileEntry.visitVarInsn(Opcodes.ALOAD, 1);
        addFileEntry.visitInsn(Opcodes.ARETURN);
        addFileEntry.visitMaxs(0, 0);
        addFileEntry.visitEnd();

        cw.visitEnd();
        return cw.toByteArray();
    }

    private static byte[] syntheticThrowingSerializeExeBytes() {
        final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, StreamingXmlArchivePatcher.TARGET, null, "java/lang/Object", null);

        final MethodVisitor init = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
        init.visitCode();
        init.visitVarInsn(Opcodes.ALOAD, 0);
        init.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        init.visitInsn(Opcodes.RETURN);
        init.visitMaxs(0, 0);
        init.visitEnd();

        final MethodVisitor exe = cw.visitMethod(
                Opcodes.ACC_PUBLIC,
                "serialize_exe",
                "(Ljava/lang/Object;ZLcom/live2d/serialize/CompressOption;"
                        + "Lcom/live2d/graphics/CWritableImage;Ljava/util/HashMap;ZI)"
                        + "Lcom/live2d/serialize/XmlWriter;",
                null,
                null);
        exe.visitCode();
        exe.visitTypeInsn(Opcodes.NEW, "org/jdom/Document");
        exe.visitInsn(Opcodes.DUP);
        exe.visitMethodInsn(Opcodes.INVOKESPECIAL, "org/jdom/Document", "<init>", "()V", false);
        exe.visitVarInsn(Opcodes.ASTORE, 8);

        exe.visitFieldInsn(Opcodes.GETSTATIC, "com/live2d/util/aL", "a", "Lcom/live2d/util/aL;");
        exe.visitVarInsn(Opcodes.ALOAD, 8);
        exe.visitLdcInsn("  ");
        exe.visitInsn(Opcodes.ICONST_1);
        exe.visitMethodInsn(
                Opcodes.INVOKEVIRTUAL,
                "com/live2d/util/aL",
                OptimizationPersistenceHostNames.XML_STRING_METHOD_NAME,
                "(Lorg/jdom/Document;Ljava/lang/String;Z)Ljava/lang/String;",
                false);
        exe.visitInsn(Opcodes.POP);

        exe.visitFieldInsn(Opcodes.GETSTATIC, "com/live2d/util/aL", "a", "Lcom/live2d/util/aL;");
        exe.visitVarInsn(Opcodes.ALOAD, 8);
        exe.visitLdcInsn("  ");
        exe.visitInsn(Opcodes.ICONST_1);
        exe.visitMethodInsn(
                Opcodes.INVOKEVIRTUAL,
                "com/live2d/util/aL",
                OptimizationPersistenceHostNames.XML_STRING_METHOD_NAME,
                "(Lorg/jdom/Document;Ljava/lang/String;Z)Ljava/lang/String;",
                false);
        exe.visitVarInsn(Opcodes.ASTORE, 9);

        final Label continueToArchive = new Label();
        exe.visitVarInsn(Opcodes.ILOAD, 2);
        exe.visitJumpInsn(Opcodes.IFEQ, continueToArchive);
        exe.visitVarInsn(Opcodes.ALOAD, 1);
        exe.visitTypeInsn(Opcodes.CHECKCAST, "java/lang/Runnable");
        exe.visitMethodInsn(Opcodes.INVOKEINTERFACE, "java/lang/Runnable", "run", "()V", true);
        exe.visitTypeInsn(Opcodes.NEW, "java/lang/IllegalStateException");
        exe.visitInsn(Opcodes.DUP);
        exe.visitLdcInsn("simulated xml archive failure");
        exe.visitMethodInsn(
                Opcodes.INVOKESPECIAL, "java/lang/IllegalStateException", "<init>", "(Ljava/lang/String;)V", false);
        exe.visitInsn(Opcodes.ATHROW);

        exe.visitLabel(continueToArchive);
        exe.visitInsn(Opcodes.ACONST_NULL);
        exe.visitLdcInsn("main.xml");
        exe.visitVarInsn(Opcodes.ALOAD, 9);
        exe.visitVarInsn(Opcodes.ALOAD, 3);
        exe.visitInsn(Opcodes.ACONST_NULL);
        exe.visitMethodInsn(
                Opcodes.INVOKEVIRTUAL,
                "com/live2d/serialize/archiver/ArchiveWriter",
                "addFileEntry",
                "(Ljava/lang/String;Ljava/lang/String;Lcom/live2d/serialize/CompressOption;"
                        + "Lkotlin/jvm/functions/Function2;)Ljava/lang/String;",
                false);
        exe.visitInsn(Opcodes.POP);
        exe.visitInsn(Opcodes.ACONST_NULL);
        exe.visitInsn(Opcodes.ARETURN);
        exe.visitMaxs(0, 0);
        exe.visitEnd();

        cw.visitEnd();
        return cw.toByteArray();
    }

    private static byte[] emptyStubClass(final String internalName) {
        final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, internalName, null, "java/lang/Object", null);
        final MethodVisitor init = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
        init.visitCode();
        init.visitVarInsn(Opcodes.ALOAD, 0);
        init.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        init.visitInsn(Opcodes.RETURN);
        init.visitMaxs(0, 0);
        init.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static byte[] emptyInterfaceStub(final String internalName) {
        final ClassWriter cw = new ClassWriter(0);
        cw.visit(
                Opcodes.V17,
                Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT | Opcodes.ACC_INTERFACE,
                internalName,
                null,
                "java/lang/Object",
                null);
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static Map<String, byte[]> syntheticFallbackArchiveStubs(final String xmlPayload) {
        final Map<String, byte[]> stubs = new HashMap<>();
        stubs.put("org/jdom/Document", emptyStubClass("org/jdom/Document"));
        stubs.put("org/jdom/output/Format", syntheticJdomFormatBytes());
        stubs.put("org/jdom/output/XMLOutputter", syntheticJdomOutputterBytes(xmlPayload));
        stubs.put("com/live2d/serialize/CompressOption", syntheticRawCompressOptionBytes());
        stubs.put("kotlin/jvm/functions/Function2", syntheticFunction2InterfaceBytes());
        stubs.put("com/live2d/serialize/archiver/ArchiveWriter", syntheticCapturingArchiveWriterBytes());
        return stubs;
    }

    private static byte[] syntheticJdomFormatBytes() {
        final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, "org/jdom/output/Format", null, "java/lang/Object", null);

        final MethodVisitor init = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
        init.visitCode();
        init.visitVarInsn(Opcodes.ALOAD, 0);
        init.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        init.visitInsn(Opcodes.RETURN);
        init.visitMaxs(0, 0);
        init.visitEnd();

        for (final String factoryName : new String[] {"getPrettyFormat", "getCompactFormat"}) {
            final MethodVisitor factory = cw.visitMethod(
                    Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, factoryName, "()Lorg/jdom/output/Format;", null, null);
            factory.visitCode();
            factory.visitTypeInsn(Opcodes.NEW, "org/jdom/output/Format");
            factory.visitInsn(Opcodes.DUP);
            factory.visitMethodInsn(Opcodes.INVOKESPECIAL, "org/jdom/output/Format", "<init>", "()V", false);
            factory.visitInsn(Opcodes.ARETURN);
            factory.visitMaxs(0, 0);
            factory.visitEnd();
        }

        final MethodVisitor setIndent = cw.visitMethod(
                Opcodes.ACC_PUBLIC, "setIndent", "(Ljava/lang/String;)Lorg/jdom/output/Format;", null, null);
        setIndent.visitCode();
        setIndent.visitVarInsn(Opcodes.ALOAD, 0);
        setIndent.visitInsn(Opcodes.ARETURN);
        setIndent.visitMaxs(0, 0);
        setIndent.visitEnd();

        cw.visitEnd();
        return cw.toByteArray();
    }

    private static byte[] syntheticJdomOutputterBytes(final String xmlPayload) {
        final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, "org/jdom/output/XMLOutputter", null, "java/lang/Object", null);

        final MethodVisitor init = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
        init.visitCode();
        init.visitVarInsn(Opcodes.ALOAD, 0);
        init.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        init.visitInsn(Opcodes.RETURN);
        init.visitMaxs(0, 0);
        init.visitEnd();

        final MethodVisitor setFormat =
                cw.visitMethod(Opcodes.ACC_PUBLIC, "setFormat", "(Lorg/jdom/output/Format;)V", null, null);
        setFormat.visitCode();
        setFormat.visitInsn(Opcodes.RETURN);
        setFormat.visitMaxs(0, 0);
        setFormat.visitEnd();

        final MethodVisitor output = cw.visitMethod(
                Opcodes.ACC_PUBLIC, "output", "(Lorg/jdom/Document;Ljava/io/OutputStream;)V", null, new String[] {
                    "java/io/IOException"
                });
        output.visitCode();
        output.visitVarInsn(Opcodes.ALOAD, 2);
        output.visitLdcInsn(xmlPayload);
        output.visitFieldInsn(
                Opcodes.GETSTATIC, "java/nio/charset/StandardCharsets", "UTF_8", "Ljava/nio/charset/Charset;");
        output.visitMethodInsn(
                Opcodes.INVOKEVIRTUAL, "java/lang/String", "getBytes", "(Ljava/nio/charset/Charset;)[B", false);
        output.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "java/io/OutputStream", "write", "([B)V", false);
        output.visitInsn(Opcodes.RETURN);
        output.visitMaxs(0, 0);
        output.visitEnd();

        cw.visitEnd();
        return cw.toByteArray();
    }

    private static byte[] syntheticRawCompressOptionBytes() {
        final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
        cw.visit(
                Opcodes.V17, Opcodes.ACC_PUBLIC, "com/live2d/serialize/CompressOption", null, "java/lang/Object", null);

        final MethodVisitor init = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
        init.visitCode();
        init.visitVarInsn(Opcodes.ALOAD, 0);
        init.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        init.visitInsn(Opcodes.RETURN);
        init.visitMaxs(0, 0);
        init.visitEnd();

        final MethodVisitor name = cw.visitMethod(Opcodes.ACC_PUBLIC, "name", "()Ljava/lang/String;", null, null);
        name.visitCode();
        name.visitLdcInsn("RAW");
        name.visitInsn(Opcodes.ARETURN);
        name.visitMaxs(0, 0);
        name.visitEnd();

        final MethodVisitor zipLevel = cw.visitMethod(Opcodes.ACC_PUBLIC, "getZipLevel", "()I", null, null);
        zipLevel.visitCode();
        zipLevel.visitInsn(Opcodes.ICONST_0);
        zipLevel.visitInsn(Opcodes.IRETURN);
        zipLevel.visitMaxs(0, 0);
        zipLevel.visitEnd();

        cw.visitEnd();
        return cw.toByteArray();
    }

    private static byte[] syntheticFunction2InterfaceBytes() {
        final ClassWriter cw = new ClassWriter(0);
        cw.visit(
                Opcodes.V17,
                Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT | Opcodes.ACC_INTERFACE,
                "kotlin/jvm/functions/Function2",
                null,
                "java/lang/Object",
                null);
        cw.visitMethod(
                        Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT,
                        "invoke",
                        "(Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;",
                        null,
                        null)
                .visitEnd();
        cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT, "unexpectedMethod", "()V", null, null)
                .visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static byte[] syntheticCapturingArchiveWriterBytes() {
        final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
        cw.visit(
                Opcodes.V17,
                Opcodes.ACC_PUBLIC,
                "com/live2d/serialize/archiver/ArchiveWriter",
                null,
                "java/lang/Object",
                null);
        cw.visitField(Opcodes.ACC_PUBLIC, "capturedLambda", "Ljava/lang/Object;", null, null)
                .visitEnd();
        cw.visitField(Opcodes.ACC_PUBLIC, "invokeUnexpected", "Z", null, null).visitEnd();

        final MethodVisitor init = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
        init.visitCode();
        init.visitVarInsn(Opcodes.ALOAD, 0);
        init.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        init.visitInsn(Opcodes.RETURN);
        init.visitMaxs(0, 0);
        init.visitEnd();

        final MethodVisitor addFileEntry = cw.visitMethod(
                Opcodes.ACC_PUBLIC,
                "addFileEntry",
                "(Ljava/lang/String;Ljava/lang/String;Lcom/live2d/serialize/CompressOption;"
                        + "Lkotlin/jvm/functions/Function2;)Ljava/lang/String;",
                null,
                null);
        addFileEntry.visitCode();
        addFileEntry.visitVarInsn(Opcodes.ALOAD, 0);
        addFileEntry.visitVarInsn(Opcodes.ALOAD, 4);
        addFileEntry.visitFieldInsn(
                Opcodes.PUTFIELD,
                "com/live2d/serialize/archiver/ArchiveWriter",
                "capturedLambda",
                "Ljava/lang/Object;");
        final Label returnPath = new Label();
        addFileEntry.visitVarInsn(Opcodes.ALOAD, 0);
        addFileEntry.visitFieldInsn(
                Opcodes.GETFIELD, "com/live2d/serialize/archiver/ArchiveWriter", "invokeUnexpected", "Z");
        addFileEntry.visitJumpInsn(Opcodes.IFEQ, returnPath);
        addFileEntry.visitVarInsn(Opcodes.ALOAD, 4);
        addFileEntry.visitMethodInsn(
                Opcodes.INVOKEINTERFACE, "kotlin/jvm/functions/Function2", "unexpectedMethod", "()V", true);
        addFileEntry.visitLabel(returnPath);
        addFileEntry.visitVarInsn(Opcodes.ALOAD, 1);
        addFileEntry.visitInsn(Opcodes.ARETURN);
        addFileEntry.visitMaxs(0, 0);
        addFileEntry.visitEnd();

        cw.visitEnd();
        return cw.toByteArray();
    }

    private static final class FailingMidStreamOutputStream extends OutputStream {

        private final int failAfterBytes;
        private int written;

        private FailingMidStreamOutputStream(final int failAfterBytes) {
            this.failAfterBytes = failAfterBytes;
        }

        private int bytesWritten() {
            return this.written;
        }

        @Override
        public void write(final int b) throws IOException {
            if (this.written >= this.failAfterBytes) {
                throw new IOException("simulated mid-stream write failure");
            }
            this.written++;
        }

        @Override
        public void write(final byte[] bytes, final int off, final int len) throws IOException {
            final int remaining = this.failAfterBytes - this.written;
            if (remaining <= 0) {
                throw new IOException("simulated mid-stream write failure");
            }
            if (len > remaining) {
                this.written += remaining;
                throw new IOException("simulated mid-stream write failure");
            }
            this.written += len;
        }
    }

    private static final class InMemoryClassLoader extends ClassLoader {

        private final Map<String, byte[]> classes;
        private final boolean childFirst;

        private InMemoryClassLoader(final ClassLoader parent, final Map<String, byte[]> classes) {
            this(parent, classes, false);
        }

        private InMemoryClassLoader(
                final ClassLoader parent, final Map<String, byte[]> classes, final boolean childFirst) {
            super(parent);
            this.classes = new HashMap<>(classes);
            this.childFirst = childFirst;
        }

        private void define(final String internalName, final byte[] bytes) {
            this.classes.put(internalName, bytes);
        }

        @Override
        protected Class<?> loadClass(final String name, final boolean resolve) throws ClassNotFoundException {
            if (this.childFirst && this.classes.containsKey(name.replace('.', '/'))) {
                synchronized (getClassLoadingLock(name)) {
                    Class<?> loaded = findLoadedClass(name);
                    if (loaded == null) {
                        loaded = findClass(name);
                    }
                    if (resolve) {
                        resolveClass(loaded);
                    }
                    return loaded;
                }
            }
            return super.loadClass(name, resolve);
        }

        @Override
        protected Class<?> findClass(final String name) throws ClassNotFoundException {
            final byte[] bytes = this.classes.get(name.replace('.', '/'));
            if (bytes == null) {
                throw new ClassNotFoundException(name);
            }
            return defineClass(name, bytes, 0, bytes.length);
        }
    }
}
