package dev.turboism.plugin.recentpreview.cache;

import dev.turboism.sdk.cubism.recentfile.RecentFileId;
import dev.turboism.sdk.cubism.recentfile.RecentFileSummary;
import dev.turboism.sdk.cubism.screenshot.ScreenshotImage;
import dev.turboism.sdk.storage.PluginStorage;
import dev.turboism.sdk.storage.StoragePath;
import dev.turboism.sdk.storage.StorageRoot;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

/**
 * Disk cache of bounded preview PNGs plus a no-path index, stored under the plugin's
 * {@link StorageRoot#CACHE} root. The cache key is derived from the opaque
 * {@link RecentFileId} only ({@code SHA-256(id.value())}) — never from the file path —
 * so the layout stays stable across sessions and hosts. Index entries carry the id,
 * display name and image dimensions but intentionally contain no path of any kind;
 * the PNG location is deterministic from the key.
 */
public final class PreviewCacheIndex implements PreviewCache {

    private static final int MAX_THUMBNAIL_SIZE = 300;
    private static final int MAX_INDEXED_FILES = 100;
    private static final int MAX_PNG_BYTES = 1024 * 1024;
    private static final int MIN_PNG_BYTES = 33;
    private static final int IHDR_LENGTH = 13;
    private static final int CHUNK_IHDR = 0x49484452;
    private static final int CHUNK_IDAT = 0x49444154;
    private static final int CHUNK_IEND = 0x49454E44;
    private static final int IEND_CRC32 = 0xAE426082;
    private static final byte[] PNG_SIGNATURE = {(byte) 137, 80, 78, 71, 13, 10, 26, 10};
    private static final int[] CRC32_TABLE = buildCrc32Table();

    private final PluginStorage storage;
    private final AtomicLong stagingSequence = new AtomicLong();
    private final Map<RecentFileId, AtomicReference<CompletionStage<Void>>> publications =
            java.util.Collections.synchronizedMap(new java.util.WeakHashMap<>());

    public PreviewCacheIndex(final PluginStorage storage) {
        this.storage = Objects.requireNonNull(storage, "storage");
    }

    @Override
    public CompletionStage<PreviewCacheWriteResult> store(final RecentFileSummary file, final ScreenshotImage image) {
        return store(file, image, () -> true);
    }

    @Override
    public CompletionStage<PreviewCacheWriteResult> store(
            final RecentFileSummary file, final ScreenshotImage image, final BooleanSupplier publicationAllowed) {
        Objects.requireNonNull(file, "file");
        Objects.requireNonNull(image, "image");
        Objects.requireNonNull(publicationAllowed, "publicationAllowed");
        if (!publicationAllowed.getAsBoolean()) {
            return CompletableFuture.completedStage(PreviewCacheWriteResult.DISABLED);
        }
        // ScreenshotImage already validated the PNG bytes and dimensions; only enforce cache thumbnail bounds here.
        if (image.width() < 1
                || image.height() < 1
                || image.width() > MAX_THUMBNAIL_SIZE
                || image.height() > MAX_THUMBNAIL_SIZE) {
            return CompletableFuture.completedStage(PreviewCacheWriteResult.IMAGE_WRITE_FAILED);
        }
        final String key = key(file.id().value());
        final StoragePath imagePath = path("recent-preview/images/" + key + ".png");
        final StoragePath indexPath = path("recent-preview/index/" + key + ".entry");
        final long sequence = stagingSequence.incrementAndGet();
        final StoragePath stagedImagePath = path("recent-preview/staging/" + key + "-" + sequence + ".png");
        final StoragePath stagedIndexPath = path("recent-preview/staging/" + key + "-" + sequence + ".entry");
        return storage.writeBytesAtomic(stagedImagePath, image.png()).thenCompose(written -> {
            if (!written.written()) {
                return CompletableFuture.completedStage(PreviewCacheWriteResult.IMAGE_WRITE_FAILED);
            }
            if (!publicationAllowed.getAsBoolean()) {
                return deleteStaged(stagedImagePath, stagedIndexPath, PreviewCacheWriteResult.DISABLED);
            }
            return storage.writeUtf8Atomic(stagedIndexPath, entry(file, image)).thenCompose(indexed -> {
                if (!indexed.written()) {
                    return deleteStaged(stagedImagePath, stagedIndexPath, PreviewCacheWriteResult.INDEX_WRITE_FAILED);
                }
                if (!publicationAllowed.getAsBoolean()) {
                    return deleteStaged(stagedImagePath, stagedIndexPath, PreviewCacheWriteResult.DISABLED);
                }
                return serializePublication(
                        file.id(),
                        () -> publish(stagedImagePath, imagePath, stagedIndexPath, indexPath, publicationAllowed));
            });
        });
    }

