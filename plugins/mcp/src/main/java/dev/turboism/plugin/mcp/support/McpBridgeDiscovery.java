package dev.turboism.plugin.mcp.support;

import java.io.IOException;
import java.io.PrintStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.ClosedWatchServiceException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardWatchEventKinds;
import java.nio.file.WatchEvent;
import java.nio.file.WatchKey;
import java.nio.file.WatchService;
import java.time.Duration;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.concurrent.TimeUnit;

/**
 * Pure {@code java.base} loopback endpoint validation and live MCP instance discovery
 * shared by {@code TurboismMcpBridge} and its standalone single-file assembly.
 *
 * <p>This file must stay pure US-ASCII.</p>
 */
public final class McpBridgeDiscovery {

    private static final String CONNECTION_FILE = "mcp-connection.json";
    private static final String INSTANCES_DIR = "instances";
    private static final long START_INSTANT_TOLERANCE_MILLIS = 2_000L;

    private McpBridgeDiscovery() {}

    /** Snapshot of a live Turboism MCP instance discovered from connection metadata. */
    public static final class DiscoveredInstance {
        /** Unique instance identifier, or {@code null} for legacy connection files. */
        public final String instanceId;
        /** Operating system process identifier of the Cubism Editor host. */
        public final long pid;
        /** ISO-8601 process start timestamp used to detect recycled PIDs. */
        public final String processStartInstant;
        /** Validated loopback HTTP {@code /mcp} endpoint URL. */
        public final String endpoint;
        /** Configured preferred port for this instance. */
        public final int preferredPort;
        /** {@code true} when the server bound a fallback port instead of {@link #preferredPort}. */
        public final boolean portFallback;
        /** ISO-8601 timestamp when the MCP server started. */
        public final String startedAt;
        /** ISO-8601 timestamp of the most recent recorded activity. */
        public final String lastActiveAt;
        /** Active document identifier, or {@code null} when none is open. */
        public final String docId;
        /** Active document display name, or {@code null} when none is open. */
        public final String docName;
        /** Active document relative path, or {@code null} when none is open. */
        public final String docRelativePath;

        /**
         * Creates a discovered MCP instance record.
         *
         * @param instanceId unique instance identifier
         * @param pid host process id
         * @param processStartInstant ISO-8601 process start timestamp
         * @param endpoint validated loopback {@code /mcp} endpoint URL
         * @param preferredPort preferred TCP port
         * @param portFallback whether a fallback port was bound
         * @param startedAt server start timestamp
         * @param lastActiveAt last active timestamp
         * @param docId active document identifier
         * @param docName active document name
         * @param docRelativePath active document relative path
         */
        public DiscoveredInstance(
                final String instanceId,
                final long pid,
                final String processStartInstant,
                final String endpoint,
                final int preferredPort,
                final boolean portFallback,
                final String startedAt,
                final String lastActiveAt,
                final String docId,
                final String docName,
                final String docRelativePath) {
            this.instanceId = instanceId;
            this.pid = pid;
            this.processStartInstant = processStartInstant;
            this.endpoint = endpoint;
            this.preferredPort = preferredPort;
            this.portFallback = portFallback;
            this.startedAt = startedAt;
            this.lastActiveAt = lastActiveAt;
            this.docId = docId;
            this.docName = docName;
            this.docRelativePath = docRelativePath;
        }
    }

    /**
     * Validates that {@code raw} is an HTTP loopback {@code /mcp} URL.
     *
     * @param raw candidate endpoint URL
     * @return stripped validated endpoint URL
     * @throws IllegalArgumentException if {@code raw} is blank, malformed, or not a loopback {@code /mcp} URL
     */
    public static String validateLoopbackEndpoint(final String raw) {
        if (raw == null || raw.isBlank()) {
            throw new IllegalArgumentException("MCP endpoint must not be blank");
        }
        final String candidate = raw.strip();
        final URI uri;
        try {
            uri = URI.create(candidate);
        } catch (IllegalArgumentException failure) {
            throw new IllegalArgumentException("Invalid MCP endpoint URI: " + candidate, failure);
        }
        final String scheme = uri.getScheme();
        final String host = uri.getHost();
        final int port = uri.getPort();
        final boolean loopbackHost = "127.0.0.1".equals(host)
                || "localhost".equalsIgnoreCase(host)
                || "[::1]".equals(host)
                || "::1".equals(host);
        if (!"http".equalsIgnoreCase(scheme)
                || !loopbackHost
                || port <= 0
                || port > 65535
                || uri.getRawUserInfo() != null
                || uri.getRawQuery() != null
                || uri.getRawFragment() != null
                || !"/mcp".equals(uri.getRawPath())) {
            throw new IllegalArgumentException(
                    "MCP endpoint must be an http loopback /mcp URL (127.0.0.1, localhost, or [::1])");
        }
        return candidate;
    }

