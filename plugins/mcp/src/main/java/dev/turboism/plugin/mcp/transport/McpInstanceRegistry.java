package dev.turboism.plugin.mcp.transport;

import dev.turboism.sdk.json.Json;
import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * Per-instance discovery registry under {@code stateDir/instances/<instanceId>.json}
 * with ownership-verified cleanup for the legacy {@code mcp-connection.json} file and
 * lazy dead-process reclamation on read.
 */
public final class McpInstanceRegistry {

    /** Subdirectory inside {@code stateDir} storing per-instance discovery files. */
    public static final String INSTANCES_DIR_NAME = "instances";

    private static final String LEGACY_CONNECTION_FILE = "mcp-connection.json";
    private static final long START_INSTANT_TOLERANCE_MILLIS = 2_000L;

    private McpInstanceRegistry() {}

    /**
     * Generates a unique identifier for the current process instance ({@code <pid>-<shortUuid>}).
     *
     * @return new instance identifier
     */
    public static String newInstanceId() {
        final long pid = ProcessHandle.current().pid();
        final String suffix = UUID.randomUUID().toString().replace("-", "").substring(0, 8);
        return pid + "-" + suffix;
    }

    /**
     * Returns the ISO-8601 start instant of the current JVM process when available.
     *
     * @return process start instant string or {@code null} when unavailable
     */
    public static String currentProcessStartInstant() {
        return ProcessHandle.current()
                .info()
                .startInstant()
                .map(Instant::toString)
                .orElse(null);
    }

    /**
     * Returns the per-instance discovery directory path under {@code stateDir}.
     *
     * @param stateDir plugin state directory
     * @return instances directory path
     */
    public static Path instancesDir(final Path stateDir) {
        return Objects.requireNonNull(stateDir, "stateDir").resolve(INSTANCES_DIR_NAME);
    }

    /**
     * Returns the per-instance metadata file path for {@code instanceId}.
     *
     * @param stateDir plugin state directory
     * @param instanceId unique instance identifier
     * @return per-instance JSON file path
     */
    public static Path instanceFile(final Path stateDir, final String instanceId) {
        final String id = requireSafeInstanceId(instanceId);
        return instancesDir(stateDir).resolve(id + ".json");
    }

    /**
     * Atomically publishes a per-instance discovery record with owner-only permissions.
     *
     * @param stateDir plugin state directory
     * @param record instance metadata record
     * @param warning callback invoked when owner-only permissions cannot be enforced
     * @return published file path
     * @throws IOException if directory creation or atomic publication fails
     */
    public static Path publishInstance(final Path stateDir, final InstanceRecord record, final Consumer<String> warning)
            throws IOException {
        Objects.requireNonNull(stateDir, "stateDir");
        Objects.requireNonNull(record, "record");
        final Consumer<String> sink = Objects.requireNonNull(warning, "warning");
        final Path directory = instancesDir(stateDir);
        McpStateFiles.ensurePrivateDirectory(directory, sink);
        final Path target = instanceFile(stateDir, record.instanceId());
        McpStateFiles.publish(target, ".mcp-instance-", Json.bytes(record.toJsonMap()), sink);
        return target;
    }