    private CompletionStage<PreviewCacheWriteResult> serializePublication(
            final RecentFileId id, final Supplier<CompletionStage<PreviewCacheWriteResult>> action) {
        final AtomicReference<CompletionStage<Void>> tail = publications.computeIfAbsent(
                id, ignored -> new AtomicReference<>(CompletableFuture.completedStage(null)));
        final AtomicReference<PreviewCacheWriteResult> result = new AtomicReference<>();
        final CompletionStage<Void> previous;
        final CompletionStage<Void> next;
        synchronized (tail) {
            previous = tail.get();
            next = previous.handle((ignored, failure) -> null)
                    .thenCompose(ignored -> action.get().thenAccept(result::set));
            tail.set(next);
        }
        return next.thenApply(ignored -> result.get())
                .whenComplete((ignored, failure) -> tail.compareAndSet(next, CompletableFuture.completedStage(null)));
    }

    private CompletionStage<PreviewCacheWriteResult> publish(
            final StoragePath stagedImagePath,
            final StoragePath imagePath,
            final StoragePath stagedIndexPath,
            final StoragePath indexPath,
            final BooleanSupplier publicationAllowed) {
        if (!publicationAllowed.getAsBoolean()) {
            return deleteStaged(stagedImagePath, stagedIndexPath, PreviewCacheWriteResult.DISABLED);
        }
        return storage.moveAtomic(stagedImagePath, imagePath, true).thenCompose(imagePublished -> {
            if (!imagePublished.changed()) {
                return deleteStaged(stagedImagePath, stagedIndexPath, PreviewCacheWriteResult.IMAGE_WRITE_FAILED);
            }
            if (!publicationAllowed.getAsBoolean()) {
                return storage.delete(imagePath, false)
                        .thenCompose(ignored ->
                                deleteStaged(stagedImagePath, stagedIndexPath, PreviewCacheWriteResult.DISABLED));
            }
            return storage.moveAtomic(stagedIndexPath, indexPath, true).thenCompose(indexPublished -> {
                if (!indexPublished.changed()) {
                    return storage.delete(imagePath, false)
                            .thenCompose(ignored -> deleteStaged(
                                    stagedImagePath, stagedIndexPath, PreviewCacheWriteResult.INDEX_WRITE_FAILED));
                }
                if (publicationAllowed.getAsBoolean()) {
                    return CompletableFuture.completedStage(PreviewCacheWriteResult.STORED);
                }
                return storage.delete(indexPath, false)
                        .thenCompose(ignored -> storage.delete(imagePath, false))
                        .thenApply(ignored -> PreviewCacheWriteResult.DISABLED);
            });
        });
    }

    private CompletionStage<PreviewCacheWriteResult> deleteStaged(
            final StoragePath image, final StoragePath index, final PreviewCacheWriteResult result) {
        return storage.delete(image, false)
                .thenCompose(ignored -> storage.delete(index, false))
                .thenApply(ignored -> result);
    }

    /**
     * Deletes the cached image and index entry of one recent file.
     *
     * <p>Both deletions are attempted even when the first fails, so a partial entry cannot
     * survive a retry. A missing entry reports {@code false} rather than failing.</p>
     */
    @Override
    public CompletionStage<Boolean> delete(final RecentFileId id) {
        Objects.requireNonNull(id, "id");
        final String key = key(id.value());
        final StoragePath imagePath = path("recent-preview/images/" + key + ".png");
        final StoragePath indexPath = path("recent-preview/index/" + key + ".entry");
        return storage.list(path("recent-preview/images"), MAX_INDEXED_FILES).thenCompose(listed -> {
            final boolean cached = listed.entries().stream()
                    .anyMatch(entry -> entry.path().relativePath().equals(imagePath.relativePath()));
            return storage.delete(imagePath, false)
                    .thenCompose(ignored -> storage.delete(indexPath, false))
                    .thenApply(ignored -> cached);
        });
    }

    /**
     * Loads the cached PNG bytes for the given recent files, in input order.
     * Corrupt, unbounded, or missing entries are silently skipped.
     */
    @Override
    public CompletionStage<Map<RecentFileId, byte[]>> loadPng(final List<RecentFileSummary> files) {
        Objects.requireNonNull(files, "files");
        CompletionStage<Map<RecentFileId, byte[]>> stage = CompletableFuture.completedStage(new LinkedHashMap<>());
        for (RecentFileSummary file : files.stream().limit(MAX_INDEXED_FILES).toList()) {
            stage = stage.thenCompose(loaded -> storage.readBytes(
                            path("recent-preview/images/" + key(file.id().value()) + ".png"), MAX_PNG_BYTES)
                    .thenApply(read -> {
                        read.value()
                                .filter(bytes -> isReadablePng(bytes, -1, -1))
                                .ifPresent(bytes -> loaded.put(file.id(), bytes));
                        return loaded;
                    }));
        }
        return stage.thenApply(Map::copyOf);
    }

