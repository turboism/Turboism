package dev.turboism.plugin.rotationchainikfk.storage;

import dev.turboism.sdk.plugin.PluginLogger;
import dev.turboism.sdk.storage.PluginStorage;
import dev.turboism.sdk.storage.StoragePath;
import dev.turboism.sdk.storage.StorageReadResult;
import dev.turboism.sdk.storage.StorageRoot;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.TimeUnit;

/**
 * Default {@link PreferenceStorageAdapter} persisting per-model JSON files under
 * {@link StorageRoot#DATA}.
 */
public final class ExternalDataPreferenceAdapter implements PreferenceStorageAdapter {

    /** Stable adapter ID for external plugin data storage. */
    public static final String ADAPTER_ID = "external-data";

    /** Maximum allowed preference file size in bytes. */
    public static final int MAX_PREFERENCE_BYTES = 128 * 1024;

    private static final String DIRECTORY_PREFIX = "preferences/";
    private static final String FILE_EXTENSION = ".json";
    private static final long STORAGE_TIMEOUT_SECONDS = 5L;

    private final PluginStorage storage;
    private final PluginLogger logger;

    /**
     * Creates a new {@code ExternalDataPreferenceAdapter}.
     *
     * @param storage sandboxed plugin storage service
     * @param logger plugin logger for non-fatal I/O warnings
     */
    public ExternalDataPreferenceAdapter(final PluginStorage storage, final PluginLogger logger) {
        this.storage = Objects.requireNonNull(storage, "storage");
        this.logger = Objects.requireNonNull(logger, "logger");
    }

    /**
     * Computes the sandboxed {@link StoragePath} under {@link StorageRoot#DATA} for {@code modelGuid}.
     *
     * @param modelGuid owning model GUID
     * @return sandboxed storage path
     */
    public static StoragePath storagePathForModel(final String modelGuid) {
        final String sanitized = Objects.requireNonNull(modelGuid, "modelGuid").replaceAll("[^A-Za-z0-9_-]", "_");
        return new StoragePath(StorageRoot.DATA, DIRECTORY_PREFIX + sanitized + FILE_EXTENSION);
    }

    @Override
    public String adapterId() {
        return ADAPTER_ID;
    }

    @Override
    public boolean isAvailable() {
        return true;
    }

    @Override
    public Optional<String> readJson(final String modelGuid) {
        if (modelGuid == null || modelGuid.isBlank()) {
            return Optional.empty();
        }
        try {
            final StorageReadResult<String> result = storage.readUtf8(
                            storagePathForModel(modelGuid), MAX_PREFERENCE_BYTES)
                    .toCompletableFuture()
                    .get(STORAGE_TIMEOUT_SECONDS, TimeUnit.SECONDS);
            return result == null ? Optional.empty() : result.value();
        } catch (final Exception failure) {
            logger.warn("Failed reading rotation chain preferences for " + modelGuid + ": " + failure.getMessage());
            return Optional.empty();
        }
    }

    @Override
    public boolean writeJson(final String modelGuid, final String json) {
        if (modelGuid == null || modelGuid.isBlank() || json == null) {
            return false;
        }
        try {
            storage.writeUtf8Atomic(storagePathForModel(modelGuid), json)
                    .toCompletableFuture()
                    .get(STORAGE_TIMEOUT_SECONDS, TimeUnit.SECONDS);
            return true;
        } catch (final Exception failure) {
            logger.warn("Failed writing rotation chain preferences for " + modelGuid + ": " + failure.getMessage());
            return false;
        }
    }

    @Override
    public boolean delete(final String modelGuid) {
        if (modelGuid == null || modelGuid.isBlank()) {
            return false;
        }
        try {
            storage.delete(storagePathForModel(modelGuid), false)
                    .toCompletableFuture()
                    .get(STORAGE_TIMEOUT_SECONDS, TimeUnit.SECONDS);
            return true;
        } catch (final Exception failure) {
            logger.warn("Failed deleting rotation chain preferences for " + modelGuid + ": " + failure.getMessage());
            return false;
        }
    }
}
