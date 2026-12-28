package dev.turboism.plugin.mcp.domain.common;

import dev.turboism.sdk.cubism.model.AliasAuthoringSnapshot;
import dev.turboism.sdk.cubism.model.ArtMeshAuthoringSnapshot;
import dev.turboism.sdk.cubism.model.ArtMeshEvaluationSnapshot;
import dev.turboism.sdk.cubism.model.ArtPathAuthoringSnapshot;
import dev.turboism.sdk.cubism.model.PartAuthoringSnapshot;
import dev.turboism.sdk.cubism.model.RotationAuthoringSnapshot;
import dev.turboism.sdk.cubism.model.WarpAuthoringSnapshot;
import dev.turboism.sdk.cubism.model.WarpEvaluationSnapshot;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.UUID;
import java.util.function.LongSupplier;

/** Bounded session-owned immutable authoring snapshots. Tokens are identities, never CAS substitutes. */
public final class McpAuthoringSnapshotStore {
    /** Constant or field for ttl nanos. */
    public static final long TTL_NANOS = java.time.Duration.ofMinutes(5).toNanos();
    /** Constant or field for max entries. */
    public static final int MAX_ENTRIES = 64;
    /** Constant or field for max entry bytes. */
    public static final int MAX_ENTRY_BYTES = 4 * 1024 * 1024;
    /** Constant or field for max total bytes. */
    public static final int MAX_TOTAL_BYTES = 64 * 1024 * 1024;

    private final LongSupplier clock;
    private final LinkedHashMap<String, Entry> entries = new LinkedHashMap<>();
    private int bytes;

    /** Creates a new {@code McpAuthoringSnapshotStore} instance. */
    public McpAuthoringSnapshotStore() {
        this(System::nanoTime);
    }

    /**
     * Creates a new {@code McpAuthoringSnapshotStore} instance.
     *
     * @param clock the clock
     */
    public McpAuthoringSnapshotStore(LongSupplier clock) {
        this.clock = Objects.requireNonNull(clock);
    }

    /**
     * Handles put.
     *
     * @param session session
     * @param binding binding
     * @param kind kind
     * @param objectId object id
     * @param sourceGuid source guid
     * @param nativeSnapshot native snapshot
     * @param rows rows
     * @param encodedBytes encoded bytes
     * @return result of put
     */
    public synchronized Entry put(
            String session,
            Map<String, Object> binding,
            String kind,
            String objectId,
            String sourceGuid,
            Object nativeSnapshot,
            List<Map<String, Object>> rows,
            int encodedBytes) {
        return put(session, binding, kind, objectId, sourceGuid, nativeSnapshot, rows, encodedBytes, null);
    }

    /**
     * Handles put.
     *
     * @param session session
     * @param binding binding
     * @param kind kind
     * @param objectId object id
     * @param sourceGuid source guid
     * @param nativeSnapshot native snapshot
     * @param rows rows
     * @param encodedBytes encoded bytes
     * @param retainedSnapshotId retained snapshot id
     * @return result of put
     */
    public synchronized Entry put(
            String session,
            Map<String, Object> binding,
            String kind,
            String objectId,
            String sourceGuid,
            Object nativeSnapshot,
            List<Map<String, Object>> rows,
            int encodedBytes,
            String retainedSnapshotId) {
        if (!(nativeSnapshot instanceof ArtMeshAuthoringSnapshot
                || nativeSnapshot instanceof ArtPathAuthoringSnapshot
                || nativeSnapshot instanceof WarpAuthoringSnapshot
                || nativeSnapshot instanceof RotationAuthoringSnapshot
                || nativeSnapshot instanceof PartAuthoringSnapshot
                || nativeSnapshot instanceof AliasAuthoringSnapshot
                || nativeSnapshot instanceof ArtMeshEvaluationSnapshot
                || nativeSnapshot instanceof WarpEvaluationSnapshot))
            throw new IllegalArgumentException("Unsupported native authoring snapshot type");
        if (encodedBytes < 0 || encodedBytes > MAX_ENTRY_BYTES)
            throw new IllegalArgumentException("Snapshot byte budget exceeded");
        prune();
        if (retainedSnapshotId != null) {
            var retained = get(retainedSnapshotId, session);
            // Parent and dependent sample each fit MAX_ENTRY_BYTES, together below total budget.
            // Move the parent last without extending its original TTL before evicting older entries.
            entries.remove(retainedSnapshotId);
            entries.put(retainedSnapshotId, retained);
        }
        while (entries.size() >= MAX_ENTRIES || bytes + encodedBytes > MAX_TOTAL_BYTES) removeOldest();
        var entry = new Entry(
                UUID.randomUUID().toString(),
                session,
                Map.copyOf(binding),
                kind,
                objectId,
                sourceGuid,
                nativeSnapshot,
                rows.stream().map(McpAuthoringSnapshotStore::immutableRow).toList(),
                encodedBytes,
                clock.getAsLong());
        entries.put(entry.snapshotId(), entry);
        bytes += encodedBytes;
        return entry;
    }