    /** Deterministic cache key for one recent-file id (SHA-256 of the id value). */
    public static String key(final String recentFileIdValue) {
        try {
            return HexFormat.of()
                    .formatHex(MessageDigest.getInstance("SHA-256")
                            .digest(recentFileIdValue.getBytes(StandardCharsets.UTF_8)));
        } catch (java.security.NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    /** The relative cache path of the PNG for one recent-file id. */
    public static String imageRelativePath(final String recentFileIdValue) {
        return "recent-preview/images/" + key(recentFileIdValue) + ".png";
    }

    private static StoragePath path(final String value) {
        return new StoragePath(StorageRoot.CACHE, value);
    }

    /**
     * Validates the PNG signature, IHDR header (including CRC-32), and chunk framing (IDAT + IEND)
     * without decoding pixel data.
     *
     * @return {@code ((long) width << 32) | (height & 0xFFFFFFFFL)} when valid, or {@code -1L} otherwise
     */
    public static long parsePngDimensions(final byte[] value) {
        if (!isPng(value) || value.length < MIN_PNG_BYTES) {
            return -1L;
        }
        if (readInt(value, 8) != IHDR_LENGTH || readInt(value, 12) != CHUNK_IHDR) {
            return -1L;
        }
        final int width = readInt(value, 16);
        final int height = readInt(value, 20);
        if (width < 1 || height < 1) {
            return -1L;
        }
        final int bitDepth = value[24] & 0xFF;
        final int colorType = value[25] & 0xFF;
        final int compression = value[26] & 0xFF;
        final int filter = value[27] & 0xFF;
        final int interlace = value[28] & 0xFF;
        if (!isValidColorAndBitDepth(colorType, bitDepth)
                || compression != 0
                || filter != 0
                || (interlace != 0 && interlace != 1)) {
            return -1L;
        }
        if (readInt(value, 29) != crc32(value, 12, 17)) {
            return -1L;
        }
        boolean sawIdat = false;
        boolean sawIend = false;
        int offset = MIN_PNG_BYTES;
        while (offset < value.length) {
            if (value.length - offset < 12) {
                return -1L;
            }
            final int chunkLength = readInt(value, offset);
            if (chunkLength < 0 || chunkLength > value.length - offset - 12) {
                return -1L;
            }
            final int chunkType = readInt(value, offset + 4);
            if (chunkType == CHUNK_IDAT) {
                sawIdat = true;
            } else if (chunkType == CHUNK_IEND) {
                if (chunkLength != 0 || readInt(value, offset + 8) != IEND_CRC32) {
                    return -1L;
                }
                sawIend = true;
                break;
            }
            offset += 12 + chunkLength;
        }
        if (!sawIdat || !sawIend) {
            return -1L;
        }
        return ((long) width << 32) | (height & 0xFFFFFFFFL);
    }

    static boolean isReadablePng(final byte[] value, final int expectedWidth, final int expectedHeight) {
        final long dimensions = parsePngDimensions(value);
        if (dimensions < 0L) return false;
        final int width = (int) (dimensions >>> 32);
        final int height = (int) dimensions;
        return width <= MAX_THUMBNAIL_SIZE
                && height <= MAX_THUMBNAIL_SIZE
                && (expectedWidth < 0 || width == expectedWidth)
                && (expectedHeight < 0 || height == expectedHeight);
    }

    private static boolean isPng(final byte[] value) {
        if (value == null || value.length < PNG_SIGNATURE.length) return false;
        for (int index = 0; index < PNG_SIGNATURE.length; index++) {
            if (value[index] != PNG_SIGNATURE[index]) return false;
        }
        return true;
    }

    private static boolean isValidColorAndBitDepth(final int colorType, final int bitDepth) {
        return switch (colorType) {
            case 0 -> bitDepth == 1 || bitDepth == 2 || bitDepth == 4 || bitDepth == 8 || bitDepth == 16;
            case 2, 4, 6 -> bitDepth == 8 || bitDepth == 16;
            case 3 -> bitDepth == 1 || bitDepth == 2 || bitDepth == 4 || bitDepth == 8;
            default -> false;
        };
    }

    private static int readInt(final byte[] bytes, final int offset) {
        return ((bytes[offset] & 0xFF) << 24)
                | ((bytes[offset + 1] & 0xFF) << 16)
                | ((bytes[offset + 2] & 0xFF) << 8)
                | (bytes[offset + 3] & 0xFF);
    }

    private static int crc32(final byte[] bytes, final int offset, final int length) {
        int crc = 0xFFFFFFFF;
        final int end = offset + length;
        for (int index = offset; index < end; index++) {
            crc = CRC32_TABLE[(crc ^ bytes[index]) & 0xFF] ^ (crc >>> 8);
        }
        return crc ^ 0xFFFFFFFF;
    }

    private static int[] buildCrc32Table() {
        final int[] table = new int[256];
        for (int n = 0; n < 256; n++) {
            int c = n;
            for (int k = 0; k < 8; k++) {
                c = (c & 1) != 0 ? (0xEDB88320 ^ (c >>> 1)) : (c >>> 1);
            }
            table[n] = c;
        }
        return table;
    }

    /** No-path index entry: version, opaque id, display name, decoded dimensions. */
    private static String entry(final RecentFileSummary file, final ScreenshotImage image) {
        return "v2\n"
                + file.id().value() + "\n"
                + file.displayName() + "\n"
                + image.width() + "\n"
                + image.height() + "\n";
    }
}
