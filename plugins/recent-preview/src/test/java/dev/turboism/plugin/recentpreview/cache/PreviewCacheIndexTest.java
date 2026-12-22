package dev.turboism.plugin.recentpreview.cache;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.sdk.cubism.recentfile.RecentFileId;
import dev.turboism.sdk.cubism.recentfile.RecentFileSummary;
import dev.turboism.sdk.cubism.screenshot.ScreenshotImage;
import dev.turboism.sdk.storage.PluginStorage;
import dev.turboism.sdk.storage.StorageEntry;
import dev.turboism.sdk.storage.StorageEntryType;
import dev.turboism.sdk.storage.StorageError;
import dev.turboism.sdk.storage.StorageErrorCode;
import dev.turboism.sdk.storage.StorageListResult;
import dev.turboism.sdk.storage.StorageMutationResult;
import dev.turboism.sdk.storage.StoragePath;
import dev.turboism.sdk.storage.StorageReadResult;
import dev.turboism.sdk.storage.StorageRoot;
import dev.turboism.sdk.storage.StorageWriteResult;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import org.junit.jupiter.api.Test;

final class PreviewCacheIndexTest {

    @Test
    void publishesIndexOnlyAfterPngWriteSucceeds() {
        final RecordingStorage storage = new RecordingStorage();
        final PreviewCacheIndex index = new PreviewCacheIndex(storage);

        final PreviewCacheWriteResult result = store(index);

        assertEquals(PreviewCacheWriteResult.STORED, result);
        assertEquals(4, storage.operations.size());
        assertTrue(storage.operations.get(0).startsWith("bytes:recent-preview/staging/"));
        assertTrue(storage.operations.get(0).endsWith(".png"));
        assertTrue(storage.operations.get(1).startsWith("text:recent-preview/staging/"));
        assertTrue(storage.operations.get(1).endsWith(".entry"));
        assertTrue(storage.operations.get(2).contains("->recent-preview/images/"));
        assertTrue(storage.operations.get(3).contains("->recent-preview/index/"));
    }

    /**
     * A deletion removes both cache files of one id. A missing entry reports {@code false} so a
     * caller can distinguish "nothing cached" from a real removal.
     */
    @Test
    void deleteRemovesBothCacheFilesAndReportsWhetherAnythingWasCached() {
        final RecordingStorage storage = new RecordingStorage();
        storage.listedFiles = List.of(PreviewCacheIndex.imageRelativePath("recent-1"));
        final PreviewCacheIndex index = new PreviewCacheIndex(storage);

        assertTrue(
                index.delete(new RecentFileId("recent-1")).toCompletableFuture().join());
        assertTrue(storage.operations.contains(
                "delete:recent-preview/images/" + PreviewCacheIndex.key("recent-1") + ".png"));
        assertTrue(storage.operations.contains(
                "delete:recent-preview/index/" + PreviewCacheIndex.key("recent-1") + ".entry"));

        storage.operations.clear();
        storage.listedFiles = List.of();
        assertFalse(
                index.delete(new RecentFileId("recent-1")).toCompletableFuture().join());
        assertTrue(
                storage.operations.contains(
                        "delete:recent-preview/images/" + PreviewCacheIndex.key("recent-1") + ".png"),
                "the entry must still be cleaned up");
    }

    @Test
    void doesNotPublishIndexWhenPngWriteFails() {
        final RecordingStorage storage = new RecordingStorage();
        storage.failImageWrite = true;

        assertEquals(PreviewCacheWriteResult.IMAGE_WRITE_FAILED, store(new PreviewCacheIndex(storage)));
        assertEquals(1, storage.operations.size());
    }

    @Test
    void removesOrphanPngWhenIndexWriteFails() {
        final RecordingStorage storage = new RecordingStorage();
        storage.failIndexWrite = true;

        assertEquals(PreviewCacheWriteResult.INDEX_WRITE_FAILED, store(new PreviewCacheIndex(storage)));
        assertEquals(4, storage.operations.size());
        assertTrue(storage.operations.get(2).startsWith("delete:recent-preview/staging/"));
        assertTrue(storage.operations.get(3).startsWith("delete:recent-preview/staging/"));
    }