    /**
     * Waits until an MCP endpoint matching the optional selectors is published under {@code stateDir} or {@code timeout}
     * elapses.
     *
     * @param stateDir MCP state directory containing connection files
     * @param explicitEndpoint optional explicit endpoint override
     * @param instanceSelector optional instance id or PID selector
     * @param projectSelector optional project/document selector
     * @param timeout maximum duration to wait for discovery
     * @param notices optional stream for multi-instance selection notices
     * @return validated loopback {@code /mcp} endpoint URL
     * @throws InterruptedException if interrupted while waiting for watch events
     */
    public static String awaitEndpoint(
            final Path stateDir,
            final String explicitEndpoint,
            final String instanceSelector,
            final String projectSelector,
            final Duration timeout,
            final PrintStream notices)
            throws InterruptedException {
        if (explicitEndpoint != null) {
            return validateLoopbackEndpoint(explicitEndpoint);
        }
        final long deadline = System.nanoTime() + timeout.toNanos();
        final Path instancesDir = stateDir.resolve(INSTANCES_DIR);
        try {
            if (!Files.isDirectory(stateDir)) {
                Files.createDirectories(stateDir);
            }
        } catch (IOException unavailable) {
            final String found =
                    resolveEndpoint(stateDir, explicitEndpoint, instanceSelector, projectSelector, notices);
            if (found != null) return found;
            throw new IllegalStateException(
                    "Turboism MCP connection file was not published under " + stateDir, unavailable);
        }
        try (WatchService watchService = stateDir.getFileSystem().newWatchService()) {
            // Subscribe before the initial check so a file published concurrently is never missed.
            final WatchKey stateKey = stateDir.register(
                    watchService,
                    StandardWatchEventKinds.ENTRY_CREATE,
                    StandardWatchEventKinds.ENTRY_MODIFY,
                    StandardWatchEventKinds.OVERFLOW);
            WatchKey instancesKey = registerInstancesWatch(watchService, instancesDir);
            final String initial =
                    resolveEndpoint(stateDir, explicitEndpoint, instanceSelector, projectSelector, notices);
            if (initial != null) return initial;
            for (; ; ) {
                final long remainingNanos = deadline - System.nanoTime();
                if (remainingNanos <= 0L) {
                    final String last =
                            resolveEndpoint(stateDir, explicitEndpoint, instanceSelector, projectSelector, notices);
                    if (last != null) return last;
                    throw new IllegalStateException("Turboism MCP connection file was not published under " + stateDir);
                }
                final WatchKey key = watchService.poll(remainingNanos, TimeUnit.NANOSECONDS);
                if (key == null) {
                    final String last =
                            resolveEndpoint(stateDir, explicitEndpoint, instanceSelector, projectSelector, notices);
                    if (last != null) return last;
                    continue;
                }
                boolean relevant = false;
                boolean checkInstancesDir = false;
                for (WatchEvent<?> event : key.pollEvents()) {
                    final WatchEvent.Kind<?> kind = event.kind();
                    if (kind == StandardWatchEventKinds.OVERFLOW) {
                        relevant = true;
                        checkInstancesDir = true;
                        continue;
                    }
                    final Object context = event.context();
                    if (key.equals(stateKey)) {
                        if (context instanceof Path relative) {
                            final String name = relative.toString();
                            if (CONNECTION_FILE.equals(name)) {
                                relevant = true;
                            } else if (INSTANCES_DIR.equals(name)) {
                                relevant = true;
                                checkInstancesDir = true;
                            }
                        }
                    } else if (context instanceof Path relative
                            && relative.toString().endsWith(".json")) {
                        relevant = true;
                    }
                }
                final boolean valid = key.reset();
                if (checkInstancesDir && (instancesKey == null || !instancesKey.isValid())) {
                    instancesKey = registerInstancesWatch(watchService, instancesDir);
                }
                if (relevant) {
                    final String found =
                            resolveEndpoint(stateDir, explicitEndpoint, instanceSelector, projectSelector, notices);
                    if (found != null) return found;
                }
                if (!valid && key.equals(stateKey)) {
                    final String last =
                            resolveEndpoint(stateDir, explicitEndpoint, instanceSelector, projectSelector, notices);
                    if (last != null) return last;
                    throw new IllegalStateException("Turboism MCP connection file was not published under " + stateDir);
                }
            }
        } catch (IOException | ClosedWatchServiceException unavailable) {
            final String found =
                    resolveEndpoint(stateDir, explicitEndpoint, instanceSelector, projectSelector, notices);
            if (found != null) return found;
            throw new IllegalStateException(
                    "Turboism MCP connection file was not published under " + stateDir, unavailable);
        }
    }

