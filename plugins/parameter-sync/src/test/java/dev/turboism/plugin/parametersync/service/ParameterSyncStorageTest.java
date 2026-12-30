package dev.turboism.plugin.parametersync.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.plugin.parametersync.domain.ParameterSyncData;
import dev.turboism.sdk.plugin.PluginLogger;
import dev.turboism.sdk.storage.StoragePath;
import dev.turboism.sdk.storage.StorageRoot;
import dev.turboism.test.plugin.NoopPluginLogger;
import dev.turboism.test.storage.InMemoryPluginStorage;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class ParameterSyncStorageTest {

    private ExecutorService executor;
    private InMemoryPluginStorage storage;
    private PluginLogger logger;
    private ParameterSyncStorage syncStorage;

    @BeforeEach
    void setUp() {
        executor = Executors.newCachedThreadPool();
        storage = new InMemoryPluginStorage();
        logger = NoopPluginLogger.INSTANCE;
        syncStorage = new ParameterSyncStorage(storage, logger, executor);
    }

    @AfterEach
    void tearDown() {
        executor.shutdownNow();
    }

    @Test
    void roundTripSaveAndLoad() throws Exception {
        final String guid = "model-guid-sync-123";
        final Set<String> ids = Set.of("ParamEyeL", "ParamEyeR", "ParamAngleX");

        final ParameterSyncData data = ParameterSyncData.of(guid, true, ids);

        final Boolean saved = syncStorage.save(data).toCompletableFuture().get(5, TimeUnit.SECONDS);
        assertTrue(saved);

        final ParameterSyncData loaded =
                syncStorage.load(guid).toCompletableFuture().get(5, TimeUnit.SECONDS);
        assertNotNull(loaded);
        assertEquals(guid, loaded.modelGuid());
        assertTrue(loaded.globalEnabled());
        assertEquals(3, loaded.synchronizedParameterIds().size());
        assertTrue(loaded.synchronizedParameterIds().contains("ParamEyeL"));
        assertTrue(loaded.synchronizedParameterIds().contains("ParamEyeR"));
        assertTrue(loaded.synchronizedParameterIds().contains("ParamAngleX"));
    }

    @Test
    void loadNonExistentModelReturnsEmpty() throws Exception {
        final ParameterSyncData loaded =
                syncStorage.load("non-existent-guid").toCompletableFuture().get(5, TimeUnit.SECONDS);
        assertNotNull(loaded);
        assertEquals("non-existent-guid", loaded.modelGuid());
        assertTrue(loaded.synchronizedParameterIds().isEmpty());
    }

    @Test
    void storagePathUsesStateRootAndSha256() {
        final StoragePath path = ParameterSyncStorage.storagePathFor("my-guid");
        assertEquals(StorageRoot.STATE, path.root());
        assertTrue(path.relativePath().startsWith("parameter-sync/"));
        assertTrue(path.relativePath().endsWith(".json"));
    }

    @Test
    void v5MultiGroupRoundTripPreservesNamesEnabledModesRatiosAndOffsets() throws Exception {
        final String guid = "model-guid-v5";
        final dev.turboism.plugin.parametersync.domain.SyncRule hands =
                new dev.turboism.plugin.parametersync.domain.SyncRule(
                        "hands-id",
                        "Hands Mirror",
                        java.util.List.of(
                                dev.turboism.plugin.parametersync.domain.SyncGroupMember.of("ParamHandL"),
                                dev.turboism.plugin.parametersync.domain.SyncGroupMember.of(
                                        "ParamHandR",
                                        dev.turboism.plugin.parametersync.domain.SyncMode.NORMALIZED_INVERTED)),
                        true);
        final dev.turboism.plugin.parametersync.domain.SyncRule headBody =
                new dev.turboism.plugin.parametersync.domain.SyncRule(
                        "head-body-id",
                        "Head Body",
                        java.util.List.of(
                                dev.turboism.plugin.parametersync.domain.SyncGroupMember.of("ParamAngleX"),
                                new dev.turboism.plugin.parametersync.domain.SyncGroupMember(
                                        "ParamBodyAngleX",
                                        dev.turboism.plugin.parametersync.domain.SyncMode.RATIO,
                                        0.5f,
                                        -0.25f)),
                        false);

        final ParameterSyncData data = ParameterSyncData.ofRules(guid, true, java.util.List.of(hands, headBody));
        assertEquals(5, data.version());
        assertTrue(syncStorage.save(data).toCompletableFuture().get(5, TimeUnit.SECONDS));

        final ParameterSyncData loaded =
                syncStorage.load(guid).toCompletableFuture().get(5, TimeUnit.SECONDS);
        assertEquals(5, loaded.version());
        assertEquals(2, loaded.rules().size());
        assertEquals("hands-id", loaded.rules().get(0).id());
        assertEquals("Hands Mirror", loaded.rules().get(0).name());
        assertTrue(loaded.rules().get(0).enabled());
        assertEquals(
                dev.turboism.plugin.parametersync.domain.SyncMode.NORMALIZED_INVERTED,
                loaded.rules().get(0).member("ParamHandR").orElseThrow().mode());

        assertEquals("head-body-id", loaded.rules().get(1).id());
        assertEquals("Head Body", loaded.rules().get(1).name());
        assertEquals(false, loaded.rules().get(1).enabled());
        final var bodyMember = loaded.rules().get(1).member("ParamBodyAngleX").orElseThrow();
        assertEquals(dev.turboism.plugin.parametersync.domain.SyncMode.RATIO, bodyMember.mode());
        assertEquals(0.5f, bodyMember.ratio(), 1e-4f);
        assertEquals(-0.25f, bodyMember.offset(), 1e-4f);
    }

    @Test
    void loadsLegacyV4FlatSynchronizedParameterIdsWithoutDataLoss() throws Exception {
        final String guid = "model-guid-v4";
        final String v4Json = """
                {
                  "version": 4,
                  "modelGuid": "model-guid-v4",
                  "globalEnabled": false,
                  "synchronizedParameterIds": ["ParamEyeL", "ParamEyeR"],
                  "savedAt": "2026-01-01T00:00:00Z"
                }
                """;
        storage.writeUtf8Atomic(ParameterSyncStorage.storagePathFor(guid), v4Json)
                .toCompletableFuture()
                .get(5, TimeUnit.SECONDS);

        final ParameterSyncData loaded =
                syncStorage.load(guid).toCompletableFuture().get(5, TimeUnit.SECONDS);
        assertEquals(4, loaded.version());
        assertEquals(false, loaded.globalEnabled());
        assertEquals(1, loaded.rules().size());
        assertEquals(Set.of("ParamEyeL", "ParamEyeR"), loaded.synchronizedParameterIds());
        assertTrue(loaded.rules().get(0).enabled());
    }

    @Test
    void loadsLegacyV1V2V3RulesWithoutDataLoss() throws Exception {
        // v3: members list
        final String guidV3 = "model-guid-v3";
        final String v3Json = """
                {
                  "version": 3,
                  "modelGuid": "model-guid-v3",
                  "globalEnabled": true,
                  "rules": [
                    {
                      "id": "r3",
                      "name": "Legacy V3",
                      "enabled": true,
                      "members": [
                        {"parameterId": "ParamA", "mode": "NORMALIZED_RANGE", "ratio": 1.0, "offset": 0.0},
                        {"parameterId": "ParamB", "mode": "NORMALIZED_INVERTED", "ratio": 1.0, "offset": 0.0}
                      ]
                    }
                  ]
                }
                """;
        storage.writeUtf8Atomic(ParameterSyncStorage.storagePathFor(guidV3), v3Json)
                .toCompletableFuture()
                .get(5, TimeUnit.SECONDS);
        final ParameterSyncData loadedV3 =
                syncStorage.load(guidV3).toCompletableFuture().get(5, TimeUnit.SECONDS);
        assertEquals(1, loadedV3.rules().size());
        assertEquals("Legacy V3", loadedV3.rules().get(0).name());
        assertEquals(
                dev.turboism.plugin.parametersync.domain.SyncMode.NORMALIZED_INVERTED,
                loadedV3.rules().get(0).member("ParamB").orElseThrow().mode());

        // v2: sourceId + targets list
        final String guidV2 = "model-guid-v2";
        final String v2Json = """
                {
                  "version": 2,
                  "modelGuid": "model-guid-v2",
                  "globalEnabled": true,
                  "rules": [
                    {
                      "id": "r2",
                      "sourceId": "ParamHead",
                      "enabled": true,
                      "targets": [
                        {"targetId": "ParamBody", "mode": "RATIO", "ratio": 0.5, "offset": 0.2}
                      ]
                    }
                  ]
                }
                """;
        storage.writeUtf8Atomic(ParameterSyncStorage.storagePathFor(guidV2), v2Json)
                .toCompletableFuture()
                .get(5, TimeUnit.SECONDS);
        final ParameterSyncData loadedV2 =
                syncStorage.load(guidV2).toCompletableFuture().get(5, TimeUnit.SECONDS);
        assertEquals(1, loadedV2.rules().size());
        final var v2Body = loadedV2.rules().get(0).member("ParamBody").orElseThrow();
        assertEquals(dev.turboism.plugin.parametersync.domain.SyncMode.RATIO, v2Body.mode());
        assertEquals(0.5f, v2Body.ratio(), 1e-4f);
        assertEquals(0.2f, v2Body.offset(), 1e-4f);

        // v1: sourceId + targetId + mode
        final String guidV1 = "model-guid-v1";
        final String v1Json = """
                {
                  "version": 1,
                  "modelGuid": "model-guid-v1",
                  "globalEnabled": true,
                  "rules": [
                    {
                      "id": "r1",
                      "sourceId": "ParamL",
                      "targetId": "ParamR",
                      "mode": "DIRECT",
                      "enabled": false
                    }
                  ]
                }
                """;
        storage.writeUtf8Atomic(ParameterSyncStorage.storagePathFor(guidV1), v1Json)
                .toCompletableFuture()
                .get(5, TimeUnit.SECONDS);
        final ParameterSyncData loadedV1 =
                syncStorage.load(guidV1).toCompletableFuture().get(5, TimeUnit.SECONDS);
        assertEquals(1, loadedV1.rules().size());
        assertEquals(false, loadedV1.rules().get(0).enabled());
        assertEquals(
                dev.turboism.plugin.parametersync.domain.SyncMode.DIRECT,
                loadedV1.rules().get(0).member("ParamR").orElseThrow().mode());
    }
}