    /**
     * Handles get.
     *
     * @param snapshotId snapshot id
     * @param session session
     * @return result of get
     */
    public synchronized Entry get(String snapshotId, String session) {
        prune();
        var entry = entries.get(snapshotId);
        // A cross-session lookup is indistinguishable from an unknown or expired token.
        if (entry == null || !entry.session().equals(session))
            throw new NoSuchElementException("Unknown or expired snapshot");
        return entry;
    }

    /**
     * Handles invalidate.
     *
     * @param snapshotId snapshot id
     */
    public synchronized void invalidate(String snapshotId) {
        var previous = entries.remove(snapshotId);
        if (previous != null) bytes -= previous.encodedBytes();
    }

    /**
     * Releases every snapshot a closed or expired session owns and returns its byte budget.
     *
     * @param session the session
     */
    public synchronized void dropSession(String session) {
        for (Iterator<Entry> iterator = entries.values().iterator(); iterator.hasNext(); ) {
            var entry = iterator.next();
            if (entry.session().equals(session)) {
                iterator.remove();
                bytes -= entry.encodedBytes();
            }
        }
    }

    private void prune() {
        long now = clock.getAsLong();
        for (Iterator<Entry> iterator = entries.values().iterator(); iterator.hasNext(); ) {
            var entry = iterator.next();
            if (now - entry.createdNanos() >= TTL_NANOS) {
                iterator.remove();
                bytes -= entry.encodedBytes();
            }
        }
    }

    private void removeOldest() {
        var iterator = entries.values().iterator();
        var entry = iterator.next();
        iterator.remove();
        bytes -= entry.encodedBytes();
    }

    private static Map<String, Object> immutableRow(Map<?, ?> row) {
        var result = new LinkedHashMap<String, Object>();
        for (var field : row.entrySet()) {
            if (!(field.getKey() instanceof String key))
                throw new IllegalArgumentException("Non-string snapshot field");
            result.put(key, immutableValue(field.getValue()));
        }
        return java.util.Collections.unmodifiableMap(result);
    }

    private static Object immutableValue(Object value) {
        if (value instanceof Map<?, ?> map) return immutableRow(map);
        if (value instanceof List<?> list)
            return list.stream().map(McpAuthoringSnapshotStore::immutableValue).toList();
        if (value == null || value instanceof String || value instanceof Number || value instanceof Boolean)
            return value;
        throw new IllegalArgumentException("Unsupported snapshot field type");
    }

    /** Entry definition for entry. */
    public record Entry(
            String snapshotId,
            String session,
            Map<String, Object> binding,
            String kind,
            String objectId,
            String sourceGuid,
            Object nativeSnapshot,
            List<Map<String, Object>> rows,
            int encodedBytes,
            long createdNanos) {
        /**
         * Creates a new {@link Entry} instance.
         *
         * @param snapshotId snapshot id
         * @param session session
         * @param binding binding
         * @param kind kind
         * @param objectId object id
         * @param sourceGuid source guid
         * @param nativeSnapshot native snapshot
         * @param rows rows
         * @param encodedBytes encoded bytes
         * @param createdNanos created nanos
         */
        public Entry {
            Objects.requireNonNull(session);
            Objects.requireNonNull(nativeSnapshot);
        }
    }
}
