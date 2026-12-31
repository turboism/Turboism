package dev.turboism.pluginmanagement;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import dev.turboism.internal.TurboismEndpoints;
import dev.turboism.runtime.json.RuntimeJson;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URLConnection;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * HTTPS client for shared plugin download and like metrics across the web
 * directory and Turboism desktop client.
 */
public final class PluginMetricsClient {

    /** Metrics uri. */
    public static final URI METRICS_URI = URI.create(TurboismEndpoints.PLUGIN_METRICS_URL);
    /** Download uri. */
    public static final URI DOWNLOAD_URI = URI.create(TurboismEndpoints.PLUGIN_METRICS_DOWNLOAD_URL);
    /** Like uri. */
    public static final URI LIKE_URI = URI.create(TurboismEndpoints.PLUGIN_METRICS_LIKE_URL);

    static final String CLIENT_ID_HEADER = "X-Turboism-Client-Id";
    private static final String CLIENT_ID_FILENAME = "plugin-metrics-client-id";
    private static final String CLIENT_ID_RELATIVE_PATH = "state/runtime/plugin-management/" + CLIENT_ID_FILENAME;
    private static final String CLIENT_ID_PREFIX = "desktop-";
    private static final int CLIENT_ID_MIN_LENGTH = 4;
    private static final int CLIENT_ID_MAX_LENGTH = 128;
    private static final Pattern CLIENT_ID_PATTERN =
            Pattern.compile("[A-Za-z0-9._:-]{" + CLIENT_ID_MIN_LENGTH + "," + CLIENT_ID_MAX_LENGTH + "}");
    private static final String CLIENT_SOURCE_VALUE = "client";
    private static final String JSON_CONTENT_TYPE = "application/json";
    private static final int CONNECT_TIMEOUT_MS = (int) Duration.ofSeconds(6).toMillis();
    private static final int READ_TIMEOUT_MS = (int) Duration.ofSeconds(8).toMillis();
    private static final int MAX_RESPONSE_BYTES = 1024 * 1024;
    private static final long THOUSAND_THRESHOLD = 1_000L;
    private static final long MILLION_THRESHOLD = 1_000_000L;
    private static final ObjectMapper JSON = RuntimeJson.strict();

    /**
     * Aggregate download and like counts for one plugin.
     *
     * @param downloads the downloads
     * @param likes the likes
     */
    public record MetricCounts(long downloads, long likes) {
        /** Zero. */
        public static final MetricCounts ZERO = new MetricCounts(0L, 0L);
    }

    /**
     * Full metrics snapshot together with plugin IDs liked by the active desktop client.
     *
     * @param metrics the metrics
     * @param likedIds the liked ids
     */
    public record MetricsSnapshot(Map<String, MetricCounts> metrics, Set<String> likedIds) {
        /** Empty. */
        public static final MetricsSnapshot EMPTY = new MetricsSnapshot(Map.of(), Set.of());

        /**
         * Creates a new {@code MetricsSnapshot} instance.
         *
         * @param metrics the metrics
         * @param likedIds the liked ids
         */
        public MetricsSnapshot {
            metrics = Map.copyOf(Objects.requireNonNull(metrics, "metrics"));
            likedIds = Set.copyOf(Objects.requireNonNull(likedIds, "likedIds"));
        }
    }

    /**
     * Result returned after toggling a plugin like for the current desktop client.
     *
     * @param pluginId the plugin id
     * @param liked whether liked is enabled
     * @param downloads the downloads
     * @param likes the likes
     */
    public record LikeToggleResult(String pluginId, boolean liked, long downloads, long likes) {}

    /** Pluggable HTTP connection factory used by unit tests. */
    @FunctionalInterface
    public interface ConnectionFactory {
        /**
         * Opens an unconnected HTTP connection for one metrics endpoint.
         *
         * @param uri absolute endpoint URI
         * @return an HTTP connection that the client configures and executes
         * @throws IOException if the connection cannot be created
         */
        HttpURLConnection open(URI uri) throws IOException;
    }

    private static final ConnectionFactory DEFAULT_CONNECTION_FACTORY = uri -> {
        final URLConnection opened = uri.toURL().openConnection();
        if (!(opened instanceof HttpURLConnection http)) {
            throw new IOException("URI did not open an HttpURLConnection: " + uri);
        }
        return http;
    };

