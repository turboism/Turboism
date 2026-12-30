package dev.turboism.plugin.recentprojectboard;

import dev.turboism.plugin.recentprojectboard.service.PinnedProjectStore;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.sdk.storage.PluginStorage;
import dev.turboism.test.Stubs;
import dev.turboism.test.storage.InMemoryPluginStorage;
import java.util.List;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

final class PinnedProjectStoreTest {

    @Test
    void togglePersistsOrderAcrossSessionsAndUnpinsCleanly() throws Exception {
        final InMemoryPluginStorage storage = new InMemoryPluginStorage();
        final PinnedProjectStore writer = new PinnedProjectStore(storage, Stubs.noopLogger());

        assertTrue(writer.toggle("proj-a").toCompletableFuture().get(5, TimeUnit.SECONDS));
        assertTrue(writer.toggle("proj-b").toCompletableFuture().get(5, TimeUnit.SECONDS));
        assertEquals(List.of("proj-b", "proj-a"), writer.snapshot());
        assertTrue(writer.isPinned("proj-a"));
        assertTrue(writer.isPinned("proj-b"));

        final PinnedProjectStore reader = new PinnedProjectStore(storage, Stubs.noopLogger());
        final List<String> loaded = reader.loadAsync().toCompletableFuture().get(5, TimeUnit.SECONDS);
        assertEquals(List.of("proj-b", "proj-a"), loaded);

        assertFalse(reader.toggle("proj-b").toCompletableFuture().get(5, TimeUnit.SECONDS));
        assertEquals(List.of("proj-a"), reader.snapshot());

        final PinnedProjectStore reopened = new PinnedProjectStore(storage, Stubs.noopLogger());
        assertEquals(
                List.of("proj-a"), reopened.loadAsync().toCompletableFuture().get(5, TimeUnit.SECONDS));
    }

    @Test
    void missingCountAndPruneMissingRemoveOnlyUnavailableIds() throws Exception {
        final InMemoryPluginStorage storage = new InMemoryPluginStorage();
        final PinnedProjectStore store = new PinnedProjectStore(storage, Stubs.noopLogger());

        store.toggle("live-1").toCompletableFuture().get(5, TimeUnit.SECONDS);
        store.toggle("stale-1").toCompletableFuture().get(5, TimeUnit.SECONDS);
        store.toggle("stale-2").toCompletableFuture().get(5, TimeUnit.SECONDS);

        assertEquals(2, store.missingCount(Set.of("live-1", "other")));
        assertEquals(
                2,
                store.pruneMissing(Set.of("live-1", "other"))
                        .toCompletableFuture()
                        .get(5, TimeUnit.SECONDS));
        assertEquals(List.of("live-1"), store.snapshot());
        assertEquals(0, store.missingCount(Set.of("live-1")));

        final PinnedProjectStore reloaded = new PinnedProjectStore(storage, Stubs.noopLogger());
        assertEquals(
                List.of("live-1"), reloaded.loadAsync().toCompletableFuture().get(5, TimeUnit.SECONDS));
    }

    @Test
    void unavailableStorageDegradesToInMemorySessionPins() throws Exception {
        final PinnedProjectStore store = new PinnedProjectStore(PluginStorage.unavailable(), Stubs.noopLogger());

        assertEquals(List.of(), store.loadAsync().toCompletableFuture().get(5, TimeUnit.SECONDS));
        assertTrue(store.toggle("mem-1").toCompletableFuture().get(5, TimeUnit.SECONDS));
        assertTrue(store.isPinned("mem-1"));
        assertFalse(store.toggle("mem-1").toCompletableFuture().get(5, TimeUnit.SECONDS));
        assertFalse(store.isPinned("mem-1"));
    }
}
