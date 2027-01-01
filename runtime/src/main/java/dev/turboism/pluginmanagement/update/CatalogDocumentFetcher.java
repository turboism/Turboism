package dev.turboism.pluginmanagement.update;

import dev.turboism.core.version.PluginVersion;
import dev.turboism.delivery.http.HttpBoundedBodies;
import dev.turboism.delivery.http.HttpConnectionFactory;
import dev.turboism.delivery.http.HttpDeadlines;
import dev.turboism.delivery.http.HttpSecurityDefaults;
import dev.turboism.internal.TurboismEndpoints;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Bounded HTTPS document and metadata fetcher for the Plugin Directory catalog, READMEs,
 * changelogs, and first-party release notes.
 */
public final class CatalogDocumentFetcher {

    /** Canonical HTTPS endpoint for the complete v2 catalog. */
    public static final URI CATALOG_URI = URI.create(TurboismEndpoints.PLUGIN_CATALOG_URL);

    /** Canonical HTTPS endpoint for the detached v2 catalog signature envelope. */
    public static final URI SIGNATURE_URI = URI.create(TurboismEndpoints.PLUGIN_CATALOG_SIGNATURE_URL);

    /** Canonical HTTPS endpoint for plugin download/like metrics. */
    public static final URI METRICS_URI = URI.create(TurboismEndpoints.PLUGIN_METRICS_URL);

    /** Canonical HTTPS endpoint for recording a plugin download. */
    public static final URI METRICS_DOWNLOAD_URI = URI.create(TurboismEndpoints.PLUGIN_METRICS_DOWNLOAD_URL);

    /** Canonical HTTPS endpoint for toggling a plugin like. */
    public static final URI METRICS_LIKE_URI = URI.create(TurboismEndpoints.PLUGIN_METRICS_LIKE_URL);

    /** Canonical HTTPS prefix for API-served plugin artifacts. */
    public static final String ARTIFACTS_API_PREFIX = TurboismEndpoints.PLUGIN_ARTIFACTS_API_PREFIX;

