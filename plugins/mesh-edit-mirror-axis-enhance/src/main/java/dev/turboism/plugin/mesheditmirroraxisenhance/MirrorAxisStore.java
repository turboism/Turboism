package dev.turboism.plugin.mesheditmirroraxisenhance;

import dev.turboism.sdk.json.Json;
import dev.turboism.sdk.storage.StoragePath;
import dev.turboism.sdk.storage.StorageRoot;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Pure-JDK JSON serializer and parser for per-document mesh mirror-axis angle persistence under
 * {@code turboism/mirror-axis.json} and fallback {@link StorageRoot#DATA}.
 */
final class MirrorAxisStore {

    static final String ARCHIVE_NAMESPACE = "mirror-axis";
    static final int MAX_STORE_BYTES = 16 * 1024;
    private static final int SCHEMA_VERSION = 1;
    private static final String DIRECTORY_PREFIX = "mirror-axis/";
    private static final String FILE_EXTENSION = ".json";

    private MirrorAxisStore() {}

    /** Resolves the fallback sandboxed storage path for one document's mirror-axis angle. */
    static StoragePath storagePathForDocument(final String documentId) {
        final String sanitized =
                Objects.requireNonNull(documentId, "documentId").replaceAll("[^A-Za-z0-9_-]", "_");
        return new StoragePath(StorageRoot.DATA, DIRECTORY_PREFIX + sanitized + FILE_EXTENSION);
    }

    /** Serializes a mirror-axis angle in degrees to deterministic UTF-8 JSON. */
    static String serialize(final float angleDegrees) {
        if (!Float.isFinite(angleDegrees)) {
            throw new IllegalArgumentException("angleDegrees must be finite: " + angleDegrees);
        }
        return "{\n  \"schemaVersion\": " + SCHEMA_VERSION + ",\n  \"angleDegrees\": " + angleDegrees + "\n}\n";
    }

    /** Parses a persisted mirror-axis angle in degrees, returning empty when absent or malformed. */
    static Optional<Float> parseAngleDegrees(final String json) {
        if (json == null || json.isBlank()) {
            return Optional.empty();
        }
        try {
            final Map<String, ?> root = Json.parseObject(json);
            final Object raw = root.get("angleDegrees");
            if (raw instanceof Number number) {
                final float value = number.floatValue();
                if (Float.isFinite(value)) {
                    return Optional.of(value);
                }
            }
            return Optional.empty();
        } catch (final RuntimeException malformed) {
            return Optional.empty();
        }
    }
}
