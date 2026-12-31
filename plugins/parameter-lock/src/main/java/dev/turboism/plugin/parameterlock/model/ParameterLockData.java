package dev.turboism.plugin.parameterlock.model;

import java.time.Instant;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Immutable serializable snapshot of locked parameter IDs for a specific Cubism model.
 *
 * <p>Keyed by native model GUID (from {@code CModelSource.guid}), guaranteeing cross-session
 * persistence when a model file is reopened.</p>
 *
 * @param version schema version
 * @param modelGuid native model GUID
 * @param lockedParameterIds immutable set of locked parameter IDs
 * @param savedAt ISO-8601 timestamp when the snapshot was saved
 */
public record ParameterLockData(int version, String modelGuid, Set<String> lockedParameterIds, String savedAt) {

    /** Current serialization schema version. */
    public static final int CURRENT_VERSION = 1;

    /**
     * Validates and normalizes the snapshot fields.
     *
     * @param version schema version
     * @param modelGuid native model GUID
     * @param lockedParameterIds set of locked parameter IDs
     * @param savedAt ISO-8601 timestamp when the snapshot was saved
     */
    public ParameterLockData {
        modelGuid = Objects.requireNonNull(modelGuid, "modelGuid").strip();
        if (modelGuid.isEmpty()) {
            throw new IllegalArgumentException("modelGuid must not be blank");
        }
        lockedParameterIds = Set.copyOf(Objects.requireNonNull(lockedParameterIds, "lockedParameterIds"));
        savedAt = savedAt == null || savedAt.isBlank() ? Instant.now().toString() : savedAt;
    }

    /**
     * Creates an empty lock snapshot for the given model GUID.
     *
     * @param modelGuid native model GUID
     * @return empty lock snapshot
     */
    public static ParameterLockData empty(final String modelGuid) {
        return new ParameterLockData(
                CURRENT_VERSION, modelGuid, Set.of(), Instant.now().toString());
    }

    /**
     * Creates a lock snapshot containing the given parameter IDs.
     *
     * @param modelGuid native model GUID
     * @param lockedParameterIds parameter IDs to lock
     * @return lock snapshot
     */
    public static ParameterLockData of(final String modelGuid, final Collection<String> lockedParameterIds) {
        return new ParameterLockData(
                CURRENT_VERSION,
                modelGuid,
                Set.copyOf(lockedParameterIds),
                Instant.now().toString());
    }

    /**
     * Serializes this snapshot to a map suitable for JSON persistence.
     *
     * @return ordered key-value map
     */
    public Map<String, Object> toMap() {
        final Map<String, Object> map = new LinkedHashMap<>();
        map.put("version", (long) version);
        map.put("modelGuid", modelGuid);
        map.put("lockedParameterIds", List.copyOf(lockedParameterIds));
        map.put("savedAt", savedAt);
        return map;
    }

    /**
     * Deserializes a lock snapshot from a persisted map.
     *
     * @param map serialized key-value map
     * @return deserialized snapshot, or {@code null} when invalid or empty
     */
    // Serialized lock-data map stores string-keyed entries and string lists per schema.
    @SuppressWarnings("unchecked")
    public static ParameterLockData fromMap(final Map<String, ?> map) {
        if (map == null || map.isEmpty()) {
            return null;
        }
        final Number verNum = map.get("version") instanceof Number n ? n : CURRENT_VERSION;
        final int ver = verNum.intValue();
        final String guid = map.get("modelGuid") instanceof String s ? s.strip() : "";
        if (guid.isEmpty()) {
            return null;
        }
        final Set<String> ids = new LinkedHashSet<>();
        if (map.get("lockedParameterIds") instanceof List<?> list) {
            for (final Object item : list) {
                if (item instanceof String id && !id.isBlank()) {
                    ids.add(id.strip());
                }
            }
        }
        final String timestamp =
                map.get("savedAt") instanceof String s ? s : Instant.now().toString();
        return new ParameterLockData(ver, guid, ids, timestamp);
    }
}
