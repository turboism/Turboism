package dev.turboism.plugin.rotationchainikfk;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.plugin.rotationchainikfk.RotationChainTestFixtures.InMemoryPluginStorage;
import dev.turboism.plugin.rotationchainikfk.storage.ArchiveExtensionPreferenceAdapter;
import dev.turboism.plugin.rotationchainikfk.storage.ExternalDataPreferenceAdapter;
import dev.turboism.plugin.rotationchainikfk.storage.RotationChainPreferenceStore;
import dev.turboism.plugin.rotationchainikfk.storage.RotationChainPreferences;
import dev.turboism.plugin.rotationchainikfk.storage.RotationChainPreferences.ChainBookmark;
import dev.turboism.plugin.rotationchainikfk.storage.RotationChainPreferences.StorageBackend;
import dev.turboism.sdk.cubism.model.RotationChainPoseService.CoordinateSpace;
import dev.turboism.sdk.cubism.model.RotationChainPoseService.WriteTargetKind;
import dev.turboism.sdk.plugin.PluginLogger;
import java.lang.reflect.Proxy;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import org.junit.jupiter.api.Test;

final class RotationChainPreferenceStoreTest {

    @Test
    void defaultsToExternalDataStorageAndRoundTripsPreferencesAndBookmarks() {
        final InMemoryPluginStorage storage = new InMemoryPluginStorage();
        final RotationChainPreferenceStore store = new RotationChainPreferenceStore(
                new ExternalDataPreferenceAdapter(storage, noopLogger()),
                ArchiveExtensionPreferenceAdapter.unavailable());

        assertFalse(store.isArchiveExtensionAvailable());
        assertEquals(
                ExternalDataPreferenceAdapter.ADAPTER_ID,
                store.resolveAdapter(StorageBackend.ARCHIVE_EXTENSION).adapterId());

        final RotationChainPreferences custom = RotationChainPreferences.defaults()
                .withBendPositive(false)
                .withSoftness(8.5f)
                .withStretch(true)
                .withCompress(true)
                .withMix(0.75f)
                .withFkSpace(CoordinateSpace.WORLD)
                .withWriteTargetKind(WriteTargetKind.ORDINARY_KEYFORM)
                .withBookmark(new ChainBookmark("Left Arm", List.of("upper_l", "lower_l")));

        assertTrue(store.save("model-guid-1", custom));
        final RotationChainPreferences loaded = store.load("model-guid-1");
        assertEquals(custom, loaded);
    }

    @Test
    void switchesCleanlyToArchiveExtensionWhenAvailableAndMigratesBack() {
        final InMemoryPluginStorage storage = new InMemoryPluginStorage();
        final Map<String, String> archiveEntries = new ConcurrentHashMap<>();
        final ArchiveExtensionPreferenceAdapter archiveAdapter =
                new ArchiveExtensionPreferenceAdapter(new ArchiveExtensionPreferenceAdapter.ArchiveExtensionBridge() {
                    @Override
                    public boolean isAvailable() {
                        return true;
                    }

                    @Override
                    public Optional<String> readEntry(final String modelGuid, final String namespace) {
                        return Optional.ofNullable(archiveEntries.get(modelGuid + "/" + namespace));
                    }

                    @Override
                    public boolean writeEntry(final String modelGuid, final String namespace, final String json) {
                        archiveEntries.put(modelGuid + "/" + namespace, json);
                        return true;
                    }

                    @Override
                    public boolean removeEntry(final String modelGuid, final String namespace) {
                        return archiveEntries.remove(modelGuid + "/" + namespace) != null;
                    }
                });

        final RotationChainPreferenceStore store = new RotationChainPreferenceStore(
                new ExternalDataPreferenceAdapter(storage, noopLogger()), archiveAdapter);

        assertTrue(store.isArchiveExtensionAvailable());

        final RotationChainPreferences initial =
                RotationChainPreferences.defaults().withSoftness(4.0f);
        store.save("model-2", initial);

        // Switch to PR #1668 archive extension backend.
        final RotationChainPreferences inArchive =
                store.switchBackend("model-2", initial, StorageBackend.ARCHIVE_EXTENSION);
        assertEquals(StorageBackend.ARCHIVE_EXTENSION, inArchive.storageBackend());
        assertTrue(archiveEntries.containsKey("model-2/" + ArchiveExtensionPreferenceAdapter.ARCHIVE_NAMESPACE));
        assertEquals(inArchive, store.load("model-2"));

        // Switch back to StorageRoot.DATA and verify archive entry is cleaned up.
        final RotationChainPreferences backToExternal =
                store.switchBackend("model-2", inArchive, StorageBackend.EXTERNAL_DATA);
        assertEquals(StorageBackend.EXTERNAL_DATA, backToExternal.storageBackend());
        assertFalse(archiveEntries.containsKey("model-2/" + ArchiveExtensionPreferenceAdapter.ARCHIVE_NAMESPACE));
        assertEquals(backToExternal, store.load("model-2"));
    }

    @Test
    void findBookmarkAndWithoutBookmarkPersistCleanly() {
        final InMemoryPluginStorage storage = new InMemoryPluginStorage();
        final RotationChainPreferenceStore store = new RotationChainPreferenceStore(
                new ExternalDataPreferenceAdapter(storage, noopLogger()),
                ArchiveExtensionPreferenceAdapter.unavailable());

        final ChainBookmark arm = new ChainBookmark("Arm", List.of("arm_root", "arm_mid"));
        final ChainBookmark hair = new ChainBookmark("Hair", List.of("hair_1", "hair_2", "hair_3"));
        final RotationChainPreferences withTwo =
                RotationChainPreferences.defaults().withBookmark(arm).withBookmark(hair);

        assertEquals(Optional.of(arm), withTwo.findBookmark("Arm"));
        assertEquals(Optional.of(hair), withTwo.findBookmark("Hair"));
        assertEquals(Optional.empty(), withTwo.findBookmark("Missing"));

        final RotationChainPreferences afterDelete = withTwo.withoutBookmark("Arm");
        assertEquals(1, afterDelete.bookmarks().size());
        assertEquals(Optional.empty(), afterDelete.findBookmark("Arm"));
        assertEquals(Optional.of(hair), afterDelete.findBookmark("Hair"));

        assertTrue(store.save("model-bookmarks", afterDelete));
        assertEquals(afterDelete, store.load("model-bookmarks"));
    }

    private static PluginLogger noopLogger() {
        return (PluginLogger) Proxy.newProxyInstance(
                PluginLogger.class.getClassLoader(), new Class<?>[] {PluginLogger.class}, (p, m, a) -> null);
    }
}