    @Test
    void generationInvalidationDeletesStagedFilesWithoutPublishing() {
        final RecordingStorage storage = new RecordingStorage();
        final java.util.concurrent.atomic.AtomicBoolean allowed = new java.util.concurrent.atomic.AtomicBoolean(true);
        storage.afterImageWrite = () -> allowed.set(false);
        final PreviewCacheIndex index = new PreviewCacheIndex(storage);

        final PreviewCacheWriteResult result = index.store(
                        new RecentFileSummary(new RecentFileId("recent-1"), "model.cmo3"),
                        new ScreenshotImage(1, 1, png()),
                        allowed::get)
                .toCompletableFuture()
                .join();

        assertEquals(PreviewCacheWriteResult.DISABLED, result);
        assertTrue(storage.operations.stream().noneMatch(operation -> operation.startsWith("move:")));
        assertEquals(
                2,
                storage.operations.stream()
                        .filter(operation -> operation.startsWith("delete:recent-preview/staging/"))
                        .count());
    }

    @Test
    void writesIndexWithoutAnyPath() {
        final RecordingStorage storage = new RecordingStorage();
        final PreviewCacheIndex index = new PreviewCacheIndex(storage);

        assertEquals(PreviewCacheWriteResult.STORED, store(index));

        final String entry = storage.lastIndexEntry;
        assertTrue(entry.startsWith("v2\n"));
        assertTrue(entry.contains("recent-1\n"));
        assertTrue(entry.contains("model.cmo3\n"));
        assertFalse(entry.contains("/"));
        assertFalse(entry.contains("\\"));
        assertFalse(entry.contains(":"));
    }

    @Test
    void loadsOnlyBoundedPngForCurrentRecentFiles() {
        final RecordingStorage storage = new RecordingStorage();
        storage.readBytes = png();
        final RecentFileSummary file = new RecentFileSummary(new RecentFileId("recent-1"), "model.cmo3");

        final Map<RecentFileId, byte[]> loaded = new PreviewCacheIndex(storage)
                .loadPng(List.of(file))
                .toCompletableFuture()
                .join();

        assertArrayEquals(png(), loaded.get(file.id()));
        assertEquals(1_048_576, storage.lastMaxBytes);
        assertTrue(storage.operations.get(0).startsWith("read:recent-preview/images/"));
    }

    @Test
    void ignoresCorruptCachedPng() {
        final RecordingStorage storage = new RecordingStorage();
        storage.readBytes = new byte[] {1, 2, 3};
        final RecentFileSummary file = new RecentFileSummary(new RecentFileId("recent-1"), "model.cmo3");

        assertTrue(new PreviewCacheIndex(storage)
                .loadPng(List.of(file))
                .toCompletableFuture()
                .join()
                .isEmpty());
    }

    @Test
    void keyAndImagePathAreDerivedFromTheOpaqueIdOnly() {
        assertEquals(64, PreviewCacheIndex.key("recent-1").length());
        assertTrue(PreviewCacheIndex.key("recent-1").matches("[0-9a-f]{64}"));
        assertEquals(
                "recent-preview/images/" + PreviewCacheIndex.key("recent-1") + ".png",
                PreviewCacheIndex.imageRelativePath("recent-1"));
        assertEquals(PreviewCacheIndex.key("recent-1"), PreviewCacheIndex.key(new RecentFileId("recent-1").value()));
    }

