package dev.turboism.plugin.rotationchainikfk.storage;

import dev.turboism.plugin.rotationchainikfk.storage.RotationChainPreferences.StorageBackend;
import java.util.Objects;
import java.util.Optional;

/**
 * Coordinates per-model {@link RotationChainPreferences} persistence across the default
 * {@link ExternalDataPreferenceAdapter} ({@code StorageRoot.DATA}) and the optional
 * {@link ArchiveExtensionPreferenceAdapter} ({@code .cmo3}/{@code .can3} archive extension entries).
 */
public final class RotationChainPreferenceStore {

    private final PreferenceStorageAdapter externalAdapter;
    private volatile PreferenceStorageAdapter archiveAdapter;

    /**
     * Creates a new {@code RotationChainPreferenceStore}.
     *
     * @param externalAdapter default {@code StorageRoot.DATA} adapter
     * @param archiveAdapter optional archive extension adapter (may be unavailable)
     */
    public RotationChainPreferenceStore(
            final PreferenceStorageAdapter externalAdapter, final PreferenceStorageAdapter archiveAdapter) {
        this.externalAdapter = Objects.requireNonNull(externalAdapter, "externalAdapter");
        this.archiveAdapter = Objects.requireNonNull(archiveAdapter, "archiveAdapter");
    }

    /**
     * Replaces the optional archive extension adapter (for example when PR #1668's archive service
     * is bound at runtime or in tests).
     *
     * @param archiveAdapter replacement archive extension adapter
     */
    public void setArchiveAdapter(final PreferenceStorageAdapter archiveAdapter) {
        this.archiveAdapter = Objects.requireNonNull(archiveAdapter, "archiveAdapter");
    }

    /**
     * Reports whether the optional archive extension persistence backend is currently available.
     *
     * @return {@code true} when archive extension persistence is available
     */
    public boolean isArchiveExtensionAvailable() {
        return archiveAdapter.isAvailable();
    }

    /**
     * Resolves the effective storage adapter for {@code requestedBackend}, automatically falling
     * back to {@code StorageRoot.DATA} when archive extension persistence is unavailable.
     *
     * @param requestedBackend user-requested storage backend
     * @return effective available storage adapter
     */
    public PreferenceStorageAdapter resolveAdapter(final StorageBackend requestedBackend) {
        Objects.requireNonNull(requestedBackend, "requestedBackend");
        if (requestedBackend == StorageBackend.ARCHIVE_EXTENSION && archiveAdapter.isAvailable()) {
            return archiveAdapter;
        }
        return externalAdapter;
    }

    /**
     * Loads persisted preferences for {@code modelGuid}, checking the archive extension entry
     * first when available and falling back to {@code StorageRoot.DATA} external JSON.
     *
     * @param modelGuid owning model GUID
     * @return loaded preferences, or {@link RotationChainPreferences#defaults()} when absent
     */
    public RotationChainPreferences load(final String modelGuid) {
        if (modelGuid == null || modelGuid.isBlank()) {
            return RotationChainPreferences.defaults();
        }
        if (archiveAdapter.isAvailable()) {
            final Optional<RotationChainPreferences> fromArchive =
                    archiveAdapter.readJson(modelGuid).flatMap(RotationChainPreferencesCodec::parse);
            if (fromArchive.isPresent()) {
                return fromArchive.get();
            }
        }
        return externalAdapter
                .readJson(modelGuid)
                .flatMap(RotationChainPreferencesCodec::parse)
                .orElseGet(RotationChainPreferences::defaults);
    }

    /**
     * Saves {@code preferences} for {@code modelGuid} using the effective adapter resolved from
     * {@link RotationChainPreferences#storageBackend()}.
     *
     * @param modelGuid owning model GUID
     * @param preferences preferences snapshot to persist
     * @return {@code true} when persistence succeeded
     */
    public boolean save(final String modelGuid, final RotationChainPreferences preferences) {
        if (modelGuid == null || modelGuid.isBlank() || preferences == null) {
            return false;
        }
        final String json = RotationChainPreferencesCodec.serialize(preferences);
        final PreferenceStorageAdapter target = resolveAdapter(preferences.storageBackend());
        return target.writeJson(modelGuid, json);
    }

    /**
     * Switches the storage backend for {@code modelGuid}, migrating the persisted preference
     * payload to the newly active backend and cleaning up the previous backend entry when
     * switching away from archive storage.
     *
     * @param modelGuid owning model GUID
     * @param current current preferences
     * @param targetBackend desired target storage backend
     * @return updated preferences snapshot reflecting the effective backend
     */
    public RotationChainPreferences switchBackend(
            final String modelGuid, final RotationChainPreferences current, final StorageBackend targetBackend) {
        Objects.requireNonNull(current, "current");
        Objects.requireNonNull(targetBackend, "targetBackend");
        final StorageBackend effective =
                (targetBackend == StorageBackend.ARCHIVE_EXTENSION && archiveAdapter.isAvailable())
                        ? StorageBackend.ARCHIVE_EXTENSION
                        : StorageBackend.EXTERNAL_DATA;
        final RotationChainPreferences updated = current.withStorageBackend(effective);
        if (modelGuid != null && !modelGuid.isBlank()) {
            save(modelGuid, updated);
            if (effective == StorageBackend.EXTERNAL_DATA && archiveAdapter.isAvailable()) {
                archiveAdapter.delete(modelGuid);
            }
        }
        return updated;
    }
}
