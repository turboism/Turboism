package dev.turboism.plugin.commandpalette.domain;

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
 * Persists up to {@link #MAX_PINNED} user-pinned favorite command or action IDs asynchronously
 * via {@link PluginStorage}. Degrades cleanly to in-memory pins when storage is unavailable.
 */
public final class PinnedCommandStore {

    /** Maximum number of pinned command or action identifiers retained. */
    public static final int MAX_PINNED = 16;
    /** Plugin storage path storing serialized pinned command identifiers. */
    public static final StoragePath STORAGE_PATH = new StoragePath(StorageRoot.STATE, "pinned-commands.txt");

    private static final String FORMAT_HEADER = "# turboism.command-palette.pinned v1";
    private static final int MAX_BYTES = 16 * 1024;

    private final PluginStorage storage;
    private final PluginLogger logger;
    private final Object lock = new Object();
    private final List<String> pinnedIds = new ArrayList<>();
    private final Set<String> removedIds = new HashSet<>();
    private CompletionStage<Void> writeTail = CompletableFuture.completedStage(null);

    /**
     * Creates a pinned-command store backed by {@code storage}.
     *
     * @param storage plugin storage handle
     * @param logger plugin logger for I/O warnings
     */
    public PinnedCommandStore(final PluginStorage storage, final PluginLogger logger) {
        this.storage = Objects.requireNonNull(storage, "storage");
        this.logger = Objects.requireNonNull(logger, "logger");
    }

    /**
     * Returns an immutable snapshot of pinned IDs, most recently pinned first. Never blocks on I/O.
     *
     * @return immutable list of pinned command identifiers
     */
    public List<String> snapshot() {
        synchronized (lock) {
            return List.copyOf(pinnedIds);
        }
    }

    /**
     * Returns whether {@code id} is currently pinned. Never blocks on I/O.
     *
     * @param id command or action identifier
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
     * Loads persisted pinned IDs asynchronously and merges them behind any IDs already pinned
     * in memory during this session, respecting any IDs explicitly unpinned before load finished.
     *
     * @return stage completing with the merged immutable list of pinned IDs
     */
    public CompletionStage<List<String>> loadAsync() {
        if (!storage.isAvailable()) {
            return CompletableFuture.completedStage(snapshot());
        }
        final CompletionStage<StorageReadResult<String>> read;
        try {
            read = storage.readUtf8(STORAGE_PATH, MAX_BYTES);
        } catch (RuntimeException failure) {
            logger.warn("Command Palette could not load pinned commands: " + failure.getMessage());
            return CompletableFuture.completedStage(snapshot());
        }
        if (read == null) {
            return CompletableFuture.completedStage(snapshot());
        }
        return read.handle((result, failure) -> {
            if (failure != null) {
                logger.warn("Command Palette could not load pinned commands: " + failure.getMessage());
                return snapshot();
            }
            if (result == null) {
                return snapshot();
            }
            if (result.error().isPresent()) {
                if (result.error().get().code() != StorageErrorCode.NOT_FOUND) {
                    logger.warn("Command Palette could not load pinned commands: "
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
     * Toggles the pinned state of {@code id} in memory immediately and persists the updated list
     * asynchronously when storage is available.
     *
     * @param id command or action identifier
     * @return stage completing with {@code true} if {@code id} is now pinned, or {@code false} if unpinned or blank
     */
    public CompletionStage<Boolean> toggle(final String id) {
        if (id == null || id.isBlank()) {
            return CompletableFuture.completedStage(false);
        }
        final String trimmed = id.trim();
        final boolean nowPinned;
        final String serialized;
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
            if (!storage.isAvailable()) {
                return CompletableFuture.completedStage(nowPinned);
            }
            serialized = serialize(pinnedIds);
            final CompletionStage<Void> next =
                    writeTail.handle((ignored, err) -> null).thenCompose(ignored -> writeAsync(serialized));
            writeTail = next;
            return next.thenApply(ignored -> nowPinned);
        }
    }

    private CompletionStage<Void> writeAsync(final String content) {
        final CompletionStage<StorageWriteResult> write;
        try {
            write = storage.writeUtf8Atomic(STORAGE_PATH, content);
        } catch (RuntimeException failure) {
            logger.warn("Command Palette could not persist pinned commands: " + failure.getMessage());
            return CompletableFuture.completedStage(null);
        }
        if (write == null) {
            return CompletableFuture.completedStage(null);
        }
        return write.handle((result, failure) -> {
            if (failure != null) {
                logger.warn("Command Palette could not persist pinned commands: " + failure.getMessage());
            } else if (result != null && result.error().isPresent()) {
                logger.warn("Command Palette could not persist pinned commands: "
                        + result.error().get().message());
            }
            return null;
        });
    }

    /**
     * Parses a serialized pinned-commands file into a deduplicated list capped at {@link #MAX_PINNED}.
     *
     * @param content raw UTF-8 file content
     * @return immutable list of parsed command identifiers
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
     * Serializes pinned command identifiers into the line-delimited storage format.
     *
     * @param ids pinned command identifiers to serialize
     * @return formatted file text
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