    @Test
    void validatesPngBoundsCrcFramingAndDimensionsWithoutPixelDecoding() throws Exception {
        final byte[] png1x1 = png();
        final byte[] png300x300 = encodePng(300, 300);
        final byte[] png301x100 = encodePng(301, 100);
        final RecentFileSummary file = new RecentFileSummary(new RecentFileId("recent-1"), "model.cmo3");

        // Valid bounds: 1x1 and 300x300.
        assertTrue(PreviewCacheIndex.isReadablePng(png1x1, 1, 1));
        assertTrue(PreviewCacheIndex.isReadablePng(png300x300, 300, 300));
        assertTrue(PreviewCacheIndex.isReadablePng(png300x300, -1, -1));

        final RecordingStorage boundedStorage = new RecordingStorage();
        boundedStorage.readBytes = png300x300;
        final Map<RecentFileId, byte[]> loadedBounded = new PreviewCacheIndex(boundedStorage)
                .loadPng(List.of(file))
                .toCompletableFuture()
                .join();
        assertArrayEquals(png300x300, loadedBounded.get(file.id()));

        // Out-of-bounds: 301x100 rejected by both loadPng and store.
        assertFalse(PreviewCacheIndex.isReadablePng(png301x100, -1, -1));
        final RecordingStorage oversizedStorage = new RecordingStorage();
        oversizedStorage.readBytes = png301x100;
        assertTrue(new PreviewCacheIndex(oversizedStorage)
                .loadPng(List.of(file))
                .toCompletableFuture()
                .join()
                .isEmpty());
        assertEquals(
                PreviewCacheWriteResult.IMAGE_WRITE_FAILED,
                new PreviewCacheIndex(oversizedStorage)
                        .store(file, new ScreenshotImage(301, 100, png301x100))
                        .toCompletableFuture()
                        .join());

        // Dimension mismatches.
        assertFalse(PreviewCacheIndex.isReadablePng(png300x300, 299, 300));
        assertFalse(PreviewCacheIndex.isReadablePng(png300x300, 300, 299));

        // Bad IHDR CRC-32.
        final byte[] badCrc = png300x300.clone();
        badCrc[32] ^= 0x01;
        assertFalse(PreviewCacheIndex.isReadablePng(badCrc, -1, -1));
        final RecordingStorage badCrcStorage = new RecordingStorage();
        badCrcStorage.readBytes = badCrc;
        assertTrue(new PreviewCacheIndex(badCrcStorage)
                .loadPng(List.of(file))
                .toCompletableFuture()
                .join()
                .isEmpty());

        // Truncated PNG without IEND.
        final byte[] truncated = java.util.Arrays.copyOf(png300x300, png300x300.length - 12);
        assertFalse(PreviewCacheIndex.isReadablePng(truncated, -1, -1));
        final RecordingStorage truncatedStorage = new RecordingStorage();
        truncatedStorage.readBytes = truncated;
        assertTrue(new PreviewCacheIndex(truncatedStorage)
                .loadPng(List.of(file))
                .toCompletableFuture()
                .join()
                .isEmpty());

        // Short input (< 33 bytes).
        assertFalse(PreviewCacheIndex.isReadablePng(java.util.Arrays.copyOf(png1x1, 32), -1, -1));
    }

    @Test
    void loadPngOverOneHundredCachedThumbnailsDoesNotAllocatePixelDecodeBuffers() throws Exception {
        final byte[] png300x300 = encodePng(300, 300);
        final List<RecentFileSummary> files = new ArrayList<>(100);
        for (int i = 0; i < 100; i++) {
            files.add(new RecentFileSummary(new RecentFileId("recent-" + i), "model-" + i + ".cmo3"));
        }
        final RecordingStorage storage = new RecordingStorage();
        storage.readBytes = png300x300;
        final PreviewCacheIndex index = new PreviewCacheIndex(storage);

        // Warm up JIT and class loading.
        assertEquals(100, index.loadPng(files).toCompletableFuture().join().size());

        final com.sun.management.ThreadMXBean threadBean =
                (com.sun.management.ThreadMXBean) java.lang.management.ManagementFactory.getThreadMXBean();
        assertTrue(threadBean.isThreadAllocatedMemorySupported(), "HotSpot thread allocation tracking required");
        final long threadId = Thread.currentThread().getId();
        final long before = threadBean.getThreadAllocatedBytes(threadId);
        final Map<RecentFileId, byte[]> loaded =
                index.loadPng(files).toCompletableFuture().join();
        final long allocated = threadBean.getThreadAllocatedBytes(threadId) - before;

        assertEquals(100, loaded.size());
        // StorageReadResult defensively clones byte[] once on construction and once on value().
        // Full ImageIO.read decoding of 100 300x300 PNGs would add >70 MiB of pixel decode buffers on top.
        final long loadOverhead = allocated - (200L * png300x300.length);
        assertTrue(
                loadOverhead < 2L * 1024L * 1024L,
                "Expected <2 MiB allocation overhead beyond StorageReadResult clones for 100 cached 300x300 PNGs, got "
                        + loadOverhead
                        + " bytes");

        final long beforeDirect = threadBean.getThreadAllocatedBytes(threadId);
        int validCount = 0;
        for (int i = 0; i < 100; i++) {
            if (PreviewCacheIndex.isReadablePng(png300x300, -1, -1)) {
                validCount++;
            }
        }
        final long directAllocated = threadBean.getThreadAllocatedBytes(threadId) - beforeDirect;
        assertEquals(100, validCount);
        assertTrue(
                directAllocated < 64L * 1024L,
                "Expected <64 KiB thread allocation for 100 IHDR validations, got " + directAllocated + " bytes");
    }

