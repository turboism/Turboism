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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.TimeUnit;

/**
 * Pure {@code java.base} instance discovery, loopback endpoint validation, and {@code mcp.token}
 * loading shared by {@link McpCallCli}, {@code TurboismMcpBridge}, and the standalone single-file
 * bridge assembly.
 *
 * <p>Uses only {@code java.base}, US-ASCII source encoding, symlink-safe file checks
 * ({@link LinkOption#NOFOLLOW_LINKS}), and event-driven {@link WatchService} waits (no polling or
 * timers).</p>
 */
public final class McpCallTargetResolver {

    /** Access token file name inside the MCP state directory. */
    public static final String TOKEN_FILE = "mcp.token";

    /** Legacy single-instance connection metadata file name. */
    public static final String CONNECTION_FILE = "mcp-connection.json";

    /** Subdirectory holding per-instance connection metadata JSON files. */
    public static final String INSTANCES_DIR = "instances";

    /** Environment variable selecting a specific instance ID or PID. */
    public static final String ENV_INSTANCE = "TURBOISM_MCP_INSTANCE";

    /** Environment variable selecting an instance by active document/project. */
    public static final String ENV_PROJECT = "TURBOISM_MCP_PROJECT";

    /** Environment variable specifying an explicit loopback {@code /mcp} endpoint URL. */
    public static final String ENV_ENDPOINT = "TURBOISM_MCP_ENDPOINT";

    /** Environment variable specifying the MCP state directory path. */
    public static final String ENV_STATE_DIR = "TURBOISM_MCP_STATE_DIR";

    /** Default prefix used when emitting multi-instance notices to stderr. */
    public static final String DEFAULT_NOTICE_PREFIX = "turboism-mcp-call";

    /** Maximum allowed drift in milliseconds when matching recorded and live process start instants. */
    public static final long START_INSTANT_TOLERANCE_MILLIS = 2_000L;

    private McpCallTargetResolver() {}

    /**
     * Optional target selection criteria for locating a live MCP instance.
     *
     * @param endpoint optional explicit loopback {@code /mcp} endpoint URL
     * @param instance optional instance identifier or PID selector
     * @param project optional active document id, name, or relative path selector
     */
    public record TargetSelector(String endpoint, String instance, String project) {
        /** Empty selector that routes to the most recently active live instance. */
        public static final TargetSelector NONE = new TargetSelector(null, null, null);
    }

    /**
     * Snapshot of a live Turboism MCP instance discovered from connection metadata.
     *
     * @param instanceId unique instance identifier, or {@code null} for legacy connection files
     * @param pid operating system process identifier of the Cubism Editor host
     * @param processStartInstant ISO-8601 process start timestamp used to detect recycled PIDs
     * @param endpoint validated loopback HTTP {@code /mcp} endpoint URL
     * @param preferredPort configured preferred TCP port for this instance
     * @param portFallback {@code true} when the server bound a fallback port instead of {@code preferredPort}
     * @param startedAt ISO-8601 timestamp when the MCP server started
     * @param lastActiveAt ISO-8601 timestamp of the most recent recorded activity
     * @param docId active document identifier, or {@code null} when none is open
     * @param docName active document display name, or {@code null} when none is open
     * @param docRelativePath active document relative path, or {@code null} when none is open
     */
    public record InstanceEntry(
            String instanceId,
            long pid,
            String processStartInstant,
            String endpoint,
            int preferredPort,
            boolean portFallback,
            String startedAt,
            String lastActiveAt,
            String docId,
            String docName,
            String docRelativePath) {}