    private final URI metricsUri;
    private final URI downloadUri;
    private final URI likeUri;
    private final ConnectionFactory connectionFactory;

    /** Creates a metrics client targeting the canonical Turboism directory endpoints. */
    public PluginMetricsClient() {
        this(METRICS_URI, DOWNLOAD_URI, LIKE_URI, DEFAULT_CONNECTION_FACTORY);
    }

    /**
     * Creates a metrics client with custom endpoints and connection factory for testing.
     *
     * @param metricsUri the metrics uri
     * @param downloadUri the download uri
     * @param likeUri the like uri
     * @param connectionFactory the connection factory
     */
    public PluginMetricsClient(
            final URI metricsUri, final URI downloadUri, final URI likeUri, final ConnectionFactory connectionFactory) {
        this.metricsUri = Objects.requireNonNull(metricsUri, "metricsUri");
        this.downloadUri = Objects.requireNonNull(downloadUri, "downloadUri");
        this.likeUri = Objects.requireNonNull(likeUri, "likeUri");
        this.connectionFactory = Objects.requireNonNull(connectionFactory, "connectionFactory");
    }

    /**
     * Formats a non-negative metric counter concisely (for example 42, 1.2k, 3.4M).
     *
     * @param value the value
     * @return the format compact count
     */
    public static String formatCompactCount(final long value) {
        final long safe = Math.max(0L, value);
        if (safe >= MILLION_THRESHOLD) {
            return formatScaled(safe, MILLION_THRESHOLD, "M");
        }
        if (safe >= THOUSAND_THRESHOLD) {
            return formatScaled(safe, THOUSAND_THRESHOLD, "k");
        }
        return Long.toString(safe);
    }

    private static String formatScaled(final long value, final long divisor, final String suffix) {
        final String formatted = String.format(Locale.ROOT, "%.1f", (double) value / divisor);
        return (formatted.endsWith(".0") ? formatted.substring(0, formatted.length() - 2) : formatted) + suffix;
    }

    /**
     * Loads or creates a persistent anonymous installation identifier under {@code home}.
     *
     * @param home the home
     * @return the load or create client id
     */
    public static String loadOrCreateClientId(final Path home) {
        final String generated = CLIENT_ID_PREFIX + UUID.randomUUID();
        if (home == null) {
            return generated;
        }
        final Path idFile = home.resolve(CLIENT_ID_RELATIVE_PATH);
        try {
            if (Files.isRegularFile(idFile)) {
                final String existing =
                        Files.readString(idFile, StandardCharsets.UTF_8).trim();
                if (CLIENT_ID_PATTERN.matcher(existing).matches()) {
                    return existing;
                }
            }
            Files.createDirectories(idFile.getParent());
            Files.writeString(idFile, generated + "\n", StandardCharsets.UTF_8);
            return generated;
        } catch (IOException ignored) {
            return generated;
        }
    }

    /**
     * Fetches current plugin download and like counts plus caller-liked plugin IDs.
     *
     * @param clientId the client id
     * @return the fetch metrics
     * @throws IOException if an error occurs
     */
    public MetricsSnapshot fetchMetrics(final String clientId) throws IOException {
        final HttpURLConnection conn = openConnection(metricsUri, "GET", clientId);
        try {
            final int status = conn.getResponseCode();
            if (status < 200 || status >= 300) {
                throw new IOException("Metrics fetch failed with HTTP " + status);
            }
            final JsonNode root = JSON.readTree(readBoundedResponse(conn));
            final Map<String, MetricCounts> metrics = new HashMap<>();
            final JsonNode metricsNode = root.path("metrics");
            if (metricsNode.isObject()) {
                final var fields = metricsNode.fields();
                while (fields.hasNext()) {
                    final var entry = fields.next();
                    final JsonNode counts = entry.getValue();
                    metrics.put(
                            entry.getKey(),
                            new MetricCounts(
                                    Math.max(0L, counts.path("downloads").asLong(0L)),
                                    Math.max(0L, counts.path("likes").asLong(0L))));
                }
            }
            final Set<String> likedIds = new HashSet<>();
            final JsonNode likedNode = root.path("likedIds");
            if (likedNode.isArray()) {
                for (final JsonNode item : likedNode) {
                    if (item.isTextual() && !item.asText().isBlank()) {
                        likedIds.add(item.asText());
                    }
                }
            }
            return new MetricsSnapshot(metrics, likedIds);
        } finally {
            conn.disconnect();
        }
    }

