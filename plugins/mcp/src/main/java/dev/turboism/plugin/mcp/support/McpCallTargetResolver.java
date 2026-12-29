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
 * Instance discovery, loopback endpoint validation, and {@code mcp.token} loading shared by
 * {@link McpCallCli}.
 *
 * <p>Mirrors the exact discovery, sorting, liveness, and authentication contract of
 * {@code TurboismMcpBridge}, using only {@code java.base} and event-driven {@link WatchService}
 * waits (no polling or timers).</p>
 */
final class McpCallTargetResolver {

    static final String TOKEN_FILE = "mcp.token";
    static final String CONNECTION_FILE = "mcp-connection.json";
    static final String INSTANCES_DIR = "instances";
    static final String ENV_INSTANCE = "TURBOISM_MCP_INSTANCE";
    static final String ENV_PROJECT = "TURBOISM_MCP_PROJECT";
    static final String ENV_ENDPOINT = "TURBOISM_MCP_ENDPOINT";
    static final String ENV_STATE_DIR = "TURBOISM_MCP_STATE_DIR";

    private static final long START_INSTANT_TOLERANCE_MILLIS = 2_000L;

    private McpCallTargetResolver() {}

    record TargetSelector(String endpoint, String instance, String project) {
        static final TargetSelector NONE = new TargetSelector(null, null, null);
    }

    record InstanceEntry(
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

    static String readToken(final Path stateDir) throws IOException {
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

    static String validateLoopbackEndpoint(final String raw) {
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

    static String awaitEndpoint(
            final Path stateDir, final TargetSelector selector, final Duration timeout, final PrintStream notices)
            throws InterruptedException {
        if (selector != null && selector.endpoint() != null) {
            return validateLoopbackEndpoint(selector.endpoint());
        }
        final String immediate = resolveEndpoint(stateDir, selector, notices);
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
            final String found = resolveEndpoint(stateDir, selector, notices);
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
            final String initial = resolveEndpoint(stateDir, selector, notices);
            if (initial != null) {
                return initial;
            }
            for (; ; ) {
                final long remainingNanos = deadline - System.nanoTime();
                if (remainingNanos <= 0L) {
                    final String last = resolveEndpoint(stateDir, selector, notices);
                    if (last != null) {
                        return last;
                    }
                    throw new IllegalStateException("Turboism MCP connection file was not published under " + stateDir);
                }
                final WatchKey key = watchService.poll(remainingNanos, TimeUnit.NANOSECONDS);
                if (key == null) {
                    final String last = resolveEndpoint(stateDir, selector, notices);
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
                    final String found = resolveEndpoint(stateDir, selector, notices);
                    if (found != null) {
                        return found;
                    }
                }
                if (!valid && key.equals(stateKey)) {
                    final String last = resolveEndpoint(stateDir, selector, notices);
                    if (last != null) {
                        return last;
                    }
                    throw new IllegalStateException("Turboism MCP connection file was not published under " + stateDir);
                }
            }
        } catch (IOException | ClosedWatchServiceException unavailable) {
            final String found = resolveEndpoint(stateDir, selector, notices);
            if (found != null) {
                return found;
            }
            throw new IllegalStateException(
                    "Turboism MCP connection file was not published under " + stateDir, unavailable);
        }
    }

    static String resolveEndpoint(final Path stateDir, final TargetSelector selector, final PrintStream notices) {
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
                emitMultiInstanceNotice(notices, selected, liveInstances);
            }
            return selected.endpoint();
        }
        final InstanceEntry legacy = readLegacyConnection(stateDir);
        return legacy == null ? null : legacy.endpoint();
    }

    static List<InstanceEntry> discoverLiveInstances(final Path stateDir) {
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
        live.sort(Comparator.comparing(McpCallTargetResolver::sortTimestamp, Comparator.reverseOrder())
                .thenComparing(entry -> entry.startedAt() == null ? "" : entry.startedAt(), Comparator.reverseOrder())
                .thenComparing(entry -> entry.instanceId() == null ? "" : entry.instanceId()));
        return List.copyOf(live);
    }

    static List<InstanceEntry> discoverLiveInstancesWithFallback(final Path stateDir) {
        final List<InstanceEntry> live = discoverLiveInstances(stateDir);
        if (!live.isEmpty()) {
            return live;
        }
        final InstanceEntry legacy = readLegacyConnection(stateDir);
        return legacy == null ? List.of() : List.of(legacy);
    }

    static String formatInstancesJson(final List<InstanceEntry> instances) {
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
            final PrintStream notices, final InstanceEntry selected, final List<InstanceEntry> all) {
        notices.println("turboism-mcp-call: multiple live Cubism MCP instances detected; selecting most recently"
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

    private static Instant sortTimestamp(final InstanceEntry entry) {
        final Instant active = parseInstantOrNull(entry.lastActiveAt());
        if (active != null) {
            return active;
        }
        final Instant started = parseInstantOrNull(entry.startedAt());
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
}