    /**
     * Removes a per-instance discovery file if it is a regular non-symlink file.
     *
     * @param stateDir plugin state directory
     * @param instanceId unique instance identifier
     * @param warning callback invoked when the path is unsafe or deletion fails
     */
    public static void deleteInstance(final Path stateDir, final String instanceId, final Consumer<String> warning) {
        final Path file = instanceFile(stateDir, instanceId);
        try {
            if (Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS) && !Files.isSymbolicLink(file)) {
                Files.deleteIfExists(file);
            } else if (Files.exists(file, LinkOption.NOFOLLOW_LINKS)) {
                warning.accept("Refused to remove an unsafe MCP instance file");
            }
        } catch (IOException failure) {
            warning.accept("Could not remove the MCP instance file");
        }
    }

    /**
     * Deletes the legacy {@code mcp-connection.json} file only when it is a regular non-symlink
     * file whose recorded {@code pid}, {@code processStartInstant} (when present), and
     * {@code endpoint} match this instance.
     *
     * @param connectionFile path to {@code stateDir/mcp-connection.json}
     * @param pid current process ID
     * @param processStartInstant current process start instant (may be {@code null})
     * @param endpoint this instance's loopback endpoint string
     * @param warning callback invoked when the file is unsafe or deletion fails
     * @return {@code true} if the file was deleted, {@code false} if retained or absent
     */
    public static boolean deleteLegacyConnectionIfOwned(
            final Path connectionFile,
            final long pid,
            final String processStartInstant,
            final String endpoint,
            final Consumer<String> warning) {
        Objects.requireNonNull(connectionFile, "connectionFile");
        Objects.requireNonNull(endpoint, "endpoint");
        final Consumer<String> sink = Objects.requireNonNull(warning, "warning");
        try {
            if (!Files.exists(connectionFile, LinkOption.NOFOLLOW_LINKS)) {
                return false;
            }
            if (!Files.isRegularFile(connectionFile, LinkOption.NOFOLLOW_LINKS)
                    || Files.isSymbolicLink(connectionFile)) {
                sink.accept("Refused to remove an unsafe MCP connection file");
                return false;
            }
            final Map<String, ?> parsed = Json.parseObject(Files.readAllBytes(connectionFile));
            if (!matchesOwnership(parsed, pid, processStartInstant, endpoint)) {
                return false;
            }
            return Files.deleteIfExists(connectionFile);
        } catch (IOException | IllegalArgumentException failure) {
            sink.accept("Could not remove the MCP connection file");
            return false;
        }
    }

    /**
     * Scans {@code stateDir/instances/*.json}, verifies process liveness via {@link ProcessHandle}
     * and {@code processStartInstant}, lazily deletes dead-process records, and returns live
     * instances sorted by {@code lastActiveAt} descending.
     *
     * @param stateDir plugin state directory
     * @return live instances ordered from most recently active to oldest
     */
    public static List<InstanceRecord> listLiveInstances(final Path stateDir) {
        final Path directory = instancesDir(stateDir);
        if (!Files.isDirectory(directory, LinkOption.NOFOLLOW_LINKS) || Files.isSymbolicLink(directory)) {
            return List.of();
        }
        final List<InstanceRecord> live = new ArrayList<>();
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(directory, "*.json")) {
            for (final Path file : stream) {
                if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS) || Files.isSymbolicLink(file)) {
                    continue;
                }
                final InstanceRecord record;
                try {
                    final Map<String, ?> parsed = Json.parseObject(Files.readAllBytes(file));
                    record = InstanceRecord.fromJsonMap(parsed);
                } catch (IOException | IllegalArgumentException malformed) {
                    continue;
                }
                if (record == null) {
                    continue;
                }
                if (!isProcessAlive(record.pid(), record.processStartInstant())) {
                    deleteStaleFileQuietly(file);
                    continue;
                }
                live.add(record);
            }
        } catch (IOException ignored) {
            return List.of();
        }
        live.sort(Comparator.comparing(McpInstanceRegistry::sortTimestamp, Comparator.reverseOrder())
                .thenComparing(InstanceRecord::startedAt, Comparator.nullsLast(Comparator.reverseOrder()))
                .thenComparing(InstanceRecord::instanceId));
        return List.copyOf(live);
    }

    /**
     * Checks whether the process identified by {@code pid} and optional {@code processStartInstant}
     * is currently alive.
     *
     * @param pid operating system process ID
     * @param processStartInstant recorded ISO-8601 process start instant, or {@code null}
     * @return {@code true} if the process is alive and matches the recorded start instant
     */
    public static boolean isProcessAlive(final long pid, final String processStartInstant) {
        if (pid <= 0L) {
            return false;
        }
        final Optional<ProcessHandle> handleOpt = ProcessHandle.of(pid);
        if (handleOpt.isEmpty()) {
            return false;
        }
        final ProcessHandle handle = handleOpt.get();
        if (!handle.isAlive()) {
            return false;
        }
        if (processStartInstant == null || processStartInstant.isBlank()) {
            return true;
        }
        final Instant recorded;
        try {
            recorded = Instant.parse(processStartInstant.strip());
        } catch (DateTimeParseException invalid) {
            return false;
        }
        final Optional<Instant> actualOpt = handle.info().startInstant();
        if (actualOpt.isEmpty()) {
            return true;
        }
        final long diffMillis =
                Math.abs(Duration.between(recorded, actualOpt.get()).toMillis());
        return diffMillis <= START_INSTANT_TOLERANCE_MILLIS;
    }

    private static boolean matchesOwnership(
            final Map<String, ?> parsed,
            final long expectedPid,
            final String expectedStartInstant,
            final String expectedEndpoint) {
        final Object rawPid = parsed.get("pid");
        if (!(rawPid instanceof Number pidNumber) || pidNumber.longValue() != expectedPid) {
            return false;
        }
        final Object rawEndpoint = parsed.get("endpoint");
        if (!(rawEndpoint instanceof String fileEndpoint) || !expectedEndpoint.equals(fileEndpoint)) {
            return false;
        }
        final Object rawStart = parsed.get("processStartInstant");
        if (rawStart instanceof String fileStart && !fileStart.isBlank()) {
            if (expectedStartInstant == null || expectedStartInstant.isBlank()) {
                return false;
            }
            if (!expectedStartInstant.equals(fileStart)) {
                try {
                    final long diffMillis =
                            Math.abs(Duration.between(Instant.parse(expectedStartInstant), Instant.parse(fileStart))
                                    .toMillis());
                    if (diffMillis > START_INSTANT_TOLERANCE_MILLIS) {
                        return false;
                    }
                } catch (DateTimeParseException invalid) {
                    return false;
                }
            }
        }
        return true;
    }

    private static Instant sortTimestamp(final InstanceRecord record) {
        final Instant active = parseInstantOrNull(record.lastActiveAt());
        if (active != null) {
            return active;
        }
        final Instant started = parseInstantOrNull(record.startedAt());
        return started != null ? started : Instant.EPOCH;
    }

    private static Instant parseInstantOrNull(final String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return Instant.parse(raw.strip());
        } catch (DateTimeParseException invalid) {
            return null;
        }
    }

    private static void deleteStaleFileQuietly(final Path file) {
        try {
            if (Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS) && !Files.isSymbolicLink(file)) {
                Files.deleteIfExists(file);
            }
        } catch (IOException ignored) {
            // Best-effort lazy reclamation.
        }
    }

    private static String requireSafeInstanceId(final String instanceId) {
        if (instanceId == null || instanceId.isBlank()) {
            throw new IllegalArgumentException("instanceId must not be blank");
        }
        for (int i = 0; i < instanceId.length(); i++) {
            final char c = instanceId.charAt(i);
            final boolean safe =
                    (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9') || c == '-' || c == '_';
            if (!safe) {
                throw new IllegalArgumentException("instanceId contains unsafe character: " + instanceId);
            }
        }
        return instanceId;
    }

    /**
     * Metadata for the currently active Cubism document in an editor instance.
     *
     * @param documentId unique document identifier
     * @param name display name of the document
     * @param relativePath project-relative document path
     */
    public record ActiveDocument(String documentId, String name, String relativePath) {
        /**
         * Validates active document fields.
         *
         * @param documentId unique document identifier
         * @param name display name of the document
         * @param relativePath project-relative document path
         */
        public ActiveDocument {
            documentId = Objects.requireNonNull(documentId, "documentId");
            name = Objects.requireNonNull(name, "name");
            relativePath = Objects.requireNonNull(relativePath, "relativePath");
        }

        Map<String, Object> toJsonMap() {
            final LinkedHashMap<String, Object> map = new LinkedHashMap<>();
            map.put("documentId", documentId);
            map.put("name", name);
            map.put("relativePath", relativePath);
            return map;
        }

        static ActiveDocument fromJsonMap(final Object raw) {
            if (!(raw instanceof Map<?, ?> map)) {
                return null;
            }
            final String documentId = stringOrNull(map.get("documentId"));
            final String name = stringOrNull(map.get("name"));
            final String relativePath = stringOrNull(map.get("relativePath"));
            if (documentId == null || name == null || relativePath == null) {
                return null;
            }
            return new ActiveDocument(documentId, name, relativePath);
        }
    }

    /**
     * Discovery metadata published for one running MCP server instance.
     *
     * @param instanceId unique instance identifier
     * @param pid process ID
     * @param processStartInstant ISO-8601 process start instant, or {@code null}
     * @param endpoint loopback HTTP endpoint URL
     * @param preferredPort configured preferred port before fallback
     * @param portFallback whether binding fell back to a different port
     * @param protocolVersion MCP protocol version
     * @param authentication authentication descriptor map
     * @param stdio stdio client configuration map
     * @param startedAt ISO-8601 server start timestamp
     * @param lastActiveAt ISO-8601 last activity timestamp
     * @param activeDocument active document snapshot metadata, or {@code null}
     */
    public record InstanceRecord(
            String instanceId,
            long pid,
            String processStartInstant,
            String endpoint,
            int preferredPort,
            boolean portFallback,
            String protocolVersion,
            Map<String, Object> authentication,
            Map<String, Object> stdio,
            String startedAt,
            String lastActiveAt,
            ActiveDocument activeDocument) {

        /**
         * Validates instance record fields.
         *
         * @param instanceId unique instance identifier
         * @param pid process ID
         * @param processStartInstant ISO-8601 process start instant, or {@code null}
         * @param endpoint loopback HTTP endpoint URL
         * @param preferredPort configured preferred port before fallback
         * @param portFallback whether binding fell back to a different port
         * @param protocolVersion MCP protocol version
         * @param authentication authentication descriptor map
         * @param stdio stdio client configuration map
         * @param startedAt ISO-8601 server start timestamp
         * @param lastActiveAt ISO-8601 last activity timestamp
         * @param activeDocument active document snapshot metadata, or {@code null}
         */
        public InstanceRecord {
            instanceId = requireSafeInstanceId(instanceId);
            endpoint = Objects.requireNonNull(endpoint, "endpoint");
            protocolVersion = Objects.requireNonNull(protocolVersion, "protocolVersion");
            authentication = authentication == null ? Map.of() : Map.copyOf(authentication);
            stdio = stdio == null ? Map.of() : Map.copyOf(stdio);
            startedAt = Objects.requireNonNull(startedAt, "startedAt");
            lastActiveAt = Objects.requireNonNull(lastActiveAt, "lastActiveAt");
        }

        Map<String, Object> toJsonMap() {
            final LinkedHashMap<String, Object> content = new LinkedHashMap<>();
            content.put("transport", "streamable-http");
            content.put("instanceId", instanceId);
            content.put("pid", pid);
            if (processStartInstant != null && !processStartInstant.isBlank()) {
                content.put("processStartInstant", processStartInstant);
            }
            content.put("endpoint", endpoint);
            content.put("preferredPort", preferredPort);
            content.put("portFallback", portFallback);
            content.put("protocolVersion", protocolVersion);
            content.put("authentication", authentication);
            content.put("stdio", stdio);
            content.put("startedAt", startedAt);
            content.put("lastActiveAt", lastActiveAt);
            if (activeDocument != null) {
                content.put("activeDocument", activeDocument.toJsonMap());
            }
            return content;
        }

        static InstanceRecord fromJsonMap(final Map<String, ?> parsed) {
            if (parsed == null) {
                return null;
            }
            final String instanceId = stringOrNull(parsed.get("instanceId"));
            final String endpoint = stringOrNull(parsed.get("endpoint"));
            final Object rawPid = parsed.get("pid");
            if (instanceId == null || endpoint == null || !(rawPid instanceof Number pidNum)) {
                return null;
            }
            final String processStartInstant = stringOrNull(parsed.get("processStartInstant"));
            final int preferredPort = parsed.get("preferredPort") instanceof Number pref ? pref.intValue() : 0;
            final boolean portFallback = Boolean.TRUE.equals(parsed.get("portFallback"));
            final String protocolVersion =
                    Objects.requireNonNullElse(stringOrNull(parsed.get("protocolVersion")), McpProtocol.VERSION);
            final Map<String, Object> authentication = stringObjectMap(parsed.get("authentication"));
            final Map<String, Object> stdio = stringObjectMap(parsed.get("stdio"));
            final String startedAt =
                    Objects.requireNonNullElse(stringOrNull(parsed.get("startedAt")), Instant.EPOCH.toString());
            final String lastActiveAt = Objects.requireNonNullElse(stringOrNull(parsed.get("lastActiveAt")), startedAt);
            final ActiveDocument activeDocument = ActiveDocument.fromJsonMap(parsed.get("activeDocument"));
            return new InstanceRecord(
                    instanceId,
                    pidNum.longValue(),
                    processStartInstant,
                    endpoint,
                    preferredPort,
                    portFallback,
                    protocolVersion,
                    authentication,
                    stdio,
                    startedAt,
                    lastActiveAt,
                    activeDocument);
        }
    }

    private static String stringOrNull(final Object value) {
        return value instanceof String text && !text.isBlank() ? text : null;
    }

    private static Map<String, Object> stringObjectMap(final Object value) {
        if (!(value instanceof Map<?, ?> raw) || raw.isEmpty()) {
            return Map.of();
        }
        final LinkedHashMap<String, Object> copy = new LinkedHashMap<>();
        for (final Map.Entry<?, ?> entry : raw.entrySet()) {
            if (entry.getKey() instanceof String key && entry.getValue() != null) {
                copy.put(key, entry.getValue());
            }
        }
        return Map.copyOf(copy);
    }

    static String legacyConnectionFileName() {
        return LEGACY_CONNECTION_FILE;
    }
}
