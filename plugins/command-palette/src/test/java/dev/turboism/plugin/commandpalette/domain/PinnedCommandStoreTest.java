package dev.turboism.plugin.commandpalette.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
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

class PinnedCommandStoreTest {

    private static PluginLogger testLogger() {
        return FakePluginContext.builder().build().logger();
    }

    @Test
    void togglesPinsAndPersistsAcrossReload() throws Exception {
        final InMemoryPluginStorage storage = new InMemoryPluginStorage();
        final PluginLogger logger = testLogger();
        final PinnedCommandStore writer = new PinnedCommandStore(storage, logger);

        assertTrue(writer.toggle("turboism.core.settings.open")
                .toCompletableFuture()
                .get(5, TimeUnit.SECONDS));
        assertTrue(writer.toggle("turboism.core.keybindings.open")
                .toCompletableFuture()
                .get(5, TimeUnit.SECONDS));
        assertTrue(writer.isPinned("turboism.core.settings.open"));
        assertTrue(writer.isPinned("turboism.core.keybindings.open"));
        assertEquals(List.of("turboism.core.keybindings.open", "turboism.core.settings.open"), writer.snapshot());

        // Toggle again unpins
        assertFalse(writer.toggle("turboism.core.settings.open")
                .toCompletableFuture()
                .get(5, TimeUnit.SECONDS));
        assertFalse(writer.isPinned("turboism.core.settings.open"));
        assertEquals(List.of("turboism.core.keybindings.open"), writer.snapshot());

        // Reload in a fresh store backed by the same storage
        final PinnedCommandStore reloaded = new PinnedCommandStore(storage, logger);
        assertTrue(reloaded.snapshot().isEmpty());
        final List<String> loaded = reloaded.loadAsync().toCompletableFuture().get(5, TimeUnit.SECONDS);
        assertEquals(List.of("turboism.core.keybindings.open"), loaded);
        assertTrue(reloaded.isPinned("turboism.core.keybindings.open"));
    }

    @Test
    void enforcesMaxPinnedCap() throws Exception {
        final InMemoryPluginStorage storage = new InMemoryPluginStorage();
        final PinnedCommandStore store = new PinnedCommandStore(storage, testLogger());

        for (int i = 1; i <= PinnedCommandStore.MAX_PINNED + 4; i++) {
            assertTrue(store.toggle("cmd." + i).toCompletableFuture().get(5, TimeUnit.SECONDS));
        }

        assertEquals(PinnedCommandStore.MAX_PINNED, store.snapshot().size());
        assertEquals(
                "cmd." + (PinnedCommandStore.MAX_PINNED + 4), store.snapshot().get(0));
        assertFalse(store.isPinned("cmd.1"));
    }

    @Test
    void degradesCleanlyToInMemoryWhenStorageUnavailable() throws Exception {
        final PinnedCommandStore store = new PinnedCommandStore(PluginStorage.unavailable(), testLogger());

        assertTrue(
                store.loadAsync().toCompletableFuture().get(5, TimeUnit.SECONDS).isEmpty());
        assertTrue(store.toggle("turboism.core.logs.open").toCompletableFuture().get(5, TimeUnit.SECONDS));
        assertTrue(store.isPinned("turboism.core.logs.open"));
        assertEquals(List.of("turboism.core.logs.open"), store.snapshot());

        assertFalse(
                store.toggle("turboism.core.logs.open").toCompletableFuture().get(5, TimeUnit.SECONDS));
        assertTrue(store.snapshot().isEmpty());
    }

    @Test
    void mergesInMemoryPinsAndRespectsUnpinsAheadOfDelayedAsyncLoad() throws Exception {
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

        final PinnedCommandStore store = new PinnedCommandStore(delayedStorage, testLogger());
        final var loadFuture = store.loadAsync().toCompletableFuture();
        // Pin one command and explicitly pin+unpin another before async load finishes
        store.toggle("copy").toCompletableFuture().get(5, TimeUnit.SECONDS);
        store.toggle("undo").toCompletableFuture().get(5, TimeUnit.SECONDS);
        store.toggle("undo").toCompletableFuture().get(5, TimeUnit.SECONDS);

        pendingRead.complete(new StorageReadResult<>(
                Optional.of("# turboism.command-palette.pinned v1\nundo\ncopy\nsave\n"), Optional.empty(), false));
        final List<String> merged = loadFuture.get(5, TimeUnit.SECONDS);

        assertEquals(List.of("copy", "save"), merged);
        assertFalse(store.isPinned("undo"));
    }
}
