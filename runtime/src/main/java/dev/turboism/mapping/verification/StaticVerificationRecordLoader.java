package dev.turboism.mapping.verification;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.turboism.core.schema.SchemaValidationError;
import dev.turboism.runtime.json.RuntimeJson;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.FileTime;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** Parses static verification records from one immutable in-memory byte snapshot. */
final class StaticVerificationRecordLoader {

    private static final int MAX_CACHED_RECORDS = 128;
    private static final Map<String, LoadedRecord> BY_SHA256 =
            Collections.synchronizedMap(new LinkedHashMap<>(32, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(final Map.Entry<String, LoadedRecord> eldest) {
                    return size() > MAX_CACHED_RECORDS;
                }
            });
    private static final Map<Path, PathEntry> BY_PATH =
            Collections.synchronizedMap(new LinkedHashMap<>(32, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(final Map.Entry<Path, PathEntry> eldest) {
                    return size() > MAX_CACHED_RECORDS;
                }
            });

    private final ObjectMapper mapper;
    private final StaticVerificationRecordValidator validator;
    private final boolean sharedCacheEnabled;

    StaticVerificationRecordLoader() {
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

    LoadedRecord load(final Path recordPath) throws IOException {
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
     */
    LoadedRecord load(final byte[] bytes, final String sourceName) throws IOException {
        Objects.requireNonNull(bytes, "bytes");
        Objects.requireNonNull(sourceName, "sourceName");
        final String sha256 =
                HexFormat.of().formatHex(HostArtifactDigest.sha256Digest().digest(bytes));
        if (sharedCacheEnabled) {
            final LoadedRecord cached = BY_SHA256.get(sha256);
            if (cached != null) {
                return cached;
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
        final LoadedRecord loaded = new LoadedRecord(record, sha256);
        if (sharedCacheEnabled) {
            BY_SHA256.put(sha256, loaded);
        }
        return loaded;
    }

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

    record LoadedRecord(StaticVerificationRecord record, String sha256) {
        LoadedRecord {
            record = Objects.requireNonNull(record, "record");
            sha256 = Objects.requireNonNull(sha256, "sha256");
        }
    }
}