    /**
     * Reads and strips the persisted MCP bearer token from {@code stateDir/mcp.token}, rejecting
     * symlinks and empty files.
     *
     * @param stateDir MCP state directory containing {@link #TOKEN_FILE}
     * @return non-empty stripped bearer token
     * @throws IOException if the token file is missing, is a symlink, cannot be read, or is empty
     */
    public static String readToken(final Path stateDir) throws IOException {
        final Path tokenPath = stateDir.resolve(TOKEN_FILE);
        if (!Files.isRegularFile(tokenPath, LinkOption.NOFOLLOW_LINKS) || Files.isSymbolicLink(tokenPath)) {
            throw new IOException("MCP access token file not found at " + tokenPath);
        }
        final String token = Files.readString(tokenPath, StandardCharsets.UTF_8).strip();
        if (token.isEmpty()) {
            throw new IOException("MCP access token file is empty at " + tokenPath);
        }
        return token;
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
     * Waits until an MCP endpoint matching {@code selector} is published under {@code stateDir} or
     * {@code timeout} elapses, using {@link #DEFAULT_NOTICE_PREFIX} for multi-instance notices.
     *
     * @param stateDir MCP state directory containing connection files
     * @param selector optional target selector
     * @param timeout maximum duration to wait for discovery
     * @param notices optional stream for multi-instance selection notices
     * @return validated loopback {@code /mcp} endpoint URL
     * @throws InterruptedException if interrupted while waiting for watch events
     */
    public static String awaitEndpoint(
            final Path stateDir, final TargetSelector selector, final Duration timeout, final PrintStream notices)
            throws InterruptedException {
        return awaitEndpoint(stateDir, selector, timeout, notices, DEFAULT_NOTICE_PREFIX);
    }

    /**
     * Waits until an MCP endpoint matching {@code selector} is published under {@code stateDir} or
     * {@code timeout} elapses.
     *
     * @param stateDir MCP state directory containing connection files
     * @param selector optional target selector
     * @param timeout maximum duration to wait for discovery
     * @param notices optional stream for multi-instance selection notices
     * @param noticePrefix prefix prepended to multi-instance selection notices
     * @return validated loopback {@code /mcp} endpoint URL
     * @throws InterruptedException if interrupted while waiting for watch events
     */
    public static String awaitEndpoint(
            final Path stateDir,
            final TargetSelector selector,
            final Duration timeout,
            final PrintStream notices,
            final String noticePrefix)
            throws InterruptedException {
        if (selector != null && selector.endpoint() != null) {
            return validateLoopbackEndpoint(selector.endpoint());
        }
        final String immediate = resolveEndpoint(stateDir, selector, notices, noticePrefix);
        if (immediate != null) {
            return immediate;
        }
        if (timeout == null || timeout.isZero() || timeout.isNegative()) {
            throw new IllegalStateException("Turboism MCP connection file was not published under " + stateDir);
        }
        final long deadline = System.nanoTime() + timeout.toNanos();
        final Path instancesDir = stateDir.resolve(INSTANCES_DIR);
        try {
            if (!Files.isDirectory(stateDir)) {
                Files.createDirectories(stateDir);
            }
        } catch (IOException unavailable) {
            final String found = resolveEndpoint(stateDir, selector, notices, noticePrefix);
            if (found != null) {
                return found;
            }
            throw new IllegalStateException(
                    "Turboism MCP connection file was not published under " + stateDir, unavailable);
        }
        try (WatchService watchService = stateDir.getFileSystem().newWatchService()) {
            final WatchKey stateKey = stateDir.register(
                    watchService,
                    StandardWatchEventKinds.ENTRY_CREATE,
                    StandardWatchEventKinds.ENTRY_MODIFY,
                    StandardWatchEventKinds.OVERFLOW);
            WatchKey instancesKey = registerInstancesWatch(watchService, instancesDir);
            final String initial = resolveEndpoint(stateDir, selector, notices, noticePrefix);
            if (initial != null) {
                return initial;
            }
            for (; ; ) {
                final long remainingNanos = deadline - System.nanoTime();
                if (remainingNanos <= 0L) {
                    final String last = resolveEndpoint(stateDir, selector, notices, noticePrefix);
                    if (last != null) {
                        return last;
                    }
                    throw new IllegalStateException("Turboism MCP connection file was not published under " + stateDir);
                }
                final WatchKey key = watchService.poll(remainingNanos, TimeUnit.NANOSECONDS);
                if (key == null) {
                    final String last = resolveEndpoint(stateDir, selector, notices, noticePrefix);
                    if (last != null) {
                        return last;
                    }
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
                    final String found = resolveEndpoint(stateDir, selector, notices, noticePrefix);
                    if (found != null) {
                        return found;
                    }
                }
                if (!valid && key.equals(stateKey)) {
                    final String last = resolveEndpoint(stateDir, selector, notices, noticePrefix);
                    if (last != null) {
                        return last;
                    }
                    throw new IllegalStateException("Turboism MCP connection file was not published under " + stateDir);
                }
            }
        } catch (IOException | ClosedWatchServiceException unavailable) {
            final String found = resolveEndpoint(stateDir, selector, notices, noticePrefix);
            if (found != null) {
                return found;
            }
            throw new IllegalStateException(
                    "Turboism MCP connection file was not published under " + stateDir, unavailable);
        }
    }

    /**
     * Resolves an MCP endpoint immediately without blocking, using {@link #DEFAULT_NOTICE_PREFIX}
     * for multi-instance notices.
     *
     * @param stateDir MCP state directory containing connection files
     * @param selector optional target selector
     * @param notices optional stream for multi-instance selection notices
     * @return matching endpoint URL, or {@code null} when none is currently available
     */
    public static String resolveEndpoint(
            final Path stateDir, final TargetSelector selector, final PrintStream notices) {
        return resolveEndpoint(stateDir, selector, notices, DEFAULT_NOTICE_PREFIX);
    }

    /**
     * Resolves an MCP endpoint immediately without blocking.
     *
     * @param stateDir MCP state directory containing connection files
     * @param selector optional target selector
     * @param notices optional stream for multi-instance selection notices
     * @param noticePrefix prefix prepended to multi-instance selection notices
     * @return matching endpoint URL, or {@code null} when none is currently available
     */
    public static String resolveEndpoint(
            final Path stateDir, final TargetSelector selector, final PrintStream notices, final String noticePrefix) {
        final TargetSelector effective = selector == null ? TargetSelector.NONE : selector;
        if (effective.endpoint() != null) {
            return validateLoopbackEndpoint(effective.endpoint());
        }
        final List<InstanceEntry> liveInstances = discoverLiveInstances(stateDir);
        if (effective.instance() != null) {
            final InstanceEntry matched = matchInstance(liveInstances, effective.instance());
            if (matched != null) {
                return matched.endpoint();
            }
            final InstanceEntry legacy = readLegacyConnection(stateDir);
            if (legacy != null && matchesInstanceSelector(legacy, effective.instance())) {
                return legacy.endpoint();
            }
            return null;
        }
        if (effective.project() != null) {
            final InstanceEntry matched = matchProject(liveInstances, effective.project());
            return matched == null ? null : matched.endpoint();
        }
        if (!liveInstances.isEmpty()) {
            final InstanceEntry selected = liveInstances.get(0);
            if (liveInstances.size() > 1 && notices != null) {
                emitMultiInstanceNotice(notices, noticePrefix, selected, liveInstances);
            }
            return selected.endpoint();
        }
        final InstanceEntry legacy = readLegacyConnection(stateDir);
        return legacy == null ? null : legacy.endpoint();
    }

    /**
     * Discovers all live MCP instances registered under {@code stateDir/instances}, reclaiming
     * stale entries whose host process is no longer alive.
     *
     * @param stateDir MCP state directory
     * @return immutable list of live instances ordered by most recent activity
     */
    public static List<InstanceEntry> discoverLiveInstances(final Path stateDir) {
        final Path instancesDir = stateDir.resolve(INSTANCES_DIR);
        if (!Files.isDirectory(instancesDir, LinkOption.NOFOLLOW_LINKS) || Files.isSymbolicLink(instancesDir)) {
            return List.of();
        }
        final List<InstanceEntry> live = new ArrayList<>();
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(instancesDir, "*.json")) {
            for (Path file : stream) {
                if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS) || Files.isSymbolicLink(file)) {
                    continue;
                }
                final InstanceEntry entry = parseInstanceFile(file);
                if (entry == null) {
                    continue;
                }
                if (!isProcessAlive(entry.pid(), entry.processStartInstant())) {
                    deleteStaleFileQuietly(file);
                    continue;
                }
                live.add(entry);
            }
        } catch (IOException ignored) {
            return List.of();
        }
        live.sort(Comparator.comparing(
                        (InstanceEntry entry) -> sortTimestamp(entry.lastActiveAt(), entry.startedAt()),
                        Comparator.reverseOrder())
                .thenComparing(entry -> entry.startedAt() == null ? "" : entry.startedAt(), Comparator.reverseOrder())
                .thenComparing(entry -> entry.instanceId() == null ? "" : entry.instanceId()));
        return List.copyOf(live);
    }

    /**
     * Discovers live MCP instances and falls back to the legacy {@code mcp-connection.json} file
     * when none exist.
     *
     * @param stateDir MCP state directory
     * @return immutable list of discovered instances
     */
    public static List<InstanceEntry> discoverLiveInstancesWithFallback(final Path stateDir) {
        final List<InstanceEntry> live = discoverLiveInstances(stateDir);
        if (!live.isEmpty()) {
            return live;
        }
        final InstanceEntry legacy = readLegacyConnection(stateDir);
        return legacy == null ? List.of() : List.of(legacy);
    }

    /**
     * Serializes a list of discovered MCP instances as a JSON array string.
     *
     * @param instances discovered instances to format
     * @return JSON array representation
     */
    public static String formatInstancesJson(final List<InstanceEntry> instances) {
        final List<Map<String, Object>> out = new ArrayList<>(instances.size());
        for (final InstanceEntry entry : instances) {
            final LinkedHashMap<String, Object> item = new LinkedHashMap<>();
            if (entry.instanceId() != null) {
                item.put("instanceId", entry.instanceId());
            }
            item.put("pid", entry.pid());
            item.put("endpoint", entry.endpoint());
            item.put("preferredPort", entry.preferredPort());
            item.put("portFallback", entry.portFallback());
            if (entry.startedAt() != null) {
                item.put("startedAt", entry.startedAt());
            }
            if (entry.lastActiveAt() != null) {
                item.put("lastActiveAt", entry.lastActiveAt());
            }
            if (entry.docId() != null && entry.docName() != null && entry.docRelativePath() != null) {
                final LinkedHashMap<String, Object> doc = new LinkedHashMap<>();
                doc.put("documentId", entry.docId());
                doc.put("name", entry.docName());
                doc.put("relativePath", entry.docRelativePath());
                item.put("activeDocument", doc);
            }
            out.add(item);
        }
        return McpBridgeHelpCodec.toJson(out);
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

    private static void emitMultiInstanceNotice(
            final PrintStream notices,
            final String noticePrefix,
            final InstanceEntry selected,
            final List<InstanceEntry> all) {
        final String prefix =
                noticePrefix == null || noticePrefix.isBlank() ? DEFAULT_NOTICE_PREFIX : noticePrefix.strip();
        notices.println(prefix + ": multiple live Cubism MCP instances detected; selecting most recently"
                + " active instance " + describeInstance(selected)
                + " (use --instance or --project to target a specific window):");
        for (InstanceEntry entry : all) {
            notices.println("  - " + describeInstance(entry));
        }
    }

    private static String describeInstance(final InstanceEntry entry) {
        final StringBuilder out = new StringBuilder();
        out.append(entry.instanceId() != null ? entry.instanceId() : ("pid-" + entry.pid()));
        out.append(" (pid=").append(entry.pid()).append(", endpoint=").append(entry.endpoint());
        if (entry.docName() != null && !entry.docName().isBlank()) {
            out.append(", document=").append(entry.docName());
        }
        out.append(')');
        return out.toString();
    }

    private static InstanceEntry readLegacyConnection(final Path stateDir) {
        final Path file = stateDir.resolve(CONNECTION_FILE);
        if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS) || Files.isSymbolicLink(file)) {
            return null;
        }
        final InstanceEntry entry = parseInstanceFile(file);
        if (entry == null) {
            return null;
        }
        if (entry.pid() > 0L && !isProcessAlive(entry.pid(), entry.processStartInstant())) {
            return null;
        }
        return entry;
    }

    private static InstanceEntry parseInstanceFile(final Path file) {
        try {
            final String content = Files.readString(file, StandardCharsets.UTF_8);
            final Object decoded = McpBridgeHelpCodec.parseJson(content);
            if (!(decoded instanceof Map<?, ?> raw)) {
                return null;
            }
            final Map<String, Object> obj = McpBridgeHelpCodec.asStringMap(raw);
            final String endpoint = optString(obj.get("endpoint"));
            if (endpoint == null || !isValidLoopbackEndpoint(endpoint)) {
                return null;
            }
            final String instanceId = optString(obj.get("instanceId"));
            final long pid = longVal(obj.get("pid"), 0L);
            final String processStartInstant = optString(obj.get("processStartInstant"));
            final int preferredPort = (int) longVal(obj.get("preferredPort"), 0L);
            final boolean portFallback = Boolean.TRUE.equals(obj.get("portFallback"));
            final String startedAt = optString(obj.get("startedAt"));
            final String lastActiveAt = optString(obj.get("lastActiveAt"));
            String docId = null;
            String docName = null;
            String docRelativePath = null;
            if (obj.get("activeDocument") instanceof Map<?, ?> rawDoc) {
                final Map<String, Object> doc = McpBridgeHelpCodec.asStringMap(rawDoc);
                docId = optString(doc.get("documentId"));
                docName = optString(doc.get("name"));
                docRelativePath = optString(doc.get("relativePath"));
            }
            return new InstanceEntry(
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
        } catch (IOException | IllegalArgumentException unavailable) {
            return null;
        }
    }

    private static boolean isValidLoopbackEndpoint(final String raw) {
        try {
            validateLoopbackEndpoint(raw);
            return true;
        } catch (IllegalArgumentException invalid) {
            return false;
        }
    }

    private static String optString(final Object value) {
        return value instanceof String s && !s.isBlank() ? s : null;
    }

    private static long longVal(final Object value, final long fallback) {
        if (value instanceof Number n) {
            return n.longValue();
        }
        return fallback;
    }

    private static InstanceEntry matchInstance(final List<InstanceEntry> instances, final String selector) {
        for (InstanceEntry entry : instances) {
            if (matchesInstanceSelector(entry, selector)) {
                return entry;
            }
        }
        return null;
    }

    private static boolean matchesInstanceSelector(final InstanceEntry entry, final String selector) {
        if (entry.instanceId() != null && entry.instanceId().equals(selector)) {
            return true;
        }
        return entry.pid() > 0L && Long.toString(entry.pid()).equals(selector);
    }

    private static InstanceEntry matchProject(final List<InstanceEntry> instances, final String selector) {
        final String needle = selector.strip().toLowerCase(Locale.ROOT);
        InstanceEntry partial = null;
        for (InstanceEntry entry : instances) {
            if (exactMatch(entry.docId(), needle)
                    || exactMatch(entry.docName(), needle)
                    || exactMatch(entry.docRelativePath(), needle)) {
                return entry;
            }
            if (partial == null
                    && (containsIgnoreCase(entry.docName(), needle)
                            || containsIgnoreCase(entry.docRelativePath(), needle))) {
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

    /**
     * Returns the effective sorting timestamp for an instance, preferring {@code lastActiveAt},
     * falling back to {@code startedAt}, and defaulting to {@link Instant#EPOCH}.
     *
     * @param lastActiveAt ISO-8601 last activity timestamp, or {@code null}
     * @param startedAt ISO-8601 server start timestamp, or {@code null}
     * @return parsed timestamp, or {@link Instant#EPOCH} when neither is valid
     */
    public static Instant sortTimestamp(final String lastActiveAt, final String startedAt) {
        final Instant active = parseInstantOrNull(lastActiveAt);
        if (active != null) {
            return active;
        }
        final Instant started = parseInstantOrNull(startedAt);
        return started != null ? started : Instant.EPOCH;
    }

    /**
     * Parses an ISO-8601 instant string, returning {@code null} when {@code raw} is null, blank,
     * or invalid.
     *
     * @param raw candidate ISO-8601 timestamp string
     * @return parsed {@link Instant}, or {@code null} when absent or malformed
     */
    public static Instant parseInstantOrNull(final String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return Instant.parse(raw.strip());
        } catch (DateTimeParseException invalid) {
            return null;
        }
    }

    /**
     * Best-effort deletion of a stale regular non-symlink file, silently ignoring I/O failures.
     *
     * @param file path to the stale file to reclaim
     */
    public static void deleteStaleFileQuietly(final Path file) {
        try {
            if (Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS) && !Files.isSymbolicLink(file)) {
                Files.deleteIfExists(file);
            }
        } catch (IOException ignored) {
            // Best-effort lazy reclamation.
        }
    }
}
