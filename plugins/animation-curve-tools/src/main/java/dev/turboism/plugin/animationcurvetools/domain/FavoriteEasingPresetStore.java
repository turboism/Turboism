package dev.turboism.plugin.animationcurvetools.domain;

import dev.turboism.sdk.cubism.model.AnimationEasingPreset;
import dev.turboism.sdk.plugin.PluginLogger;
import dev.turboism.sdk.storage.PluginStorage;
import dev.turboism.sdk.storage.StorageErrorCode;
import dev.turboism.sdk.storage.StoragePath;
import dev.turboism.sdk.storage.StorageReadResult;
import dev.turboism.sdk.storage.StorageRoot;
import dev.turboism.sdk.storage.StorageWriteResult;
import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;

/**
 * Persists user-starred favorite {@link AnimationEasingPreset} entries asynchronously via
 * {@link PluginStorage} ({@link StorageRoot#STATE}). Degrades cleanly to in-memory favorites when
 * plugin storage is unavailable.
 */
public final class FavoriteEasingPresetStore {

    /** Maximum number of favorite easing presets retained. */
    public static final int MAX_FAVORITES = AnimationEasingPreset.values().length;

    /** Plugin storage path storing serialized favorite easing preset names. */
    public static final StoragePath STORAGE_PATH = new StoragePath(StorageRoot.STATE, "favorite-easing-presets.txt");

    private static final String FORMAT_HEADER = "# turboism.animation-curve-tools.favorites v1";
    private static final int MAX_BYTES = 16 * 1024;

    private final PluginStorage storage;
    private final PluginLogger logger;
    private final Object lock = new Object();
    private final List<AnimationEasingPreset> favorites = new ArrayList<>();
    private final Set<AnimationEasingPreset> removedPresets = EnumSet.noneOf(AnimationEasingPreset.class);
    private CompletionStage<Void> writeTail = CompletableFuture.completedStage(null);

    /**
     * Creates a favorite preset store backed by {@code storage} (may be {@code null} for pure
     * in-memory operation).
     *
     * @param storage optional plugin storage handle
     * @param logger optional plugin logger for I/O warnings
     */
    public FavoriteEasingPresetStore(final PluginStorage storage, final PluginLogger logger) {
        this.storage = storage;
        this.logger = logger;
    }

    /**
     * Returns an immutable snapshot of favorite easing presets, most recently starred first.
     * Never blocks on I/O.
     *
     * @return immutable list of favorite presets
     */
    public List<AnimationEasingPreset> snapshot() {
        synchronized (lock) {
            return List.copyOf(favorites);
        }
    }

    /**
     * Returns whether {@code preset} is currently marked as a favorite. Never blocks on I/O.
     *
     * @param preset easing preset to check
     * @return {@code true} if starred
     */
    public boolean isFavorite(final AnimationEasingPreset preset) {
        if (preset == null) {
            return false;
        }
        synchronized (lock) {
            return favorites.contains(preset);
        }
    }

    /**
     * Loads persisted favorite presets asynchronously and merges them behind any presets already
     * starred in memory during this session, respecting any presets explicitly unstarred before
     * load completed.
     *
     * @return stage completing with the merged immutable list of favorite presets
     */
    public CompletionStage<List<AnimationEasingPreset>> loadAsync() {
        if (storage == null || !storage.isAvailable()) {
            return CompletableFuture.completedStage(snapshot());
        }
        final CompletionStage<StorageReadResult<String>> read;
        try {
            read = storage.readUtf8(STORAGE_PATH, MAX_BYTES);
        } catch (RuntimeException failure) {
            warn("Animation Curve Tools could not load favorite presets: " + failure.getMessage());
            return CompletableFuture.completedStage(snapshot());
        }
        if (read == null) {
            return CompletableFuture.completedStage(snapshot());
        }
        return read.handle((result, failure) -> {
            if (failure != null) {
                warn("Animation Curve Tools could not load favorite presets: " + failure.getMessage());
                return snapshot();
            }
            if (result == null) {
                return snapshot();
            }
            if (result.error().isPresent()) {
                if (result.error().get().code() != StorageErrorCode.NOT_FOUND) {
                    warn("Animation Curve Tools could not load favorite presets: "
                            + result.error().get().message());
                }
                return snapshot();
            }
            final List<AnimationEasingPreset> loaded = parse(result.value().orElse(""));
            synchronized (lock) {
                final Set<AnimationEasingPreset> merged = new LinkedHashSet<>(favorites);
                for (final AnimationEasingPreset preset : loaded) {
                    if (merged.size() >= MAX_FAVORITES) {
                        break;
                    }
                    if (!removedPresets.contains(preset)) {
                        merged.add(preset);
                    }
                }
                favorites.clear();
                favorites.addAll(merged);
                return List.copyOf(favorites);
            }
        });
    }