    private static byte[] encodePng(final int width, final int height) throws Exception {
        final java.awt.image.BufferedImage image =
                new java.awt.image.BufferedImage(width, height, java.awt.image.BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                image.setRGB(x, y, 0xFF000000 | ((x * 7) & 0xFF) << 16 | ((y * 5) & 0xFF) << 8 | ((x ^ y) & 0xFF));
            }
        }
        final java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        assertTrue(javax.imageio.ImageIO.write(image, "png", out));
        return out.toByteArray();
    }

    private static PreviewCacheWriteResult store(final PreviewCacheIndex index) {
        return index.store(
                        new RecentFileSummary(new RecentFileId("recent-1"), "model.cmo3"),
                        new ScreenshotImage(1, 1, png()))
                .toCompletableFuture()
                .join();
    }

    private static byte[] png() {
        return java.util.Base64.getDecoder()
                .decode("iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mNk+A8AAQUBAScY42YAAAAASUVORK5CYII=");
    }

    private static final class RecordingStorage implements PluginStorage {
        private final List<String> operations = new ArrayList<>();
        private boolean failImageWrite;
        private boolean failIndexWrite;
        private byte[] readBytes;
        private List<String> listedFiles = List.of();
        private int lastMaxBytes;
        private String lastIndexEntry;
        private Runnable afterImageWrite = () -> {};

        @Override
        public CompletionStage<StorageWriteResult> writeBytesAtomic(StoragePath path, byte[] content) {
            operations.add("bytes:" + path.relativePath());
            final StorageWriteResult result = failImageWrite ? failedWrite(path) : successfulWrite();
            afterImageWrite.run();
            return CompletableFuture.completedStage(result);
        }

        @Override
        public CompletionStage<StorageWriteResult> writeUtf8Atomic(StoragePath path, String content) {
            operations.add("text:" + path.relativePath());
            lastIndexEntry = content;
            return CompletableFuture.completedStage(failIndexWrite ? failedWrite(path) : successfulWrite());
        }

        @Override
        public CompletionStage<StorageReadResult<String>> readUtf8(StoragePath path, int maxBytes) {
            throw new UnsupportedOperationException();
        }

        @Override
        public CompletionStage<StorageReadResult<byte[]>> readBytes(StoragePath path, int maxBytes) {
            operations.add("read:" + path.relativePath());
            lastMaxBytes = maxBytes;
            return CompletableFuture.completedStage(
                    new StorageReadResult<>(Optional.ofNullable(readBytes), Optional.empty(), false));
        }

        @Override
        public CompletionStage<StorageListResult> list(StoragePath directory, int maxEntries) {
            operations.add("list:" + directory.relativePath());
            final List<StorageEntry> entries = new ArrayList<>();
            for (String relative : listedFiles) {
                entries.add(new StorageEntry(new StoragePath(StorageRoot.CACHE, relative), StorageEntryType.FILE, 1L));
            }
            return CompletableFuture.completedStage(new StorageListResult(entries, Optional.empty(), false));
        }

        @Override
        public CompletionStage<StorageMutationResult> copy(
                StoragePath source, StoragePath target, boolean replaceExisting) {
            throw new UnsupportedOperationException();
        }

        @Override
        public CompletionStage<StorageMutationResult> moveAtomic(
                StoragePath source, StoragePath target, boolean replaceExisting) {
            operations.add("move:" + source.relativePath() + "->" + target.relativePath());
            return CompletableFuture.completedStage(new StorageMutationResult(true, Optional.empty()));
        }

        @Override
        public CompletionStage<StorageMutationResult> delete(StoragePath path, boolean recursive) {
            operations.add("delete:" + path.relativePath());
            return CompletableFuture.completedStage(new StorageMutationResult(true, Optional.empty()));
        }

        private static StorageWriteResult successfulWrite() {
            return new StorageWriteResult(true, Optional.empty());
        }

        private static StorageWriteResult failedWrite(final StoragePath path) {
            return new StorageWriteResult(
                    false, Optional.of(new StorageError(StorageErrorCode.IO_FAILURE, "failed", path)));
        }
    }
}
