package dev.turboism.plugin.recentprojectboard.service;

import dev.turboism.sdk.plugin.PluginLogger;
import dev.turboism.sdk.storage.PluginStorage;
import dev.turboism.sdk.storage.StorageErrorCode;
import dev.turboism.sdk.storage.StoragePath;
import dev.turboism.sdk.storage.StorageReadResult;
import dev.turboism.sdk.storage.StorageRoot;
import dev.turboism.sdk.storage.StorageWriteResult;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;

/**
 * Persists up to {@link #MAX_PINNED} user-pinned recent project IDs asynchronously via
 * {@link PluginStorage}. Degrades cleanly to in-memory session storage when storage is
 * unavailable.
 */
public final class PinnedProjectStore {

    /** Maximum number of pinned recent project identifiers retained. */
    public static final int MAX_PINNED = 64;

    /** Relative storage path used to persist pinned project identifiers. */
    public static final StoragePath STORAGE_PATH = new StoragePath(StorageRoot.DATA, "recent-project-board/pinned.txt");

    private static final String FORMAT_HEADER = "# turboism.recent-project-board.pinned v1";
    private static final int MAX_BYTES = 32 * 1024;

    private final PluginStorage storage;
    private final PluginLogger logger;
    private final Object lock = new Object();
    private final List<String> pinnedIds = new ArrayList<>();
    private final Set<String> removedIds = new HashSet<>();
    private CompletionStage<Void> writeTail = CompletableFuture.completedStage(null);

    /**
     * Creates a pinned project store backed by the given storage and logger.
     *
     * @param storage plugin storage service
     * @param logger plugin logger
     */
    public PinnedProjectStore(final PluginStorage storage, final PluginLogger logger) {
        this.storage = Objects.requireNonNull(storage, "storage");
        this.logger = Objects.requireNonNull(logger, "logger");
    }

    /**
     * Returns an immutable snapshot of pinned project IDs, most recently pinned first.
     *
     * @return immutable list of pinned project IDs
     */
    public List<String> snapshot() {
        synchronized (lock) {
            return List.copyOf(pinnedIds);
        }
    }

    /**
     * Returns whether {@code id} is currently pinned. Never blocks on I/O.
     *
     * @param id project identifier to check
     * @return {@code true} if pinned
     */
    public boolean isPinned(final String id) {
        if (id == null || id.isBlank()) {
            return false;
        }
        final String trimmed = id.trim();
        synchronized (lock) {
            return pinnedIds.contains(trimmed);
        }
    }

    /**
     * Returns how many persisted pinned IDs are absent from {@code availableIds}.
     *
     * @param availableIds set of currently available project IDs
     * @return count of pinned IDs not present in {@code availableIds}
     */
    public int missingCount(final Set<String> availableIds) {
        Objects.requireNonNull(availableIds, "availableIds");
        synchronized (lock) {
            int missing = 0;
            for (final String id : pinnedIds) {
                if (!availableIds.contains(id)) {
                    missing++;
                }
            }
            return missing;
        }
    }

    /**
     * Loads persisted pinned project IDs asynchronously and merges them behind any IDs already
     * pinned in memory during this session, respecting any IDs explicitly unpinned before load
     * completed.
     *
     * @return completion stage yielding the merged immutable list of pinned project IDs
     */
    public CompletionStage<List<String>> loadAsync() {
        if (!storage.isAvailable()) {
            return CompletableFuture.completedStage(snapshot());
        }
        final CompletionStage<StorageReadResult<String>> read;
        try {
            read = storage.readUtf8(STORAGE_PATH, MAX_BYTES);
        } catch (RuntimeException failure) {
            logger.warn("Recent project board could not load pinned projects: " + failure.getMessage());
            return CompletableFuture.completedStage(snapshot());
        }
        if (read == null) {
            return CompletableFuture.completedStage(snapshot());
        }
        return read.handle((result, failure) -> {
            if (failure != null) {
                logger.warn("Recent project board could not load pinned projects: " + failure.getMessage());
                return snapshot();
            }
            if (result == null) {
                return snapshot();
            }
            if (result.error().isPresent()) {
                if (result.error().get().code() != StorageErrorCode.NOT_FOUND) {
                    logger.warn("Recent project board could not load pinned projects: "
                            + result.error().get().message());
                }
                return snapshot();
            }
            final List<String> loaded = parse(result.value().orElse(""));
            synchronized (lock) {
                final Set<String> merged = new LinkedHashSet<>(pinnedIds);
                for (final String id : loaded) {
                    if (merged.size() >= MAX_PINNED) {
                        break;
                    }
                    if (!removedIds.contains(id)) {
                        merged.add(id);
                    }
                }
                pinnedIds.clear();
                pinnedIds.addAll(merged);
                return List.copyOf(pinnedIds);
            }
        });
    }