    private static WatchKey registerInstancesWatch(final WatchService watchService, final Path instancesDir) {
        try {
            if (Files.isDirectory(instancesDir, LinkOption.NOFOLLOW_LINKS) && !Files.isSymbolicLink(instancesDir)) {
                return instancesDir.register(
                        watchService,
                        StandardWatchEventKinds.ENTRY_CREATE,
                        StandardWatchEventKinds.ENTRY_MODIFY,
                        StandardWatchEventKinds.OVERFLOW);
            }
        } catch (IOException ignored) {
            // Directory may not exist yet; stateDir watch will observe its creation.
        }
        return null;
    }

    /**
     * Resolves an MCP endpoint immediately without blocking.
     *
     * @param stateDir MCP state directory containing connection files
     * @param explicitEndpoint optional explicit endpoint override
     * @param instanceSelector optional instance id or PID selector
     * @param projectSelector optional project/document selector
     * @param notices optional stream for multi-instance selection notices
     * @return matching endpoint URL, or {@code null} when none is currently available
     */
    public static String resolveEndpoint(
            final Path stateDir,
            final String explicitEndpoint,
            final String instanceSelector,
            final String projectSelector,
            final PrintStream notices) {
        if (explicitEndpoint != null) {
            return validateLoopbackEndpoint(explicitEndpoint);
        }
        final List<DiscoveredInstance> liveInstances = discoverLiveInstances(stateDir);
        if (instanceSelector != null) {
            final DiscoveredInstance matched = matchInstance(liveInstances, instanceSelector);
            if (matched != null) {
                return matched.endpoint;
            }
            final DiscoveredInstance legacy = readLegacyConnection(stateDir);
            if (legacy != null && matchesInstanceSelector(legacy, instanceSelector)) {
                return legacy.endpoint;
            }
            return null;
        }
        if (projectSelector != null) {
            final DiscoveredInstance matched = matchProject(liveInstances, projectSelector);
            return matched == null ? null : matched.endpoint;
        }
        if (!liveInstances.isEmpty()) {
            final DiscoveredInstance selected = liveInstances.get(0);
            if (liveInstances.size() > 1 && notices != null) {
                emitMultiInstanceNotice(notices, selected, liveInstances);
            }
            return selected.endpoint;
        }
        final DiscoveredInstance legacy = readLegacyConnection(stateDir);
        return legacy == null ? null : legacy.endpoint;
    }

