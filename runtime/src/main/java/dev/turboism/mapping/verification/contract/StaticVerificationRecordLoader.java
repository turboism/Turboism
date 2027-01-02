package dev.turboism.mapping.verification.contract;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.turboism.core.io.Sha256;
import dev.turboism.core.schema.SchemaValidationError;
import dev.turboism.runtime.json.RuntimeJson;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.FileTime;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** Parses static verification records from one immutable in-memory byte snapshot. */
public final class StaticVerificationRecordLoader {

    private static final int MAX_CACHED_RECORDS = 128;
    private static final int CACHE_INITIAL_CAPACITY = 32;
    private static final float CACHE_LOAD_FACTOR = 0.75f;
    private static final long FNV1A_OFFSET_BASIS = 0xcbf29ce484222325L;
    private static final long FNV1A_PRIME = 0x100000001b3L;
    private static final int BYTE_MASK = 0xFF;

    private static final Map<ContentKey, ContentEntry> BY_CONTENT =
            Collections.synchronizedMap(new LinkedHashMap<>(CACHE_INITIAL_CAPACITY, CACHE_LOAD_FACTOR, true) {
                @Override
                protected boolean removeEldestEntry(final Map.Entry<ContentKey, ContentEntry> eldest) {
                    return size() > MAX_CACHED_RECORDS;
                }
            });
    private static final Map<Path, PathEntry> BY_PATH =
            Collections.synchronizedMap(new LinkedHashMap<>(CACHE_INITIAL_CAPACITY, CACHE_LOAD_FACTOR, true) {
                @Override
                protected boolean removeEldestEntry(final Map.Entry<Path, PathEntry> eldest) {
                    return size() > MAX_CACHED_RECORDS;
                }
            });

    private final ObjectMapper mapper;
    private final StaticVerificationRecordValidator validator;
    private final boolean sharedCacheEnabled;

    /** Creates a loader backed by the shared verification-record cache. */
    public StaticVerificationRecordLoader() {
        this(RuntimeJson.standard(), new StaticVerificationRecordValidator(), true);
    }

    StaticVerificationRecordLoader(final ObjectMapper mapper, final StaticVerificationRecordValidator validator) {
        this(mapper, validator, false);
    }

    private StaticVerificationRecordLoader(
            final ObjectMapper mapper,
            final StaticVerificationRecordValidator validator,
            final boolean sharedCacheEnabled) {
        this.mapper = Objects.requireNonNull(mapper, "mapper");
        this.validator = Objects.requireNonNull(validator, "validator");
        this.sharedCacheEnabled = sharedCacheEnabled;
    }

    /**
     * Loads and validates a static verification record from a filesystem path.
     *
     * @param recordPath path to the verification record JSON file
     * @return the validated record together with its source bytes
     * @throws IOException if the file cannot be read or parsed
     */
    public LoadedRecord load(final Path recordPath) throws IOException {
        Objects.requireNonNull(recordPath, "recordPath");
        if (sharedCacheEnabled) {
            final Path realPath = recordPath.toRealPath();
            final FileStamp stamp = FileStamp.from(realPath);
            final PathEntry cached = BY_PATH.get(realPath);
            if (cached != null && cached.stamp().equals(stamp)) {
                return cached.loaded();
            }
            final LoadedRecord loaded = load(Files.readAllBytes(realPath), recordPath.toString());
            if (stamp.equals(FileStamp.from(realPath))) {
                BY_PATH.put(realPath, new PathEntry(stamp, loaded));
            }
            return loaded;
        }
        return load(Files.readAllBytes(recordPath), recordPath.toString());
    }

