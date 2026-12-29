package dev.turboism.plugin.commandpalette.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.sdk.plugin.PluginLogger;
import dev.turboism.sdk.storage.PluginStorage;
import dev.turboism.sdk.storage.StorageReadResult;
import dev.turboism.sdk.storage.StorageWriteResult;
import dev.turboism.test.plugin.FakePluginContext;
import dev.turboism.test.storage.InMemoryPluginStorage;
import java.lang.reflect.Proxy;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

class RecentCommandStoreTest {

    private static PluginLogger testLogger() {
        return FakePluginContext.builder().build().logger();
    }

    @Test
    void persistsUpToEightRecentIdsAndSurvivesReload() throws Exception {
        final InMemoryPluginStorage storage = new InMemoryPluginStorage();
        final PluginLogger logger = testLogger();
        final RecentCommandStore writer = new RecentCommandStore(storage, logger);

        for (int i = 1; i <= 10; i++) {
            writer.record("cmd." + i).toCompletableFuture().get(5, TimeUnit.SECONDS);
        }
        // Re-running an older item promotes it to the top without duplicating.
        writer.record("cmd.5").toCompletableFuture().get(5, TimeUnit.SECONDS);

        final List<String> expected = List.of("cmd.5", "cmd.10", "cmd.9", "cmd.8", "cmd.7", "cmd.6", "cmd.4", "cmd.3");
        assertEquals(expected, writer.snapshot());

        // Simulate plugin reload with a fresh store reading from the same PluginStorage.
        final RecentCommandStore reloaded = new RecentCommandStore(storage, logger);
        assertTrue(reloaded.snapshot().isEmpty());
        final List<String> loaded = reloaded.loadAsync().toCompletableFuture().get(5, TimeUnit.SECONDS);
        assertEquals(expected, loaded);
        assertEquals(expected, reloaded.snapshot());
    }

    @Test
    void degradesCleanlyToInMemoryWhenStorageUnavailable() throws Exception {
        final PluginLogger logger = testLogger();
        final RecentCommandStore store = new RecentCommandStore(PluginStorage.unavailable(), logger);

        assertTrue(
                store.loadAsync().toCompletableFuture().get(5, TimeUnit.SECONDS).isEmpty());
        store.record("create.warp.handler").toCompletableFuture().get(5, TimeUnit.SECONDS);
        store.record("show.artmesh.point").toCompletableFuture().get(5, TimeUnit.SECONDS);

        assertEquals(List.of("show.artmesh.point", "create.warp.handler"), store.snapshot());
    }

    @Test
    void mergesInMemoryRecordsAheadOfDelayedAsyncLoad() throws Exception {
        final CompletableFuture<StorageReadResult<String>> pendingRead = new CompletableFuture<>();
        final PluginStorage delayedStorage = (PluginStorage) Proxy.newProxyInstance(
                PluginStorage.class.getClassLoader(),
                new Class<?>[] {PluginStorage.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "isAvailable" -> true;
                    case "readUtf8" -> pendingRead;
                    case "writeUtf8Atomic" ->
                        CompletableFuture.completedFuture(new StorageWriteResult(true, Optional.empty()));
                    default -> throw new UnsupportedOperationException(method.getName());
                });

        final RecentCommandStore store = new RecentCommandStore(delayedStorage, testLogger());
        final var loadFuture = store.loadAsync().toCompletableFuture();
        // Record a command before async load completes.
        store.record("copy").toCompletableFuture().get(5, TimeUnit.SECONDS);

        pendingRead.complete(new StorageReadResult<>(
                Optional.of("# turboism.command-palette.recent v1\nundo\ncopy\nsave\n"), Optional.empty(), false));
        final List<String> merged = loadFuture.get(5, TimeUnit.SECONDS);

        assertEquals(List.of("copy", "undo", "save"), merged);
        assertEquals(List.of("copy", "undo", "save"), store.snapshot());
    }
}