    /**
     * Records a desktop client plugin install/download event for one release.
     *
     * @param pluginId the plugin id
     * @param version the installed plugin version
     * @param clientId the persistent desktop client id
     * @return the record download
     * @throws IOException if an error occurs
     */
    public MetricCounts recordDownload(final String pluginId, final String version, final String clientId)
            throws IOException {
        Objects.requireNonNull(pluginId, "pluginId");
        Objects.requireNonNull(version, "version");
        Objects.requireNonNull(clientId, "clientId");
        final ObjectNode payload = JSON.createObjectNode();
        payload.put("pluginId", pluginId);
        payload.put("source", CLIENT_SOURCE_VALUE);
        if (!version.isBlank()) {
            payload.put("version", version.trim());
        }
        final HttpURLConnection conn = openConnection(downloadUri, "POST", clientId);
        try {
            writeJsonBody(conn, payload);
            final int status = conn.getResponseCode();
            if (status < 200 || status >= 300) {
                throw new IOException("Download metric POST failed with HTTP " + status);
            }
            final JsonNode root = JSON.readTree(readBoundedResponse(conn));
            return new MetricCounts(
                    Math.max(0L, root.path("downloads").asLong(0L)),
                    Math.max(0L, root.path("likes").asLong(0L)));
        } finally {
            conn.disconnect();
        }
    }

    /**
     * Toggles like status for {@code pluginId} using the persistent desktop client ID.
     *
     * @param pluginId the plugin id
     * @param clientId the client id
     * @return the toggle like
     * @throws IOException if an error occurs
     */
    public LikeToggleResult toggleLike(final String pluginId, final String clientId) throws IOException {
        Objects.requireNonNull(pluginId, "pluginId");
        Objects.requireNonNull(clientId, "clientId");
        final ObjectNode payload = JSON.createObjectNode();
        payload.put("pluginId", pluginId);
        final HttpURLConnection conn = openConnection(likeUri, "POST", clientId);
        try {
            writeJsonBody(conn, payload);
            final int status = conn.getResponseCode();
            if (status < 200 || status >= 300) {
                throw new IOException("Like toggle POST failed with HTTP " + status);
            }
            final JsonNode root = JSON.readTree(readBoundedResponse(conn));
            return new LikeToggleResult(
                    pluginId,
                    root.path("liked").asBoolean(false),
                    Math.max(0L, root.path("downloads").asLong(0L)),
                    Math.max(0L, root.path("likes").asLong(0L)));
        } finally {
            conn.disconnect();
        }
    }

    private HttpURLConnection openConnection(final URI uri, final String method, final String clientId)
            throws IOException {
        final HttpURLConnection conn = connectionFactory.open(uri);
        conn.setRequestMethod(method);
        conn.setConnectTimeout(CONNECT_TIMEOUT_MS);
        conn.setReadTimeout(READ_TIMEOUT_MS);
        conn.setRequestProperty("Accept", JSON_CONTENT_TYPE);
        if (clientId != null && !clientId.isBlank()) {
            conn.setRequestProperty(CLIENT_ID_HEADER, clientId);
        }
        return conn;
    }

    private static void writeJsonBody(final HttpURLConnection conn, final ObjectNode payload) throws IOException {
        final byte[] body = JSON.writeValueAsBytes(payload);
        conn.setDoOutput(true);
        conn.setRequestProperty("Content-Type", JSON_CONTENT_TYPE);
        conn.setFixedLengthStreamingMode(body.length);
        try (OutputStream out = conn.getOutputStream()) {
            out.write(body);
        }
    }

    private static byte[] readBoundedResponse(final HttpURLConnection conn) throws IOException {
        try (InputStream in = conn.getInputStream()) {
            final byte[] bytes = in.readNBytes(MAX_RESPONSE_BYTES + 1);
            if (bytes.length > MAX_RESPONSE_BYTES) {
                throw new IOException("Metrics response exceeded byte limit");
            }
            return bytes;
        }
    }
}
