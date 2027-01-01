package dev.turboism.mapping.verification;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.mapping.verification.contract.HostArtifactDigest;
import dev.turboism.mapping.verification.jar.ArtifactJarSession;
import dev.turboism.mapping.verification.jar.HostArtifactDigestCache;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class HostArtifactDigestCacheTest {

    private static final int LARGE_ARTIFACT_BYTES = 16 * 1024;

    @TempDir
    Path tempDir;

    @Test
    void concurrentReadsOfSameJarComputeDigestOnceViaSingleFlight() throws Exception {
        final Path jar = writeLargeJar("same-jar.jar", (byte) 0x11);
        final HostArtifactDigest expected = HostArtifactDigest.from(jar);
        final AtomicInteger readerCalls = new AtomicInteger();
        final CountDownLatch readerEntered = new CountDownLatch(1);
        final CountDownLatch allowReaderToFinish = new CountDownLatch(1);
        final HostArtifactDigestCache cache = new HostArtifactDigestCache(path -> {
            readerCalls.incrementAndGet();
            readerEntered.countDown();
            try {
                if (!allowReaderToFinish.await(5, TimeUnit.SECONDS)) {
                    throw new IOException("timed out waiting to finish digest read");
                }
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                throw new IOException("interrupted", interrupted);
            }
            return HostArtifactDigest.from(path);
        });

        final int threads = 8;
        final ExecutorService pool = Executors.newFixedThreadPool(threads);
        try {
            final CountDownLatch start = new CountDownLatch(1);
            final List<Future<HostArtifactDigest>> futures = new ArrayList<>(threads);
            for (int i = 0; i < threads; i++) {
                futures.add(pool.submit(() -> {
                    start.await();
                    return cache.digest(jar);
                }));
            }
            start.countDown();
            assertTrue(readerEntered.await(5, TimeUnit.SECONDS), "first worker must enter reader");
            allowReaderToFinish.countDown();
            for (final Future<HostArtifactDigest> future : futures) {
                assertEquals(expected, future.get(10, TimeUnit.SECONDS));
            }
            assertEquals(1, readerCalls.get(), "concurrent misses on the same path must single-flight to one read");
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void concurrentReadsOfDifferentJarsAndCachedHitsDoNotBlockEachOther() throws Exception {
        final Path cachedJar = writeLargeJar("cached-a.jar", (byte) 0x21);
        final Path slowJar = writeLargeJar("slow-b.jar", (byte) 0x22);
        final Path fastJar = writeLargeJar("fast-c.jar", (byte) 0x23);

        final CountDownLatch slowStarted = new CountDownLatch(1);
        final CountDownLatch releaseSlow = new CountDownLatch(1);
        final HostArtifactDigestCache cache = new HostArtifactDigestCache(path -> {
            if (path.getFileName().toString().equals("slow-b.jar")) {
                slowStarted.countDown();
                try {
                    if (!releaseSlow.await(10, TimeUnit.SECONDS)) {
                        throw new IOException("timed out waiting to release slow reader");
                    }
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    throw new IOException("interrupted", interrupted);
                }
            }
            return HostArtifactDigest.from(path);
        });

        final HostArtifactDigest expectedCached = cache.digest(cachedJar);
        final HostArtifactDigest expectedFast = HostArtifactDigest.from(fastJar);
        final HostArtifactDigest expectedSlow = HostArtifactDigest.from(slowJar);

        final ExecutorService pool = Executors.newFixedThreadPool(3);
        try {
            final Future<HostArtifactDigest> slowFuture = pool.submit(() -> cache.digest(slowJar));
            assertTrue(slowStarted.await(5, TimeUnit.SECONDS), "slow reader must be actively in progress");

            // Both an uncached read of a different JAR and a cached hit must complete while slowJar is blocked.
            final Future<HostArtifactDigest> fastFuture = pool.submit(() -> cache.digest(fastJar));
            final Future<HostArtifactDigest> hitFuture = pool.submit(() -> cache.digest(cachedJar));

            assertEquals(expectedFast, fastFuture.get(5, TimeUnit.SECONDS));
            assertEquals(expectedCached, hitFuture.get(5, TimeUnit.SECONDS));

            releaseSlow.countDown();
            assertEquals(expectedSlow, slowFuture.get(5, TimeUnit.SECONDS));
        } finally {
            releaseSlow.countDown();
            pool.shutdownNow();
        }
    }

    @Test
    void symlinkRetargetingIsDetectedBothOutsideAndInsideSession() throws Exception {
        final Path v1 = writeLargeJar("target-v1.jar", (byte) 0x31);
        final Path v2 = writeLargeJar("target-v2.jar", (byte) 0x32);
        final Path link = tempDir.resolve("active-host.jar");
        try {
            Files.createSymbolicLink(link, v1);
        } catch (UnsupportedOperationException | IOException symlinksUnsupported) {
            return;
        }

        final HostArtifactDigest expectedV1 = HostArtifactDigest.from(v1);
        final HostArtifactDigest expectedV2 = HostArtifactDigest.from(v2);

        final HostArtifactDigestCache cache = new HostArtifactDigestCache();
        assertEquals(expectedV1, cache.digest(link));
        Files.delete(link);
        Files.createSymbolicLink(link, v2);
        assertEquals(expectedV2, cache.digest(link), "cache outside session must detect symlink retarget");

        Files.delete(link);
        Files.createSymbolicLink(link, v1);
        try (ArtifactJarSession ignored = ArtifactJarSession.open()) {
            assertEquals(expectedV1, ArtifactJarSession.cachedDigest(link, cache));
            Files.delete(link);
            Files.createSymbolicLink(link, v2);
            assertEquals(
                    expectedV2,
                    ArtifactJarSession.cachedDigest(link, cache),
                    "active session must detect symlink retarget immediately");
        }
    }

    @Test
    void activeSessionReusesBoundDigestSnapshotWithoutRedundantDiskSampling() throws Exception {
        final Path jar = writeLargeJar("session-snapshot.jar", (byte) 0x41);
        final HostArtifactDigest expected = HostArtifactDigest.from(jar);
        final AtomicInteger readerCalls = new AtomicInteger();
        final HostArtifactDigestCache cache = new HostArtifactDigestCache(path -> {
            readerCalls.incrementAndGet();
            return HostArtifactDigest.from(path);
        });

        final int threads = 8;
        final int callsPerThread = 20;
        final ExecutorService pool = Executors.newFixedThreadPool(threads);
        try (ArtifactJarSession ignored = ArtifactJarSession.open()) {
            final ArtifactJarSession.Scope scope = ArtifactJarSession.capture();
            final CountDownLatch start = new CountDownLatch(1);
            final List<Future<Void>> futures = new ArrayList<>(threads);
            for (int t = 0; t < threads; t++) {
                futures.add(pool.submit(() -> {
                    start.await();
                    try (ArtifactJarSession workerSession = ArtifactJarSession.join(scope)) {
                        for (int i = 0; i < callsPerThread; i++) {
                            assertEquals(expected, ArtifactJarSession.cachedDigest(jar, cache));
                        }
                        return null;
                    }
                }));
            }
            start.countDown();
            for (final Future<Void> future : futures) {
                future.get(10, TimeUnit.SECONDS);
            }

            // Initial measurement performs pre-hash + post-hash edge sampling (2 samples) and 1 full hash read.
            assertEquals(1, readerCalls.get(), "session must hash unchanged JAR once");
            assertEquals(
                    2L,
                    cache.contentSampleCount(),
                    "repeated concurrent session lookups must not reopen FileChannel for edge sampling");

            // verifyCachedDigest inside an active session reuses the bound snapshot without extra edge sampling.
            for (int i = 0; i < 5; i++) {
                assertEquals(expected, ArtifactJarSession.verifyCachedDigest(jar, cache));
            }
            assertEquals(1, readerCalls.get(), "active-session verifyCachedDigest on unchanged JAR must not rehash");
            assertEquals(
                    2L,
                    cache.contentSampleCount(),
                    "active-session verifyCachedDigest on unchanged JAR must reuse bound snapshot without edge sampling");
        } finally {
            pool.shutdownNow();
        }

        // After session closes, outside-session calls resume full FileStamp sampling.
        assertEquals(expected, ArtifactJarSession.verifyCachedDigest(jar, cache));
        assertEquals(3L, cache.contentSampleCount());
        assertEquals(expected, cache.digest(jar));
        assertEquals(4L, cache.contentSampleCount());
    }

    @Test
    void concurrentVerifyCachedDigestInActiveSessionSingleFlightsAndReusesSnapshot() throws Exception {
        final Path jar = writeLargeJar("session-verify-concurrent.jar", (byte) 0x45);
        final HostArtifactDigest expected = HostArtifactDigest.from(jar);
        final AtomicInteger readerCalls = new AtomicInteger();
        final HostArtifactDigestCache cache = new HostArtifactDigestCache(path -> {
            readerCalls.incrementAndGet();
            return HostArtifactDigest.from(path);
        });

        final int threads = 8;
        final int callsPerThread = 20;
        final ExecutorService pool = Executors.newFixedThreadPool(threads);
        try (ArtifactJarSession ignored = ArtifactJarSession.open()) {
            final ArtifactJarSession.Scope scope = ArtifactJarSession.capture();
            final CountDownLatch start = new CountDownLatch(1);
            final List<Future<Void>> futures = new ArrayList<>(threads);
            for (int t = 0; t < threads; t++) {
                futures.add(pool.submit(() -> {
                    start.await();
                    try (ArtifactJarSession workerSession = ArtifactJarSession.join(scope)) {
                        for (int i = 0; i < callsPerThread; i++) {
                            assertEquals(expected, ArtifactJarSession.verifyCachedDigest(jar, cache));
                        }
                        return null;
                    }
                }));
            }
            start.countDown();
            for (final Future<Void> future : futures) {
                future.get(10, TimeUnit.SECONDS);
            }

            assertEquals(1, readerCalls.get(), "concurrent verifyCachedDigest must hash unchanged JAR once");
            assertEquals(
                    2L,
                    cache.contentSampleCount(),
                    "concurrent verifyCachedDigest in active session must single-flight via PathLock and reuse snapshot");
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void sameSizeSameTimestampOverwriteIsDetectedOutsideSessionAndStampChangesInvalidateActiveSession()
            throws Exception {
        final Path jar = writeLargeJar("same-tick.jar", (byte) 0x51);
        final HostArtifactDigest initial = HostArtifactDigest.from(jar);
        final HostArtifactDigestCache cache = new HostArtifactDigestCache();

        assertEquals(initial, ArtifactJarSession.verifyCachedDigest(jar, cache));
        final long samplesAfterInitial = cache.contentSampleCount();
        overwriteTailBytePreservingSizeAndMtime(jar);
        final HostArtifactDigest mutatedOutside = ArtifactJarSession.verifyCachedDigest(jar, cache);
        assertNotEquals(
                initial,
                mutatedOutside,
                "outside-session verifyCachedDigest must detect same-size same-mtime overwrite");
        assertTrue(
                cache.contentSampleCount() > samplesAfterInitial,
                "outside-session verifyCachedDigest must perform disk edge sampling on every call");

        // Inside an active session, ArchiveStamp invalidation triggers immediate re-measurement and snapshot refresh.
        final HostArtifactDigest mutatedMidSession;
        try (ArtifactJarSession ignored = ArtifactJarSession.open()) {
            assertEquals(mutatedOutside, ArtifactJarSession.verifyCachedDigest(jar, cache));
            final long samplesBound = cache.contentSampleCount();
            assertEquals(mutatedOutside, ArtifactJarSession.verifyCachedDigest(jar, cache));
            assertEquals(
                    samplesBound,
                    cache.contentSampleCount(),
                    "consecutive verifyCachedDigest in active session must skip redundant edge sampling");

            // Mutate content and advance mtime so ArchiveStamp changes.
            final byte[] bytes = Files.readAllBytes(jar);
            bytes[bytes.length - 1] ^= 0x3C;
            Files.write(jar, bytes);
            Files.setLastModifiedTime(
                    jar, FileTime.fromMillis(Files.getLastModifiedTime(jar).toMillis() + 2_000L));

            mutatedMidSession = ArtifactJarSession.verifyCachedDigest(jar, cache);
            assertNotEquals(
                    mutatedOutside,
                    mutatedMidSession,
                    "ArchiveStamp change inside active session must trigger immediate re-verification");
            assertEquals(
                    mutatedMidSession,
                    ArtifactJarSession.cachedDigest(jar, cache),
                    "session snapshot must refresh after ArchiveStamp invalidation");
        }

        // After closing the session, same-size same-mtime overwrite is detected immediately again.
        overwriteTailBytePreservingSizeAndMtime(jar);
        final HostArtifactDigest mutatedAfterClose = ArtifactJarSession.verifyCachedDigest(jar, cache);
        assertNotEquals(
                mutatedMidSession,
                mutatedAfterClose,
                "verifyCachedDigest after session close must detect same-size same-mtime overwrite");
    }

    private Path writeLargeJar(final String fileName, final byte fillByte) throws IOException {
        final Path path = tempDir.resolve(fileName);
        final byte[] payload = new byte[LARGE_ARTIFACT_BYTES];
        new java.util.Random(fillByte).nextBytes(payload);
        try (JarOutputStream output = new JarOutputStream(Files.newOutputStream(path))) {
            output.setLevel(java.util.zip.Deflater.NO_COMPRESSION);
            output.putNextEntry(new JarEntry("payload.bin"));
            output.write(payload);
            output.closeEntry();
            output.putNextEntry(new JarEntry("META-INF/INFO.txt"));
            output.write(("fixture-" + fileName).getBytes(StandardCharsets.UTF_8));
            output.closeEntry();
        }
        assertTrue(Files.size(path) > 8192L, "fixture must exceed FULL_CONTENT_LIMIT to exercise FileChannel sampling");
        return path;
    }

    private static void overwriteTailBytePreservingSizeAndMtime(final Path path) throws IOException {
        final long originalSize = Files.size(path);
        final FileTime originalMtime = Files.getLastModifiedTime(path);
        final byte[] bytes = Files.readAllBytes(path);
        bytes[bytes.length - 1] ^= 0x5A;
        Files.write(path, bytes);
        assertEquals(originalSize, Files.size(path));
        Files.setLastModifiedTime(path, originalMtime);
    }
}