    /**
     * Discovers all live MCP instances registered under {@code stateDir/instances}, removing stale entries.
     *
     * @param stateDir MCP state directory
     * @return immutable list of live instances ordered by most recent activity
     */
    public static List<DiscoveredInstance> discoverLiveInstances(final Path stateDir) {
        final Path instancesDir = stateDir.resolve(INSTANCES_DIR);
        if (!Files.isDirectory(instancesDir, LinkOption.NOFOLLOW_LINKS) || Files.isSymbolicLink(instancesDir)) {
            return List.of();
        }
        final List<DiscoveredInstance> live = new ArrayList<>();
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(instancesDir, "*.json")) {
            for (Path file : stream) {
                if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS) || Files.isSymbolicLink(file)) {
                    continue;
                }
                final DiscoveredInstance entry = parseInstanceFile(file);
                if (entry == null) {
                    continue;
                }
                if (!isProcessAlive(entry.pid, entry.processStartInstant)) {
                    deleteStaleFileQuietly(file);
                    continue;
                }
                live.add(entry);
            }
        } catch (IOException ignored) {
            return List.of();
        }
        live.sort(Comparator.comparing(McpBridgeDiscovery::sortTimestamp, Comparator.reverseOrder())
                .thenComparing(entry -> entry.startedAt == null ? "" : entry.startedAt, Comparator.reverseOrder())
                .thenComparing(entry -> entry.instanceId == null ? "" : entry.instanceId));
        return List.copyOf(live);
    }

    /**
     * Discovers live MCP instances and falls back to the legacy {@code mcp-connection.json} file when none exist.
     *
     * @param stateDir MCP state directory
     * @return immutable list of discovered instances
     */
    public static List<DiscoveredInstance> discoverLiveInstancesWithFallback(final Path stateDir) {
        final List<DiscoveredInstance> live = discoverLiveInstances(stateDir);
        if (!live.isEmpty()) {
            return live;
        }
        final DiscoveredInstance legacy = readLegacyConnection(stateDir);
        return legacy == null ? List.of() : List.of(legacy);
    }

    /**
     * Serializes a list of discovered MCP instances as a JSON array string.
     *
     * @param instances discovered instances to format
     * @return JSON array representation
     */
    public static String formatInstancesJson(final List<DiscoveredInstance> instances) {
        final StringBuilder out = new StringBuilder(256);
        out.append('[');
        for (int index = 0; index < instances.size(); index++) {
            if (index > 0) out.append(',');
            final DiscoveredInstance entry = instances.get(index);
            out.append('{');
            boolean first = true;
            if (entry.instanceId != null) {
                McpBridgeJson.appendJsonField(
                        out, first, "instanceId", "\"" + McpBridgeJson.escape(entry.instanceId) + "\"");
                first = false;
            }
            McpBridgeJson.appendJsonField(out, first, "pid", Long.toString(entry.pid));
            first = false;
            McpBridgeJson.appendJsonField(out, first, "endpoint", "\"" + McpBridgeJson.escape(entry.endpoint) + "\"");
            McpBridgeJson.appendJsonField(out, first, "preferredPort", Integer.toString(entry.preferredPort));
            McpBridgeJson.appendJsonField(out, first, "portFallback", Boolean.toString(entry.portFallback));
            if (entry.startedAt != null) {
                McpBridgeJson.appendJsonField(
                        out, first, "startedAt", "\"" + McpBridgeJson.escape(entry.startedAt) + "\"");
            }
            if (entry.lastActiveAt != null) {
                McpBridgeJson.appendJsonField(
                        out, first, "lastActiveAt", "\"" + McpBridgeJson.escape(entry.lastActiveAt) + "\"");
            }
            if (entry.docId != null && entry.docName != null && entry.docRelativePath != null) {
                final String docJson = "{\"documentId\":\"" + McpBridgeJson.escape(entry.docId)
                        + "\",\"name\":\"" + McpBridgeJson.escape(entry.docName)
                        + "\",\"relativePath\":\"" + McpBridgeJson.escape(entry.docRelativePath) + "\"}";
                McpBridgeJson.appendJsonField(out, first, "activeDocument", docJson);
            }
            out.append('}');
        }
        out.append(']');
        return out.toString();
    }

    private static boolean isValidLoopbackEndpoint(final String raw) {
        try {
            validateLoopbackEndpoint(raw);
            return true;
        } catch (IllegalArgumentException invalid) {
            return false;
        }
    }

    private static void emitMultiInstanceNotice(
            final PrintStream notices, final DiscoveredInstance selected, final List<DiscoveredInstance> all) {
        notices.println("turboism-mcp-bridge: multiple live Cubism MCP instances detected; selecting most recently"
                + " active instance " + describeInstance(selected)
                + " (use --instance or --project to target a specific window):");
        for (DiscoveredInstance entry : all) {
            notices.println("  - " + describeInstance(entry));
        }
    }

    private static String describeInstance(final DiscoveredInstance entry) {
        final StringBuilder out = new StringBuilder();
        out.append(entry.instanceId != null ? entry.instanceId : ("pid-" + entry.pid));
        out.append(" (pid=").append(entry.pid).append(", endpoint=").append(entry.endpoint);
        if (entry.docName != null && !entry.docName.isBlank()) {
            out.append(", document=").append(entry.docName);
        }
        out.append(')');
        return out.toString();
    }

    private static DiscoveredInstance readLegacyConnection(final Path stateDir) {
        final Path file = stateDir.resolve(CONNECTION_FILE);
        if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS) || Files.isSymbolicLink(file)) {
            return null;
        }
        final DiscoveredInstance entry = parseInstanceFile(file);
        if (entry == null) {
            return null;
        }
        if (entry.pid > 0L && !isProcessAlive(entry.pid, entry.processStartInstant)) {
            return null;
        }
        return entry;
    }

    private static DiscoveredInstance parseInstanceFile(final Path file) {
        try {
            final String content = Files.readString(file, StandardCharsets.UTF_8);
            final String endpoint = McpBridgeJson.jsonString(content, "endpoint");
            if (endpoint == null || !isValidLoopbackEndpoint(endpoint)) {
                return null;
            }
            final String instanceId = McpBridgeJson.jsonString(content, "instanceId");
            final long pid = McpBridgeJson.jsonLong(content, "pid", 0L);
            final String processStartInstant = McpBridgeJson.jsonString(content, "processStartInstant");
            final int preferredPort = (int) McpBridgeJson.jsonLong(content, "preferredPort", 0L);
            final boolean portFallback = "true".equals(McpBridgeJson.jsonMember(content, "portFallback"));
            final String startedAt = McpBridgeJson.jsonString(content, "startedAt");
            final String lastActiveAt = McpBridgeJson.jsonString(content, "lastActiveAt");
            final String activeDocRaw = McpBridgeJson.jsonMember(content, "activeDocument");
            final String docId = activeDocRaw == null ? null : McpBridgeJson.jsonString(activeDocRaw, "documentId");
            final String docName = activeDocRaw == null ? null : McpBridgeJson.jsonString(activeDocRaw, "name");
            final String docRelativePath =
                    activeDocRaw == null ? null : McpBridgeJson.jsonString(activeDocRaw, "relativePath");
            return new DiscoveredInstance(
                    instanceId,
                    pid,
                    processStartInstant,
                    endpoint,
                    preferredPort,
                    portFallback,
                    startedAt,
                    lastActiveAt,
                    docId,
                    docName,
                    docRelativePath);
        } catch (IOException unavailable) {
            return null;
        }
    }

    private static DiscoveredInstance matchInstance(final List<DiscoveredInstance> instances, final String selector) {
        for (DiscoveredInstance entry : instances) {
            if (matchesInstanceSelector(entry, selector)) {
                return entry;
            }
        }
        return null;
    }

    private static boolean matchesInstanceSelector(final DiscoveredInstance entry, final String selector) {
        if (entry.instanceId != null && entry.instanceId.equals(selector)) {
            return true;
        }
        return entry.pid > 0L && Long.toString(entry.pid).equals(selector);
    }

    private static DiscoveredInstance matchProject(final List<DiscoveredInstance> instances, final String selector) {
        final String needle = selector.strip().toLowerCase(Locale.ROOT);
        DiscoveredInstance partial = null;
        for (DiscoveredInstance entry : instances) {
            if (exactMatch(entry.docId, needle)
                    || exactMatch(entry.docName, needle)
                    || exactMatch(entry.docRelativePath, needle)) {
                return entry;
            }
            if (partial == null
                    && (containsIgnoreCase(entry.docName, needle)
                            || containsIgnoreCase(entry.docRelativePath, needle))) {
                partial = entry;
            }
        }
        return partial;
    }

    private static boolean exactMatch(final String value, final String lowerNeedle) {
        return value != null && value.strip().toLowerCase(Locale.ROOT).equals(lowerNeedle);
    }

    private static boolean containsIgnoreCase(final String value, final String lowerNeedle) {
        return value != null && value.toLowerCase(Locale.ROOT).contains(lowerNeedle);
    }

    private static boolean isProcessAlive(final long pid, final String processStartInstant) {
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

    private static Instant sortTimestamp(final DiscoveredInstance entry) {
        final Instant active = parseInstantOrNull(entry.lastActiveAt);
        if (active != null) return active;
        final Instant started = parseInstantOrNull(entry.startedAt);
        return started != null ? started : Instant.EPOCH;
    }

    private static Instant parseInstantOrNull(final String raw) {
        if (raw == null || raw.isBlank()) return null;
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
}
