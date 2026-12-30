package dev.turboism.plugin.parameterlock.storage;

import dev.turboism.plugin.parameterlock.model.ParameterLockData;
import dev.turboism.sdk.cubism.DocumentSnapshot;
import dev.turboism.sdk.json.Json;
import dev.turboism.sdk.plugin.PluginLogger;
import dev.turboism.sdk.storage.PluginStorage;
import dev.turboism.sdk.storage.StoragePath;
import dev.turboism.sdk.storage.StorageRoot;
import dev.turboism.sdk.storage.StorageWriteResult;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;

/**
 * Service that persists parameter lock snapshots under {@link StorageRoot#STATE}.
 *
 * <p>Enforces strict per-model sequential saves, SHA-256 collision-free path hashing,
 * and identity/version verification on read.</p>
 */
public final class ParameterLockStorage {

    private static final int MAX_LOCK_FILE_BYTES = 128 * 1024;
    private static final String FILE_SCOPE_PREFIX = "file:";
    private static final String LOCKS_DIR_PREFIX = "locks/";
    private static final String LOCKS_FILE_SUFFIX = ".json";
    private final PluginStorage storage;
    private final PluginLogger logger;
    private final Executor executor;
    private final Map<String, CompletableFuture<Void>> saveChains = new ConcurrentHashMap<>();

    /**
     * Creates a storage helper backed by the plugin storage API.
     *
     * @param storage plugin storage handle
     * @param logger plugin logger
     * @param executor executor for async storage operations
     */
    public ParameterLockStorage(final PluginStorage storage, final PluginLogger logger, final Executor executor) {
        this.storage = Objects.requireNonNull(storage, "storage");
        this.logger = Objects.requireNonNull(logger, "logger");
        this.executor = Objects.requireNonNull(executor, "executor");
    }

    /**
     * Loads lock data for {@code scopeKey} without legacy fallback.
     *
     * @param scopeKey storage scope key
     * @return stage resolving to the loaded lock data
     */
    public CompletionStage<ParameterLockData> load(final String scopeKey) {
        return load(scopeKey, null);
    }

    /**
     * Loads lock data for {@code scopeKey}, falling back to legacy {@code legacyModelGuid} storage
     * when no file-scoped snapshot exists yet.
     *
     * @param scopeKey storage scope key
     * @param legacyModelGuid optional legacy model GUID for fallback reads
     * @return stage resolving to the loaded lock data
     */
    public CompletionStage<ParameterLockData> load(final String scopeKey, final String legacyModelGuid) {
        if (scopeKey == null || scopeKey.isBlank()) {
            return CompletableFuture.completedFuture(null);
        }
        final String key = scopeKey.strip();
        final String legacyKey = legacyModelGuid == null ? null : legacyModelGuid.strip();
        final boolean hasLegacyFallback = legacyKey != null && !legacyKey.isBlank() && !legacyKey.equals(key);
        final StoragePath path = storagePathFor(key);
        try {
            return storage.readUtf8(path, MAX_LOCK_FILE_BYTES)
                    .thenComposeAsync(
                            result -> {
                                if (result.value().isPresent()) {
                                    return CompletableFuture.completedFuture(
                                            parseLoadedData(key, result.value().orElseThrow()));
                                }
                                if (hasLegacyFallback && isMissingResult(result)) {
                                    return loadLegacySnapshot(key, legacyKey);
                                }
                                return CompletableFuture.completedFuture(ParameterLockData.empty(key));
                            },
                            executor)
                    .exceptionally(failure -> {
                        logger.warn(
                                "Failed reading parameter lock file for model " + key + ": " + failure.getMessage());
                        return ParameterLockData.empty(key);
                    });
        } catch (RejectedExecutionException rejected) {
            logger.warn("Failed scheduling parameter lock read for model " + key + ": " + rejected.getMessage());
            return CompletableFuture.completedFuture(ParameterLockData.empty(key));
        }
    }

    private CompletionStage<ParameterLockData> loadLegacySnapshot(final String targetScopeKey, final String legacyKey) {
        final StoragePath legacyPath = storagePathFor(legacyKey);
        try {
            return storage.readUtf8(legacyPath, MAX_LOCK_FILE_BYTES)
                    .thenApplyAsync(
                            result -> {
                                if (result.value().isEmpty()) {
                                    return ParameterLockData.empty(targetScopeKey);
                                }
                                final ParameterLockData legacy = parseLoadedData(
                                        legacyKey, result.value().orElseThrow());
                                return ParameterLockData.of(targetScopeKey, legacy.lockedParameterIds());
                            },
                            executor)
                    .exceptionally(failure -> {
                        logger.warn("Failed reading legacy parameter lock file for model " + legacyKey + ": "
                                + failure.getMessage());
                        return ParameterLockData.empty(targetScopeKey);
                    });
        } catch (RejectedExecutionException rejected) {
            logger.warn("Failed scheduling legacy parameter lock read for model " + legacyKey + ": "
                    + rejected.getMessage());
            return CompletableFuture.completedFuture(ParameterLockData.empty(targetScopeKey));
        }
    }

