package dev.turboism.plugin.animationcurvetools.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.sdk.cubism.model.AnimationEasingPreset;
import dev.turboism.sdk.storage.PluginStorage;
import dev.turboism.sdk.storage.StorageError;
import dev.turboism.sdk.storage.StorageErrorCode;
import dev.turboism.sdk.storage.StoragePath;
import dev.turboism.sdk.storage.StorageReadResult;
import dev.turboism.sdk.storage.StorageWriteResult;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

final class FavoriteEasingPresetStoreTest {

    @Test
    void persistsAndRestoresFavoritesAcrossSessions() throws Exception {
        final InMemoryStorage storage = new InMemoryStorage(true);
        final FavoriteEasingPresetStore first = new FavoriteEasingPresetStore(storage, null);

        assertTrue(first.toggle(AnimationEasingPreset.CUBIC_IN_OUT)
                .toCompletableFuture()
                .get(5, TimeUnit.SECONDS));
        assertTrue(first.toggle(AnimationEasingPreset.QUAD_OUT)
                .toCompletableFuture()
                .get(5, TimeUnit.SECONDS));
        assertEquals(List.of(AnimationEasingPreset.QUAD_OUT, AnimationEasingPreset.CUBIC_IN_OUT), first.snapshot());

        // Simulate restart with a new store reading from the same PluginStorage
        final FavoriteEasingPresetStore reloaded = new FavoriteEasingPresetStore(storage, null);
        final List<AnimationEasingPreset> loaded =
                reloaded.loadAsync().toCompletableFuture().get(5, TimeUnit.SECONDS);
        assertEquals(List.of(AnimationEasingPreset.QUAD_OUT, AnimationEasingPreset.CUBIC_IN_OUT), loaded);
        assertTrue(reloaded.isFavorite(AnimationEasingPreset.CUBIC_IN_OUT));

        // Unstar and verify persistence
        assertFalse(reloaded.toggle(AnimationEasingPreset.QUAD_OUT)
                .toCompletableFuture()
                .get(5, TimeUnit.SECONDS));
        assertEquals(List.of(AnimationEasingPreset.CUBIC_IN_OUT), reloaded.snapshot());
    }

    @Test
    void degradesGracefullyToInMemoryWhenStorageUnavailable() throws Exception {
        final InMemoryStorage unavailable = new InMemoryStorage(false);
        final FavoriteEasingPresetStore store = new FavoriteEasingPresetStore(unavailable, null);

        assertEquals(List.of(), store.loadAsync().toCompletableFuture().get(5, TimeUnit.SECONDS));
        assertTrue(store.toggle(AnimationEasingPreset.EXPO_OUT)
                .toCompletableFuture()
                .get(5, TimeUnit.SECONDS));
        assertTrue(store.isFavorite(AnimationEasingPreset.EXPO_OUT));
        assertEquals(List.of(AnimationEasingPreset.EXPO_OUT), store.snapshot());
    }

    @Test
    void parseIgnoresCommentsBlankLinesDuplicatesAndUnknownTokens() {
        final String raw = """
                # turboism.animation-curve-tools.favorites v1

                CUBIC_IN_OUT
                UNKNOWN_PRESET_NAME
                SINE_OUT
                CUBIC_IN_OUT
                """;
        assertEquals(
                List.of(AnimationEasingPreset.CUBIC_IN_OUT, AnimationEasingPreset.SINE_OUT),
                FavoriteEasingPresetStore.parse(raw));
    }

    private static final class InMemoryStorage implements PluginStorage {
        private final boolean available;
        private final Map<StoragePath, String> files = new ConcurrentHashMap<>();

        private InMemoryStorage(final boolean available) {
            this.available = available;
        }

        @Override
        public boolean isAvailable() {
            return available;
        }

        @Override
        public CompletionStage<StorageReadResult<String>> readUtf8(final StoragePath path, final int maxBytes) {
            final String content = files.get(path);
            if (content == null) {
                return CompletableFuture.completedStage(new StorageReadResult<>(
                        Optional.empty(),
                        Optional.of(new StorageError(StorageErrorCode.NOT_FOUND, "not found", path)),
                        false));
            }
            return CompletableFuture.completedStage(
                    new StorageReadResult<>(Optional.of(content), Optional.empty(), false));
        }

        @Override
        public CompletionStage<StorageWriteResult> writeUtf8Atomic(final StoragePath path, final String content) {
            files.put(path, content);
            return CompletableFuture.completedStage(new StorageWriteResult(true, Optional.empty()));
        }

        @Override
        public CompletionStage<StorageReadResult<byte[]>> readBytes(final StoragePath path, final int maxBytes) {
            throw new UnsupportedOperationException("not needed");
        }

        @Override
        public CompletionStage<StorageWriteResult> writeBytesAtomic(final StoragePath path, final byte[] content) {
            throw new UnsupportedOperationException("not needed");
        }

        @Override
        public CompletionStage<dev.turboism.sdk.storage.StorageListResult> list(
                final StoragePath directory, final int maxEntries) {
            throw new UnsupportedOperationException("not needed");
        }

        @Override
        public CompletionStage<dev.turboism.sdk.storage.StorageMutationResult> copy(
                final StoragePath source, final StoragePath target, final boolean replaceExisting) {
            throw new UnsupportedOperationException("not needed");
        }

        @Override
        public CompletionStage<dev.turboism.sdk.storage.StorageMutationResult> moveAtomic(
                final StoragePath source, final StoragePath target, final boolean replaceExisting) {
            throw new UnsupportedOperationException("not needed");
        }

        @Override
        public CompletionStage<dev.turboism.sdk.storage.StorageMutationResult> delete(
                final StoragePath path, final boolean recursive) {
            final boolean removed = files.remove(path) != null;
            return CompletableFuture.completedStage(
                    new dev.turboism.sdk.storage.StorageMutationResult(removed, Optional.empty()));
        }
    }
}