    /** Canonical HTTPS prefix for CDN-served plugin artifacts. */
    public static final String ARTIFACTS_CDN_PREFIX = TurboismEndpoints.PLUGIN_ARTIFACTS_CDN_PREFIX;

    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(10);
    private static final Duration RAW_README_TIMEOUT = Duration.ofSeconds(6);
    private static final int MAX_RELEASE_NOTES_BYTES = 262_144;
    private static final Pattern README_SEGMENT_PATTERN = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._+-]*");
    private static final Set<String> HTML_MEDIA_TYPES = Set.of("text/html", "application/xhtml+xml");
    private static final String HTML_DOCTYPE_PREFIX = "<!doctype html";
    private static final String HTML_TAG_PREFIX = "<html";
    private static final String UTF8_BOM = "\uFEFF";
    private static final int HTML_PREFIX_PROBE_LENGTH = 32;

    private CatalogDocumentFetcher() {}

    /**
     * Bounded raw HTTP response payload with optional ETag and Content-Type headers.
     *
     * @param statusCode HTTP status code
     * @param body response body bytes
     * @param etag optional trimmed ETag header
     * @param contentType optional trimmed Content-Type header
     */
    public record RawResponse(int statusCode, byte[] body, Optional<String> etag, Optional<String> contentType) {}

    /**
     * Fetches a bounded response body over HTTPS with strict security defaults and an absolute deadline.
     *
     * @param connectionFactory HTTP connection factory
     * @param uri target URI
     * @param accept Accept header value
     * @param etag optional ETag for conditional GET ({@code If-None-Match})
     * @param maxBytes maximum accepted body bytes
     * @param deadlineNanos absolute monotonic deadline in nanoseconds
     * @return raw response status, body, and headers
     * @throws IOException if the request fails, times out, or exceeds {@code maxBytes}
     */
    public static RawResponse fetchBytes(
            final HttpConnectionFactory connectionFactory,
            final URI uri,
            final String accept,
            final Optional<String> etag,
            final int maxBytes,
            final long deadlineNanos)
            throws IOException {
        checkDeadline(deadlineNanos);
        final HttpURLConnection connection = connectionFactory.open(uri);
        try {
            HttpSecurityDefaults.configureWithDeadline(connection, "GET", CONNECT_TIMEOUT, deadlineNanos);
            connection.setRequestProperty("Accept", accept);
            connection.setRequestProperty("Accept-Encoding", "identity");
            etag.filter(value -> !value.isBlank())
                    .ifPresent(value -> connection.setRequestProperty("If-None-Match", value));

            final int status = connection.getResponseCode();
            checkDeadline(deadlineNanos);
            HttpSecurityDefaults.rejectCompressedContentEncoding(connection);
            final long contentLength = connection.getContentLengthLong();
            if (contentLength > maxBytes) {
                throw new IOException("response Content-Length " + contentLength + " exceeds cap " + maxBytes);
            }
            final byte[] body;
            if (status == HttpURLConnection.HTTP_NOT_MODIFIED) {
                try (InputStream stream = connection.getInputStream()) {
                    body = readBounded(stream, 0, deadlineNanos);
                }
            } else {
                try (InputStream stream = status >= 400 ? connection.getErrorStream() : connection.getInputStream()) {
                    body = readBounded(stream, maxBytes, deadlineNanos);
                }
            }
            final Optional<String> responseEtag = Optional.ofNullable(connection.getHeaderField("ETag"))
                    .map(String::trim)
                    .filter(value -> !value.isEmpty());
            final Optional<String> responseContentType = Optional.ofNullable(connection.getContentType())
                    .map(String::trim)
                    .filter(value -> !value.isEmpty());
            return new RawResponse(status, body, responseEtag, responseContentType);
        } finally {
            HttpSecurityDefaults.disconnectQuietly(connection);
        }
    }

    /**
     * Fetches a versioned remote Markdown document (README or CHANGELOG) from the Plugin Directory.
     *
     * @param connectionFactory HTTP connection factory
     * @param catalogUri canonical catalog URI used to resolve relative generation paths
     * @param allowedHosts allowlisted hosts for remote documents
     * @param requestDeadline overall client request deadline
     * @param catalogVersion verified catalog generation number
     * @param pluginId dotted plugin identifier
     * @param version release version string
     * @param locale preferred display locale
     * @param subdir generation subdirectory ({@code "readmes"} or {@code "changelogs"})
     * @param fileBaseName base file name ({@code "README"} or {@code "CHANGELOG"})
     * @param maxBytes maximum accepted body bytes
     * @param docDeadline per-document timeout cap
     * @param docLabel human-readable document label for error messages
     * @return Markdown text when present, or empty on HTTP 404 / HTML fallback
     * @throws IOException if path/host validation fails or the bounded HTTPS fetch fails
     */
    public static Optional<String> fetchCatalogDocument(
            final HttpConnectionFactory connectionFactory,
            final URI catalogUri,
            final Set<String> allowedHosts,
            final Duration requestDeadline,
            final long catalogVersion,
            final String pluginId,
            final String version,
            final Locale locale,
            final String subdir,
            final String fileBaseName,
            final int maxBytes,
            final Duration docDeadline,
            final String docLabel)
            throws IOException {
        Objects.requireNonNull(pluginId, "pluginId");
        Objects.requireNonNull(version, "version");
        Objects.requireNonNull(locale, "locale");
        if (catalogVersion < 1L) {
            return Optional.empty();
        }
        if (!isSafeReadmeSegment(pluginId) || !isSafeReadmeSegment(version)) {
            throw new IOException("Invalid plugin " + docLabel + " path segment");
        }
        final String generationId = String.format(Locale.ROOT, "%08d", catalogVersion);
        final String language = locale.getLanguage();
        final String suffix = Set.of("zh", "ja", "ko").contains(language) ? "_" + language : "";
        final Duration effectiveBudget = requestDeadline.compareTo(docDeadline) < 0 ? requestDeadline : docDeadline;
        final long deadline = HttpDeadlines.deadlineNanos(effectiveBudget);
        final List<String> variants = suffix.isEmpty() ? List.of("") : List.of(suffix, "");
        for (String variant : variants) {
            final String relativePath = "generations/" + generationId + "/" + subdir + "/" + pluginId + "/" + version
                    + "/" + fileBaseName + variant + ".md";
            final URI docUri = catalogUri.resolve(relativePath);
            validateReadmeUri(docUri, catalogUri, allowedHosts);
            final RawResponse response = fetchBytes(
                    connectionFactory,
                    docUri,
                    "text/markdown, text/plain;q=0.9",
                    Optional.empty(),
                    maxBytes,
                    deadline);
            if (response.statusCode() == HttpURLConnection.HTTP_NOT_FOUND) {
                continue;
            }
            if (response.statusCode() != HttpURLConnection.HTTP_OK) {
                throw new IOException("Plugin " + docLabel + " request failed: HTTP " + response.statusCode());
            }
            final String markdown = new String(response.body(), StandardCharsets.UTF_8);
            if (isHtmlDocumentResponse(response.contentType(), markdown)) {
                continue;
            }
            if (!markdown.isBlank()) {
                return Optional.of(markdown);
            }
        }
        return Optional.empty();
    }

    /**
     * Reads optional first-party release notes from the source revision recorded in the signed catalog.
     *
     * @param connectionFactory HTTP connection factory
     * @param requestDeadline overall client request deadline
     * @param official whether the plugin is first-party official
     * @param repository plugin repository URL
     * @param slug plugin slug
     * @param sourceRevision optional 40-hex commit SHA
     * @param installedVersion currently installed version
     * @param targetVersion target release version
     * @param locale preferred display locale
     * @return extracted Markdown release notes, or empty string
     * @throws IOException if the bounded HTTPS read fails
     */
    public static String fetchReleaseNotes(
            final HttpConnectionFactory connectionFactory,
            final Duration requestDeadline,
            final boolean official,
            final String repository,
            final String slug,
            final Optional<String> sourceRevision,
            final PluginVersion installedVersion,
            final PluginVersion targetVersion,
            final Locale locale)
            throws IOException {
        final String revision = sourceRevision.orElse("");
        if (!official
                || !TurboismEndpoints.GITHUB_REPO_URL.equalsIgnoreCase(repository)
                || !revision.matches("[0-9a-f]{40}")
                || !slug.matches("[a-z0-9][a-z0-9-]*")) {
            return "";
        }
        final String language = locale.getLanguage();
        final String suffix = Set.of("zh", "ja", "ko").contains(language) ? "_" + language : "";
        final long deadline = HttpDeadlines.deadlineNanos(requestDeadline);
        for (String variant : suffix.isEmpty() ? List.of("") : List.of(suffix, "")) {
            final String path = "plugins/" + slug + "/README" + variant + ".md";
            final RawResponse response = fetchReadme(connectionFactory, revision, path, deadline);
            if (response.statusCode() == HttpURLConnection.HTTP_NOT_FOUND) {
                continue;
            }
            if (response.statusCode() != HttpURLConnection.HTTP_OK) {
                throw new IOException("Plugin release notes request failed: HTTP " + response.statusCode());
            }
            final String notes = PluginReleaseNotes.extract(
                    new String(response.body(), StandardCharsets.UTF_8), installedVersion, targetVersion);
            if (!notes.isBlank()) {
                return notes;
            }
        }
        return "";
    }

    private static RawResponse fetchReadme(
            final HttpConnectionFactory connectionFactory,
            final String revision,
            final String path,
            final long deadline)
            throws IOException {
        try {
            final RawResponse raw = fetchBytes(
                    connectionFactory,
                    URI.create(TurboismEndpoints.GITHUB_RAW_CONTENT_PREFIX + revision + "/" + path),
                    "text/plain",
                    Optional.empty(),
                    MAX_RELEASE_NOTES_BYTES,
                    Math.min(deadline, HttpDeadlines.deadlineNanos(RAW_README_TIMEOUT)));
            if (raw.statusCode() == HttpURLConnection.HTTP_OK || raw.statusCode() == HttpURLConnection.HTTP_NOT_FOUND) {
                return raw;
            }
        } catch (IOException unavailableRawHost) {
            checkDeadline(deadline);
        }
        // The content API serves the same commit-pinned file when the raw hostname is unreachable.
        return fetchBytes(
                connectionFactory,
                URI.create(TurboismEndpoints.GITHUB_API_CONTENTS_PREFIX + path + "?ref=" + revision),
                "application/vnd.github.raw+json",
                Optional.empty(),
                MAX_RELEASE_NOTES_BYTES,
                deadline);
    }

    private static byte[] readBounded(final InputStream stream, final int maxBytes, final long deadlineNanos)
            throws IOException {
        return HttpBoundedBodies.readBounded(
                stream,
                maxBytes,
                HttpBoundedBodies.DEFAULT_BUFFER_BYTES,
                () -> checkDeadline(deadlineNanos),
                "response body exceeds cap of " + maxBytes + " bytes",
                "catalog request was interrupted");
    }

    private static void checkDeadline(final long deadlineNanos) throws IOException {
        HttpDeadlines.checkDeadline(
                deadlineNanos, "catalog request was interrupted", "catalog request exceeded deadline");
    }

    private static boolean isHtmlDocumentResponse(final Optional<String> contentType, final String body) {
        if (contentType.isPresent()) {
            final String rawType = contentType.get().toLowerCase(Locale.ROOT);
            final int semicolon = rawType.indexOf(';');
            final String mediaType = (semicolon >= 0 ? rawType.substring(0, semicolon) : rawType).trim();
            if (HTML_MEDIA_TYPES.contains(mediaType)) {
                return true;
            }
        }
        if (body == null || body.isBlank()) {
            return false;
        }
        final String stripped = body.startsWith(UTF8_BOM) ? body.substring(1).stripLeading() : body.stripLeading();
        final String lowerPrefix = stripped.substring(0, Math.min(stripped.length(), HTML_PREFIX_PROBE_LENGTH))
                .toLowerCase(Locale.ROOT);
        return lowerPrefix.startsWith(HTML_DOCTYPE_PREFIX) || lowerPrefix.startsWith(HTML_TAG_PREFIX);
    }

    private static boolean isSafeReadmeSegment(final String value) {
        return value.length() <= 128
                && !value.contains("..")
                && README_SEGMENT_PATTERN.matcher(value).matches();
    }

    private static void validateReadmeUri(final URI uri, final URI catalogUri, final Set<String> allowedHosts)
            throws IOException {
        if (!"https".equalsIgnoreCase(uri.getScheme())
                || uri.getHost() == null
                || uri.getHost().isBlank()
                || (uri.getPort() != -1 && uri.getPort() != 443)
                || uri.getUserInfo() != null
                || uri.getRawQuery() != null
                || uri.getRawFragment() != null) {
            throw new IOException("unapproved plugin README URI: " + uri);
        }
        final String host = uri.getHost().toLowerCase(Locale.ROOT);
        final String catalogHost = catalogUri.getHost().toLowerCase(Locale.ROOT);
        if (!allowedHosts.contains(host) && !catalogHost.equals(host)) {
            throw new IOException("unapproved plugin README host: " + host);
        }
    }
}