    private static boolean isMissingResult(final dev.turboism.sdk.storage.StorageReadResult<String> result) {
        return result.error().isEmpty()
                || result.error().get().code() == dev.turboism.sdk.storage.StorageErrorCode.NOT_FOUND;
    }

    private ParameterLockData parseLoadedData(final String expectedKey, final String json) {
        try {
            final var map = Json.parseObject(json);
            final ParameterLockData data = ParameterLockData.fromMap(map);
            if (data == null) {
                logger.warn("Null parameter lock data loaded for model: " + expectedKey);
                return ParameterLockData.empty(expectedKey);
            }
            if (data.version() != ParameterLockData.CURRENT_VERSION) {
                logger.warn(
                        "Unsupported parameter lock schema version " + data.version() + " for model: " + expectedKey);
                return ParameterLockData.empty(expectedKey);
            }
            if (!expectedKey.equals(data.modelGuid())) {
                logger.warn(
                        "Model GUID mismatch in lock file: expected " + expectedKey + ", found " + data.modelGuid());
                return ParameterLockData.empty(expectedKey);
            }
            return data;
        } catch (RuntimeException parseError) {
            logger.warn("Malformed parameter lock file for model " + expectedKey + ": " + parseError.getMessage());
            return ParameterLockData.empty(expectedKey);
        }
    }

    /**
     * Serializes save requests per model GUID so that later updates never get overwritten
     * by earlier in-flight writes.
     *
     * @param data lock snapshot to persist
     * @return stage resolving to {@code true} when written successfully
     */
    public CompletionStage<Boolean> save(final ParameterLockData data) {
        if (data == null) {
            return CompletableFuture.completedFuture(false);
        }
        final String guid = data.modelGuid();
        final CompletableFuture<Boolean> writeOutcome = new CompletableFuture<>();

        try {
            saveChains.compute(guid, (k, previousChain) -> {
                final CompletableFuture<?> prerequisite =
                        previousChain != null ? previousChain : CompletableFuture.completedFuture(null);
                final CompletableFuture<Void> nextChain = prerequisite
                        .handle((ignored, error) -> null)
                        .thenComposeAsync(ignored -> doSave(data), executor)
                        .whenComplete((written, error) -> {
                            if (error != null) {
                                writeOutcome.complete(false);
                            } else {
                                writeOutcome.complete(written);
                            }
                        })
                        .thenApply(written -> null);
                return nextChain;
            });
        } catch (RejectedExecutionException rejected) {
            logger.warn("Failed scheduling parameter lock save for model " + guid + ": " + rejected.getMessage());
            writeOutcome.complete(false);
        }

        return writeOutcome;
    }

    private CompletionStage<Boolean> doSave(final ParameterLockData data) {
        final StoragePath path = storagePathFor(data.modelGuid());
        final String json;
        try {
            json = Json.stringify(data.toMap());
        } catch (RuntimeException stringifyError) {
            logger.warn("Failed serializing parameter lock data for model " + data.modelGuid() + ": "
                    + stringifyError.getMessage());
            return CompletableFuture.completedFuture(false);
        }
        try {
            return storage.writeUtf8Atomic(path, json)
                    .thenApplyAsync(StorageWriteResult::written, executor)
                    .exceptionally(failure -> {
                        logger.warn("Failed writing parameter lock file for model " + data.modelGuid() + ": "
                                + failure.getMessage());
                        return false;
                    });
        } catch (RejectedExecutionException rejected) {
            logger.warn("Failed scheduling parameter lock write for model " + data.modelGuid() + ": "
                    + rejected.getMessage());
            return CompletableFuture.completedFuture(false);
        }
    }

    /**
     * Resolves the storage scope key for a model document.
     *
     * <p>When the document has a backing file path on disk, locks are scoped to the normalized
     * absolute file path so "Save As" copies do not silently overwrite each other's lock sets.
     * Unsaved documents without a file path fall back to the native model GUID.</p>
     *
     * @param document active document snapshot, or {@code null}
     * @param modelGuid fallback native model GUID
     * @return resolved storage scope key, or {@code null} when unavailable
     */
    public static String scopeKeyFor(final DocumentSnapshot document, final String modelGuid) {
        if (document != null && document.filePath().isPresent()) {
            final String normalized =
                    document.filePath().get().normalize().toString().replace('\\', '/');
            if (!normalized.isBlank()) {
                return FILE_SCOPE_PREFIX + normalized;
            }
        }
        if (modelGuid == null || modelGuid.isBlank()) {
            return null;
        }
        return modelGuid.strip();
    }

    /**
     * Computes the plugin storage path for the given scope key.
     *
     * @param scopeKey storage scope key
     * @return storage path under {@link StorageRoot#STATE}
     */
    public static StoragePath storagePathFor(final String scopeKey) {
        final String sha256 = sha256Hex(scopeKey);
        return new StoragePath(StorageRoot.STATE, LOCKS_DIR_PREFIX + sha256 + LOCKS_FILE_SUFFIX);
    }

    /**
     * Computes the SHA-256 hex digest of the trimmed text.
     *
     * @param text input text
     * @return lowercase hex digest
     */
    public static String sha256Hex(final String text) {
        return dev.turboism.plugin.ioutils.PluginSha256.hex(text.strip());
    }
}