    /**
     * Toggles the pinned state of {@code id} in memory immediately and persists asynchronously
     * when storage is available. Completes with {@code true} if now pinned, {@code false} if
     * unpinned or blank.
     *
     * @param id project identifier to toggle
     * @return completion stage yielding {@code true} if now pinned, {@code false} otherwise
     */
    public CompletionStage<Boolean> toggle(final String id) {
        if (id == null || id.isBlank()) {
            return CompletableFuture.completedStage(false);
        }
        final String trimmed = id.trim();
        final boolean nowPinned;
        synchronized (lock) {
            if (pinnedIds.remove(trimmed)) {
                removedIds.add(trimmed);
                nowPinned = false;
            } else {
                removedIds.remove(trimmed);
                pinnedIds.add(0, trimmed);
                while (pinnedIds.size() > MAX_PINNED) {
                    pinnedIds.remove(pinnedIds.size() - 1);
                }
                nowPinned = true;
            }
            return persistLocked().thenApply(ignored -> nowPinned);
        }
    }

    /**
     * Removes all pinned project IDs not present in {@code availableIds} and persists the cleaned
     * list asynchronously. Completes with the number of removed IDs.
     *
     * @param availableIds set of currently available project IDs
     * @return completion stage yielding the number of removed pinned IDs
     */
    public CompletionStage<Integer> pruneMissing(final Set<String> availableIds) {
        Objects.requireNonNull(availableIds, "availableIds");
        synchronized (lock) {
            final List<String> removed = new ArrayList<>();
            for (final String id : pinnedIds) {
                if (!availableIds.contains(id)) {
                    removed.add(id);
                }
            }
            if (removed.isEmpty()) {
                return CompletableFuture.completedStage(0);
            }
            pinnedIds.removeAll(removed);
            removedIds.addAll(removed);
            final int count = removed.size();
            return persistLocked().thenApply(ignored -> count);
        }
    }

    private CompletionStage<Void> persistLocked() {
        if (!storage.isAvailable()) {
            return CompletableFuture.completedStage(null);
        }
        final String serialized = serialize(pinnedIds);
        final CompletionStage<Void> next =
                writeTail.handle((ignored, err) -> null).thenCompose(ignored -> writeAsync(serialized));
        writeTail = next;
        return next;
    }

    private CompletionStage<Void> writeAsync(final String content) {
        final CompletionStage<StorageWriteResult> write;
        try {
            write = storage.writeUtf8Atomic(STORAGE_PATH, content);
        } catch (RuntimeException failure) {
            logger.warn("Recent project board could not persist pinned projects: " + failure.getMessage());
            return CompletableFuture.completedStage(null);
        }
        if (write == null) {
            return CompletableFuture.completedStage(null);
        }
        return write.handle((result, failure) -> {
            if (failure != null) {
                logger.warn("Recent project board could not persist pinned projects: " + failure.getMessage());
            } else if (result != null && result.error().isPresent()) {
                logger.warn("Recent project board could not persist pinned projects: "
                        + result.error().get().message());
            }
            return null;
        });
    }

    /**
     * Parses serialized pinned project content into an immutable list of IDs.
     *
     * @param content raw text content to parse
     * @return parsed pinned project IDs
     */
    public static List<String> parse(final String content) {
        if (content == null || content.isBlank()) {
            return List.of();
        }
        final Set<String> parsed = new LinkedHashSet<>();
        for (final String rawLine : content.split("\\R")) {
            final String line = rawLine.trim();
            if (line.isEmpty() || line.startsWith("#")) {
                continue;
            }
            parsed.add(line);
            if (parsed.size() >= MAX_PINNED) {
                break;
            }
        }
        return List.copyOf(parsed);
    }

    /**
     * Serializes a list of pinned project IDs into the storage text format.
     *
     * @param ids pinned project IDs to serialize
     * @return serialized text representation
     */
    public static String serialize(final List<String> ids) {
        final StringBuilder out = new StringBuilder(FORMAT_HEADER).append('\n');
        int count = 0;
        for (final String id : ids) {
            if (id == null || id.isBlank()) {
                continue;
            }
            out.append(id.trim()).append('\n');
            if (++count >= MAX_PINNED) {
                break;
            }
        }
        return out.toString();
    }
}