    /**
     * Loads a record from already-extracted bytes (embedded resource or byte
     * snapshot) so compatibility probing does not depend on filesystem paths.
     *
     * @param bytes raw UTF-8 JSON bytes of the verification record
     * @param sourceName diagnostic source label for validation errors
     * @return the validated record together with its source bytes
     * @throws IOException if the JSON bytes cannot be parsed
     */
    public LoadedRecord load(final byte[] bytes, final String sourceName) throws IOException {
        Objects.requireNonNull(bytes, "bytes");
        Objects.requireNonNull(sourceName, "sourceName");
        final ContentKey key = sharedCacheEnabled ? new ContentKey(bytes.length, fnv1a64(bytes)) : null;
        if (sharedCacheEnabled) {
            final ContentEntry cached = BY_CONTENT.get(key);
            if (cached != null && Arrays.equals(cached.bytes(), bytes)) {
                return cached.loaded();
            }
        }
        final JsonNode root = mapper.readTree(bytes);
        final List<SchemaValidationError> errors = validator.validate(root, sourceName);
        if (!errors.isEmpty()) {
            throw new IllegalArgumentException("Invalid static verification record: " + errors);
        }
        final JsonNode artifactNode = root.get("artifact");
        final HostArtifactFingerprint artifact = new HostArtifactFingerprint(
                root.get("cubismVersion").asText(),
                artifactNode.get("size").asLong(),
                artifactNode.get("sha256").asText());
        final List<String> capabilityIds = new ArrayList<>();
        root.get("capabilityIds").forEach(node -> capabilityIds.add(node.asText()));
        final java.util.Map<String, List<String>> capabilityConditions = new java.util.LinkedHashMap<>();
        root.get("capabilityConditions").fields().forEachRemaining(entry -> {
            final List<String> conditions = new ArrayList<>();
            entry.getValue().forEach(condition -> conditions.add(condition.asText()));
            capabilityConditions.put(entry.getKey(), List.copyOf(conditions));
        });
        final List<StaticSelector> selectors = new ArrayList<>();
        root.get("selectors").forEach(node -> selectors.add(selector(node)));
        final StaticVerificationRecord record = new StaticVerificationRecord(
                root.get("verificationId").asText(),
                root.get("adapterSliceId").asText(),
                capabilityIds,
                java.util.Map.copyOf(capabilityConditions),
                root.get("cubismVersion").asText(),
                root.get("profileId").asText(),
                artifact,
                root.get("evidencePath").asText(),
                root.get("owner").asText(),
                root.get("verifiedBy").asText(),
                Instant.parse(root.get("verifiedAt").asText()),
                root.get("safeMode").asText(),
                selectors);
        final byte[] snapshot = bytes.clone();
        final LoadedRecord loaded = new LoadedRecord(record, snapshot);
        if (sharedCacheEnabled) {
            BY_CONTENT.put(key, new ContentEntry(snapshot, loaded));
        }
        return loaded;
    }

    private static long fnv1a64(final byte[] bytes) {
        long hash = FNV1A_OFFSET_BASIS;
        for (final byte value : bytes) {
            hash ^= value & BYTE_MASK;
            hash *= FNV1A_PRIME;
        }
        return hash;
    }

    private record ContentKey(int length, long hash64) {}

    private record ContentEntry(byte[] bytes, LoadedRecord loaded) {}

    private record PathEntry(FileStamp stamp, LoadedRecord loaded) {}

    private record FileStamp(long size, FileTime modified, Object fileKey) {
        private static FileStamp from(final Path path) throws IOException {
            final BasicFileAttributes attrs = Files.readAttributes(path, BasicFileAttributes.class);
            return new FileStamp(attrs.size(), attrs.lastModifiedTime(), attrs.fileKey());
        }
    }

    private StaticSelector selector(final JsonNode node) {
        final StaticSelector.Kind kind =
                StaticSelector.Kind.valueOf(node.get("kind").asText().toUpperCase());
        final String memberName =
                node.hasNonNull("memberName") ? node.get("memberName").asText() : "";
        final String descriptor =
                node.hasNonNull("descriptor") ? node.get("descriptor").asText() : "";
        return new StaticSelector(
                node.get("mappingId").asText(),
                node.get("alias").asText(),
                kind,
                node.get("ownerInternalName").asText(),
                memberName,
                descriptor,
                node.get("requiredAccessFlags").asInt(),
                node.get("forbiddenAccessFlags").asInt());
    }

    /** Validated static verification record paired with its raw source bytes for lazy hashing. */
    public static final class LoadedRecord {
        private final StaticVerificationRecord record;
        private final byte[] sourceBytes;
        private volatile String sha256;

        LoadedRecord(final StaticVerificationRecord record, final byte[] sourceBytes) {
            this.record = Objects.requireNonNull(record, "record");
            this.sourceBytes = Objects.requireNonNull(sourceBytes, "sourceBytes");
        }

        /**
         * Returns the parsed static verification record.
         *
         * @return the validated record
         */
        public StaticVerificationRecord record() {
            return record;
        }

        /**
         * Computes the record SHA-256 lazily so startup parsing avoids unnecessary cryptographic hashing.
         *
         * @return lowercase hexadecimal SHA-256 digest of the raw record bytes
         */
        public String sha256() {
            String value = sha256;
            if (value == null) {
                value = Sha256.hex(sourceBytes);
                sha256 = value;
            }
            return value;
        }
    }
}
