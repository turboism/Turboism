package dev.turboism.plugin.modelingguide;

import dev.turboism.sdk.json.Json;
import dev.turboism.sdk.plugin.PluginLogger;
import dev.turboism.sdk.storage.PluginStorage;
import dev.turboism.sdk.storage.StoragePath;
import dev.turboism.sdk.storage.StorageReadResult;
import dev.turboism.sdk.storage.StorageRoot;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ConcurrentHashMap;

/** Persists per-model guide-angle overrides under {@link StorageRoot#DATA}. */
final class GuideAngleStore {

    private static final int MAX_STORE_BYTES = 128 * 1024;
    private static final int SCHEMA_VERSION = 1;
    private static final String DIRECTORY_PREFIX = "modeling-guide/";
    private static final String FILE_SUFFIX = ".json";
    private static final String FIELD_SCHEMA = "schemaVersion";
    private static final String FIELD_MODEL = "modelId";
    private static final String FIELD_ANGLES = "angles";

    private final PluginStorage storage;
    private final PluginLogger logger;
    private final Map<String, CompletableFuture<Boolean>> saveChains = new ConcurrentHashMap<>();

    GuideAngleStore(final PluginStorage storage, final PluginLogger logger) {
        this.storage = Objects.requireNonNull(storage, "storage");
        this.logger = Objects.requireNonNull(logger, "logger");
    }

    CompletionStage<Map<String, Float>> load(final String modelId) {
        if (modelId == null || modelId.isBlank()) {
            return CompletableFuture.completedFuture(Map.of());
        }
        try {
            return storage.readUtf8(storagePathFor(modelId), MAX_STORE_BYTES)
                    .thenApply(result -> decoded(result, modelId))
                    .exceptionally(failure -> {
                        logger.warn("Modeling guide angle load failed: " + failure.getMessage());
                        return Map.of();
                    });
        } catch (RuntimeException failure) {
            logger.warn("Modeling guide angle load rejected: " + failure.getMessage());
            return CompletableFuture.completedFuture(Map.of());
        }
    }

    CompletionStage<Boolean> save(final String modelId, final Map<String, Float> angles) {
        if (modelId == null || modelId.isBlank()) {
            return CompletableFuture.completedFuture(false);
        }
        final Map<String, Float> snapshot = new TreeMap<>(angles == null ? Map.of() : angles);
        final CompletableFuture<Boolean> outcome = new CompletableFuture<>();
        saveChains.compute(modelId, (key, previous) -> {
            final CompletionStage<Void> prerequisite = previous == null
                    ? CompletableFuture.completedFuture(null)
                    : previous.handle((ignored, error) -> null);
            final CompletableFuture<Boolean> next = prerequisite
                    .thenCompose(ignored -> write(modelId, snapshot))
                    .toCompletableFuture();
            next.whenComplete((written, error) -> {
                if (error != null) {
                    outcome.complete(false);
                } else {
                    outcome.complete(written);
                }
            });
            return next;
        });
        return outcome;
    }

    private CompletionStage<Boolean> write(final String modelId, final Map<String, Float> angles) {
        final String json;
        try {
            json = serialize(modelId, angles);
            return storage.writeUtf8Atomic(storagePathFor(modelId), json).thenApply(result -> {
                if (!result.written()) {
                    logger.warn("Modeling guide angle write refused for model " + modelId);
                }
                return result.written();
            });
        } catch (RuntimeException failure) {
            logger.warn("Modeling guide angle serialization failed: " + failure.getMessage());
            return CompletableFuture.completedFuture(false);
        }
    }

    private Map<String, Float> decoded(final StorageReadResult<String> result, final String modelId) {
        if (result.value().isEmpty()) {
            return Map.of();
        }
        try {
            final Map<String, ?> root = Json.parseObject(result.value().orElseThrow());
            if (!(root.get(FIELD_SCHEMA) instanceof Number schema) || schema.intValue() != SCHEMA_VERSION) {
                logger.warn("Unsupported modeling guide angle schema for model " + modelId);
                return Map.of();
            }
            if (!(root.get(FIELD_MODEL) instanceof String storedModel) || !storedModel.equals(modelId)) {
                logger.warn("Modeling guide angle model mismatch for model " + modelId);
                return Map.of();
            }
            if (!(root.get(FIELD_ANGLES) instanceof Map<?, ?> rawAngles)) {
                return Map.of();
            }
            final Map<String, Float> angles = new LinkedHashMap<>();
            for (final Map.Entry<?, ?> entry : rawAngles.entrySet()) {
                if (!(entry.getKey() instanceof String guideId) || !(entry.getValue() instanceof Number value)) {
                    continue;
                }
                final float angle = value.floatValue();
                if (Float.isFinite(angle)) {
                    angles.put(guideId, angle);
                }
            }
            return Map.copyOf(angles);
        } catch (RuntimeException malformed) {
            logger.warn("Malformed modeling guide angle store for model " + modelId + ": " + malformed.getMessage());
            return Map.of();
        }
    }

    static String serialize(final String modelId, final Map<String, Float> angles) {
        final Map<String, Object> anglesMap = new LinkedHashMap<>();
        new TreeMap<>(angles == null ? Map.of() : angles).forEach((key, value) -> anglesMap.put(key, value));
        final Map<String, Object> root = new LinkedHashMap<>();
        root.put(FIELD_SCHEMA, SCHEMA_VERSION);
        root.put(FIELD_MODEL, modelId);
        root.put(FIELD_ANGLES, anglesMap);
        return Json.stringify(root) + "\n";
    }

    static StoragePath storagePathFor(final String modelId) {
        return new StoragePath(StorageRoot.DATA, DIRECTORY_PREFIX + sha256Hex(modelId) + FILE_SUFFIX);
    }

    static String sha256Hex(final String text) {
        try {
            final MessageDigest digest = MessageDigest.getInstance("SHA-256");
            final byte[] hash = digest.digest(text.strip().getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException impossible) {
            throw new AssertionError(impossible);
        }
    }
}