    /**
     * Toggles the favorite state of {@code preset} in memory immediately and persists the updated
     * list asynchronously when storage is available.
     *
     * @param preset easing preset to toggle
     * @return stage completing with {@code true} if now favorited, or {@code false} if removed
     */
    public CompletionStage<Boolean> toggle(final AnimationEasingPreset preset) {
        Objects.requireNonNull(preset, "preset");
        final boolean nowFavorite;
        final String serialized;
        synchronized (lock) {
            if (favorites.remove(preset)) {
                removedPresets.add(preset);
                nowFavorite = false;
            } else {
                removedPresets.remove(preset);
                favorites.add(0, preset);
                while (favorites.size() > MAX_FAVORITES) {
                    favorites.remove(favorites.size() - 1);
                }
                nowFavorite = true;
            }
            if (storage == null || !storage.isAvailable()) {
                return CompletableFuture.completedStage(nowFavorite);
            }
            serialized = serialize(favorites);
            final CompletionStage<Void> next =
                    writeTail.handle((ignored, err) -> null).thenCompose(ignored -> writeAsync(serialized));
            writeTail = next;
            return next.thenApply(ignored -> nowFavorite);
        }
    }

    private CompletionStage<Void> writeAsync(final String content) {
        final CompletionStage<StorageWriteResult> write;
        try {
            write = storage.writeUtf8Atomic(STORAGE_PATH, content);
        } catch (RuntimeException failure) {
            warn("Animation Curve Tools could not persist favorite presets: " + failure.getMessage());
            return CompletableFuture.completedStage(null);
        }
        if (write == null) {
            return CompletableFuture.completedStage(null);
        }
        return write.handle((result, failure) -> {
            if (failure != null) {
                warn("Animation Curve Tools could not persist favorite presets: " + failure.getMessage());
            } else if (result != null && result.error().isPresent()) {
                warn("Animation Curve Tools could not persist favorite presets: "
                        + result.error().get().message());
            }
            return null;
        });
    }

    private void warn(final String message) {
        if (logger != null) {
            logger.warn(message);
        }
    }

    /**
     * Parses serialized favorite preset names, ignoring comments, blank lines, and unknown enum
     * tokens.
     *
     * @param content raw UTF-8 file content
     * @return deduplicated immutable list of valid {@link AnimationEasingPreset} values
     */
    public static List<AnimationEasingPreset> parse(final String content) {
        if (content == null || content.isBlank()) {
            return List.of();
        }
        final Set<AnimationEasingPreset> parsed = new LinkedHashSet<>();
        for (final String rawLine : content.split("\\R")) {
            final String line = rawLine.trim();
            if (line.isEmpty() || line.startsWith("#")) {
                continue;
            }
            try {
                parsed.add(AnimationEasingPreset.valueOf(line));
            } catch (IllegalArgumentException ignored) {
                // Ignore unknown or legacy tokens cleanly.
            }
            if (parsed.size() >= MAX_FAVORITES) {
                break;
            }
        }
        return List.copyOf(parsed);
    }

    /**
     * Serializes favorite easing presets into the versioned line-delimited storage format.
     *
     * @param presets favorite easing presets to serialize
     * @return formatted UTF-8 text
     */
    public static String serialize(final Collection<AnimationEasingPreset> presets) {
        final StringBuilder out = new StringBuilder(FORMAT_HEADER).append('\n');
        int count = 0;
        for (final AnimationEasingPreset preset : presets) {
            if (preset == null) {
                continue;
            }
            out.append(preset.name()).append('\n');
            if (++count >= MAX_FAVORITES) {
                break;
            }
        }
        return out.toString();
    }
}
