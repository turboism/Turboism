package dev.turboism.plugin.modelingguide;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.sdk.storage.StoragePath;
import dev.turboism.sdk.storage.StorageRoot;
import dev.turboism.test.plugin.RecordingPluginLogger;
import dev.turboism.test.storage.InMemoryPluginStorage;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

final class GuideAngleStoreTest {

    @Test
    void roundTripsAnglesPerModel() throws Exception {
        final InMemoryPluginStorage storage = new InMemoryPluginStorage();
        final RecordingPluginLogger logger = new RecordingPluginLogger();
        final GuideAngleStore store = new GuideAngleStore(storage, logger);
        final Map<String, Float> angles = Map.of("guide-a", 32.5f, "guide-b", 120.0f);

        assertTrue(store.save("model-1", angles).toCompletableFuture().get(5, TimeUnit.SECONDS));
        final Map<String, Float> loaded =
                store.load("model-1").toCompletableFuture().get(5, TimeUnit.SECONDS);
        assertEquals(angles, loaded);
        assertTrue(logger.messages().isEmpty());
    }

    @Test
    void rejectsMalformedForeignAndFutureDocuments() throws Exception {
        final InMemoryPluginStorage storage = new InMemoryPluginStorage();
        final RecordingPluginLogger logger = new RecordingPluginLogger();
        final GuideAngleStore store = new GuideAngleStore(storage, logger);
        final StoragePath path = GuideAngleStore.storagePathFor("model-2");

        storage.seed(path, "{broken");
        assertTrue(store.load("model-2")
                .toCompletableFuture()
                .get(5, TimeUnit.SECONDS)
                .isEmpty());

        storage.seed(path, GuideAngleStore.serialize("another-model", Map.of("g", 45f)));
        assertTrue(store.load("model-2")
                .toCompletableFuture()
                .get(5, TimeUnit.SECONDS)
                .isEmpty());

        storage.seed(path, "{\"schemaVersion\":99,\"modelId\":\"model-2\",\"angles\":{\"g\":45}}");
        assertTrue(store.load("model-2")
                .toCompletableFuture()
                .get(5, TimeUnit.SECONDS)
                .isEmpty());
        assertFalse(logger.messages().isEmpty());
    }

    @Test
    void storagePathIsModelScopedAndDeterministic() {
        final StoragePath first = GuideAngleStore.storagePathFor("model-guid");
        final StoragePath second = GuideAngleStore.storagePathFor("model-guid");
        final StoragePath other = GuideAngleStore.storagePathFor("other-guid");
        assertEquals(first, second);
        assertFalse(first.equals(other));
        assertEquals(StorageRoot.DATA, first.root());
        assertTrue(first.relativePath().startsWith("modeling-guide/"));
        assertTrue(first.relativePath().endsWith(".json"));
    }
}
