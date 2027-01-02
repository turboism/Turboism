package dev.turboism.pluginmanagement;

import dev.turboism.core.io.Sha256;
import dev.turboism.delivery.http.HttpConnectionFactory;
import dev.turboism.delivery.http.HttpDeadlines;
import dev.turboism.delivery.http.HttpRedirectPolicy;
import dev.turboism.delivery.http.HttpSecurityDefaults;
import dev.turboism.pluginmanagement.update.CatalogDocumentFetcher;
import dev.turboism.runtime.exec.RuntimeThreads;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.SocketTimeoutException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.regex.Pattern;

/**
 * HTTPS-only transport client for the Plugin Directory v2 catalog, detached signature,
 * and verified JAR artifacts via the official API/CDN with GitHub Release fallback.
 */
public final class PluginCatalogClient {

    /** Canonical HTTPS endpoint for the complete v2 catalog. */
    public static final URI CATALOG_URI = CatalogDocumentFetcher.CATALOG_URI;

    /** Canonical HTTPS endpoint for the detached v2 catalog signature envelope. */
    public static final URI SIGNATURE_URI = CatalogDocumentFetcher.SIGNATURE_URI;

    /** Accept header value for the v2 catalog endpoint. */
    public static final String CATALOG_ACCEPT = "application/vnd.turboism.plugin-catalog+json;version=2";

    /** Accept header value for the v2 signature endpoint. */
    public static final String SIGNATURE_ACCEPT = "application/vnd.turboism.plugin-catalog-signature+json;version=2";

    /** Approved hosts for initial GitHub Release artifact downloads and CDN redirect hops. */
    public static final Set<String> ALLOWED_ARTIFACT_HOSTS =
            Set.of("github.com", "release-assets.githubusercontent.com", "objects.githubusercontent.com");

    /** Approved hosts for remote catalog Markdown README previews. */
    public static final Set<String> ALLOWED_README_HOSTS = Set.of("plugin.turboism.dev");

    /** Maximum byte size accepted for a remote plugin README document (256 KiB). */
    public static final int MAX_README_BYTES = 262_144;

    /** Maximum byte size accepted for a remote plugin CHANGELOG document (64 KiB). */
    public static final int MAX_CHANGELOG_BYTES = 65_536;

    /** Short per-request timeout budget for remote plugin README previews. */
    public static final Duration README_DEADLINE = Duration.ofSeconds(8);

    /** Short per-request timeout budget for remote plugin CHANGELOG previews. */
    public static final Duration CHANGELOG_DEADLINE = Duration.ofSeconds(8);

    /** Default per-request deadline. */
    public static final Duration DEFAULT_REQUEST_DEADLINE = Duration.ofMinutes(2);

    /** Total artifact budget, including redirects, retry and local writes. */
    public static final Duration DEFAULT_ARTIFACT_DEADLINE = Duration.ofMinutes(5);

    private static final Duration READ_IDLE_TIMEOUT = Duration.ofSeconds(30);

    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(10);
    private static final Duration MIRROR_DEADLINE = Duration.ofSeconds(15);
    private static final Set<Integer> MIRROR_UNAVAILABLE_STATUSES = Set.of(403, 404, 408, 410, 429);
    private static final int MAX_REDIRECTS = 5;
    private static final Pattern GITHUB_RELEASE_PATH = Pattern.compile(
            "/[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+/releases/download/[^/?#]+/[A-Za-z0-9][A-Za-z0-9._-]*\\.(?:jar|zip)");
    private static final Pattern SHA256_PATTERN = Pattern.compile("[0-9a-f]{64}");
    private static final Pattern JAR_FILE_NAME_PATTERN = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._-]*\\.jar");
    private static final Pattern ZIP_FILE_NAME_PATTERN = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._-]*\\.zip");
    private static final int ARTIFACT_READ_BUFFER_BYTES = 16 * 1024;
    private static final int ARTIFACT_WRITE_BUFFER_BYTES = 64 * 1024;
    private static final int CANCEL_DISCONNECT_WORKERS = 2;
    private static final int CANCEL_DISCONNECT_QUEUE_CAPACITY = 16;
    private static final long CANCEL_DISCONNECT_KEEP_ALIVE_SECONDS = 30L;
    private static final String CANCEL_DISCONNECT_THREAD_PREFIX = RuntimeThreads.THREAD_NAME_PREFIX + "-catalog-cancel";
    private static final ThreadPoolExecutor CANCEL_DISCONNECT_EXECUTOR = createCancelDisconnectExecutor();

    private static ThreadPoolExecutor createCancelDisconnectExecutor() {
        final ThreadPoolExecutor lane = RuntimeThreads.fixedLane(
                CANCEL_DISCONNECT_WORKERS,
                CANCEL_DISCONNECT_QUEUE_CAPACITY,
                RuntimeThreads.daemonThreads(CANCEL_DISCONNECT_THREAD_PREFIX));
        lane.setKeepAliveTime(CANCEL_DISCONNECT_KEEP_ALIVE_SECONDS, TimeUnit.SECONDS);
        lane.allowCoreThreadTimeOut(true);
        return lane;
    }

    private final URI catalogUri;
    private final URI signatureUri;
    private final Duration requestDeadline;
    private final Duration artifactDeadline;
    private final int artifactAttempts;
    private final HttpConnectionFactory connectionFactory;

    /** Creates a client targeting the canonical {@code plugin.turboism.dev} v2 endpoints. */
    public PluginCatalogClient() {
        this(
                CATALOG_URI,
                SIGNATURE_URI,
                DEFAULT_REQUEST_DEADLINE,
                DEFAULT_ARTIFACT_DEADLINE,
                HttpConnectionFactory.defaultFactory(),
                2);
    }

    /**
     * Creates a client with custom endpoints, request deadline, and connection factory.
     *
     * @param catalogUri the catalog uri
     * @param signatureUri the signature uri
     * @param requestDeadline the request deadline
     * @param connectionFactory the connection factory
     */
    public PluginCatalogClient(
            final URI catalogUri,
            final URI signatureUri,
            final Duration requestDeadline,
            final HttpConnectionFactory connectionFactory) {
        this(catalogUri, signatureUri, requestDeadline, requestDeadline, connectionFactory, 1);
    }

    /**
     * Creates a client with separate catalog and artifact budgets. Connections honor the supplied factory's proxy policy.
     *
     * @param catalogUri the catalog uri
     * @param signatureUri the signature uri
     * @param requestDeadline the request deadline
     * @param artifactDeadline the artifact deadline
     * @param connectionFactory the connection factory
     */
    public PluginCatalogClient(
            final URI catalogUri,
            final URI signatureUri,
            final Duration requestDeadline,
            final Duration artifactDeadline,
            final HttpConnectionFactory connectionFactory) {
        this(catalogUri, signatureUri, requestDeadline, artifactDeadline, connectionFactory, 2);
    }

    private PluginCatalogClient(
            final URI catalogUri,
            final URI signatureUri,
            final Duration requestDeadline,
            final Duration artifactDeadline,
            final HttpConnectionFactory connectionFactory,
            final int artifactAttempts) {
        this.catalogUri = requireStrictHttpsEndpoint(catalogUri, "catalogUri");
        this.signatureUri = requireStrictHttpsEndpoint(signatureUri, "signatureUri");
        this.requestDeadline = Objects.requireNonNull(requestDeadline, "requestDeadline");
        this.artifactDeadline = Objects.requireNonNull(artifactDeadline, "artifactDeadline");
        this.artifactAttempts = artifactAttempts;
        this.connectionFactory = Objects.requireNonNull(connectionFactory, "connectionFactory");
        if (requestDeadline.isZero() || requestDeadline.isNegative()) {
            throw new IllegalArgumentException("requestDeadline must be positive");
        }
        if (artifactDeadline.isZero() || artifactDeadline.isNegative()) {
            throw new IllegalArgumentException("artifactDeadline must be positive");
        }
    }

    /**
     * Byte progress; completion still requires hash and package validation.
     *
     * @param receivedBytes the received bytes
     * @param totalBytes the total bytes
     */
    public record DownloadProgress(long receivedBytes, long totalBytes) {}

    /** Cancellation for one installation. Disconnecting never blocks the caller's UI thread. */
    public static final class DownloadControl {
        private enum State {
            ACTIVE,
            CANCELLED,
            COMMITTED
        }

        private final AtomicReference<State> state = new AtomicReference<>(State.ACTIVE);
        private final AtomicReference<HttpURLConnection> connection = new AtomicReference<>();
        private final Object childrenLock = new Object();
        private final Set<DownloadControl> children = new HashSet<>();

        /**
         * Creates a child control whose cancellation is immediately triggered when this parent
         * control is cancelled (or immediately if this parent is already cancelled).
         * Closing the returned handle deregisters the child from the parent.
         */
        ChildControl createChild() {
            final DownloadControl child = new DownloadControl();
            final boolean alreadyCancelled;
            synchronized (childrenLock) {
                alreadyCancelled = state.get() == State.CANCELLED;
                if (!alreadyCancelled) {
                    children.add(child);
                }
            }
            if (alreadyCancelled) {
                child.cancel();
            }
            return new ChildControl(this, child);
        }

        private void removeChild(final DownloadControl child) {
            synchronized (childrenLock) {
                children.remove(child);
            }
        }

        /**
         * Requests cancellation until the installation starts committing files.
         *
         * @return {@code true} if cancel
         */
        public boolean cancel() {
            final List<DownloadControl> childrenToCancel;
            synchronized (childrenLock) {
                if (!state.compareAndSet(State.ACTIVE, State.CANCELLED)) return false;
                childrenToCancel = children.isEmpty() ? List.of() : List.copyOf(children);
                children.clear();
            }
            final HttpURLConnection active = connection.get();
            if (active != null) {
                try {
                    CompletableFuture.runAsync(
                            () -> HttpSecurityDefaults.disconnectQuietly(active), CANCEL_DISCONNECT_EXECUTOR);
                } catch (RejectedExecutionException ignored) {
                    // Cancellation state is already recorded; drop only the best-effort async disconnect.
                }
            }
            for (DownloadControl child : childrenToCancel) {
                child.cancel();
            }
            return true;
        }

        /** AutoCloseable registration handle for a child {@link DownloadControl}. */
        static final class ChildControl implements AutoCloseable {
            private final DownloadControl parent;
            private final DownloadControl control;

            private ChildControl(final DownloadControl parent, final DownloadControl control) {
                this.parent = parent;
                this.control = control;
            }

            DownloadControl control() {
                return control;
            }

            @Override
            public void close() {
                parent.removeChild(control);
            }
        }

        /**
         * Returns whether cancellation was accepted.
         *
         * @return {@code true} if is cancelled
         */
        public boolean isCancelled() {
            return state.get() == State.CANCELLED;
        }

        /**
         * Ends cancellation admission immediately before applying or journalling an installation.
         *
         * @return {@code true} if begin commit succeeds
         */
        public boolean beginCommit() {
            return state.compareAndSet(State.ACTIVE, State.COMMITTED);
        }

        /**
         * Returns whether cancellation can still be requested.
         *
         * @return {@code true} if can cancel
         */
        public boolean canCancel() {
            return state.get() == State.ACTIVE;
        }
    }

    /** Stable download failure code for actionable market feedback. */
    public static final class DownloadFailure extends IOException {
        /** Code. */
        private final String code;

        private DownloadFailure(final String code, final String message, final Throwable cause) {
            super(message, cause);
            this.code = code;
        }

        /**
         * Returns the failed download stage or verification code.
         *
         * @return the code
         */
        public String code() {
            return code;
        }
    }

    /**
     * Returns the configured HTTPS catalog endpoint.
     *
     * @return the catalog uri
     */
    public URI catalogUri() {
        return catalogUri;
    }

    /**
     * Returns the configured HTTPS signature endpoint.
     *
     * @return the signature uri
     */
    public URI signatureUri() {
        return signatureUri;
    }

    /**
     * Reads optional first-party release notes from the source revision recorded in the signed catalog.
     * Missing translations fall back to English; this display-only request never changes update admission.
     *
     * @param update verified planned release
     * @param locale preferred display language
     * @return Markdown changes after the installed version and through the target version, or empty
     * @throws IOException when the bounded HTTPS read fails
     */
    public String fetchReleaseNotes(final PluginAutoUpdatePlanner.PlannedUpdate update, final Locale locale)
            throws IOException {
        return CatalogDocumentFetcher.fetchReleaseNotes(
                connectionFactory,
                requestDeadline,
                update.plugin().isOfficial(),
                update.plugin().repository(),
                update.plugin().slug(),
                update.release().sourceRevision(),
                update.installedVersion(),
                update.targetVersion(),
                locale);
    }

    /**
     * Fetches a versioned remote Markdown README from the Plugin Directory over strict HTTPS.
     *
     * <p>Tries the localized README variant ({@code README_zh.md}, {@code README_ja.md},
     * {@code README_ko.md}) before falling back to {@code README.md}. Enforces strict HTTPS,
     * approved host allowlist, bounded byte size ({@link #MAX_README_BYTES}), and short timeout.
     *
     * @param catalogVersion verified catalog generation number ({@code >= 1})
     * @param pluginId dotted plugin identifier
     * @param version release version string
     * @param locale preferred display locale
     * @return Markdown text when present on the server, or {@link Optional#empty()} on HTTP 404
     * @throws IOException when the bounded HTTPS fetch fails or host validation rejects the URI
     */
    public Optional<String> fetchCatalogReadme(
            final long catalogVersion, final String pluginId, final String version, final Locale locale)
            throws IOException {
        return CatalogDocumentFetcher.fetchCatalogDocument(
                connectionFactory,
                catalogUri,
                ALLOWED_README_HOSTS,
                requestDeadline,
                catalogVersion,
                pluginId,
                version,
                locale,
                "readmes",
                "README",
                MAX_README_BYTES,
                README_DEADLINE,
                "README");
    }

    /**
     * Fetches a versioned remote Markdown CHANGELOG from the Plugin Directory over strict HTTPS.
     *
     * <p>Tries the localized CHANGELOG variant ({@code CHANGELOG_zh.md}, {@code CHANGELOG_ja.md},
     * {@code CHANGELOG_ko.md}) before falling back to {@code CHANGELOG.md}. Enforces strict HTTPS,
     * approved host allowlist, bounded byte size ({@link #MAX_CHANGELOG_BYTES}), and short timeout.
     *
     * @param catalogVersion verified catalog generation number ({@code >= 1})
     * @param pluginId dotted plugin identifier
     * @param version release version string
     * @param locale preferred display locale
     * @return Markdown text when present on the server, or {@link Optional#empty()} on HTTP 404 or HTML fallback
     * @throws IOException when the bounded HTTPS fetch fails, exceeds size cap, or host/path validation rejects the URI
     */
    public Optional<String> fetchCatalogChangelog(
            final long catalogVersion, final String pluginId, final String version, final Locale locale)
            throws IOException {
        return CatalogDocumentFetcher.fetchCatalogDocument(
                connectionFactory,
                catalogUri,
                ALLOWED_README_HOSTS,
                requestDeadline,
                catalogVersion,
                pluginId,
                version,
                locale,
                "changelogs",
                "CHANGELOG",
                MAX_CHANGELOG_BYTES,
                CHANGELOG_DEADLINE,
                "CHANGELOG");
    }

    /**
     * Fetches the v2 catalog and its detached signature, honoring {@code etag} revalidation.
     *
     * @param etag optional previously cached ETag header value
     * @return {@link CatalogFetchResult.NotModified} on HTTP 304, or {@link CatalogFetchResult.Fetched} on HTTP 200
     * @throws IOException when the network request, status code, encoding, or size bound fails
     */
    public CatalogFetchResult fetchCatalog(final Optional<String> etag) throws IOException {
        Objects.requireNonNull(etag, "etag");
        final long deadlineNanos = HttpDeadlines.deadlineNanos(requestDeadline);
        final CatalogDocumentFetcher.RawResponse catalogResponse = CatalogDocumentFetcher.fetchBytes(
                connectionFactory,
                catalogUri,
                CATALOG_ACCEPT,
                etag,
                PluginCatalogVerifier.MAX_CATALOG_BYTES,
                deadlineNanos);
        if (catalogResponse.statusCode() == HttpURLConnection.HTTP_NOT_MODIFIED) {
            if (catalogResponse.body().length != 0) {
                throw new IOException("HTTP 304 response must not carry a body");
            }
            return new CatalogFetchResult.NotModified(catalogResponse.etag().or(() -> etag));
        }
        if (catalogResponse.statusCode() != HttpURLConnection.HTTP_OK) {
            throw new IOException("catalog request failed with HTTP " + catalogResponse.statusCode());
        }
        if (catalogResponse.body().length == 0) {
            throw new IOException("catalog response body is empty");
        }
        final CatalogDocumentFetcher.RawResponse signatureResponse = CatalogDocumentFetcher.fetchBytes(
                connectionFactory,
                signatureUri,
                SIGNATURE_ACCEPT,
                Optional.empty(),
                PluginCatalogVerifier.MAX_SIGNATURE_BYTES,
                deadlineNanos);
        if (signatureResponse.statusCode() != HttpURLConnection.HTTP_OK) {
            throw new IOException("signature request failed with HTTP " + signatureResponse.statusCode());
        }
        if (signatureResponse.body().length == 0) {
            throw new IOException("signature response body is empty");
        }
        return new CatalogFetchResult.Fetched(catalogResponse.body(), signatureResponse.body(), catalogResponse.etag());
    }

    /**
     * Downloads an immutable plugin JAR directly from GitHub. Callers with an Ed25519-verified
     * catalog artifact should use the artifact overload to enable the official API/CDN route.
     *
     * @param artifactUrl initial HTTPS GitHub Release artifact URL
     * @param expectedSize exact expected JAR/ZIP size in bytes (`1..32 MiB`)
     * @param expectedSha256 expected lowercase 64-hex SHA-256 digest
     * @param destination target file path to write
     * @throws IOException when host admission, redirect bounds, size, or SHA-256 verification fails
     */
    public void downloadArtifact(
            final URI artifactUrl, final long expectedSize, final String expectedSha256, final Path destination)
            throws IOException {
        downloadArtifact(artifactUrl, expectedSize, expectedSha256, destination, new DownloadControl(), ignored -> {});
    }

    /**
     * Downloads a verified artifact with cancellable, worker-thread progress notifications.
     *
     * @param artifactUrl the artifact url
     * @param expectedSize the expected size
     * @param expectedSha256 the expected sha256
     * @param destination the destination
     * @param control the control
     * @param progress the progress
     * @throws IOException if an error occurs
     */
    public void downloadArtifact(
            final URI artifactUrl,
            final long expectedSize,
            final String expectedSha256,
            final Path destination,
            final DownloadControl control,
            final Consumer<DownloadProgress> progress)
            throws IOException {
        Objects.requireNonNull(artifactUrl, "artifactUrl");
        final String acceptMediaType =
                artifactUrl.getRawPath() != null && artifactUrl.getRawPath().endsWith(".zip")
                        ? PluginCatalog.CatalogArtifact.MEDIA_TYPE_ZIP
                        : PluginCatalog.CatalogArtifact.MEDIA_TYPE;
        downloadArtifact(
                artifactUrl, expectedSize, expectedSha256, destination, control, progress, null, acceptMediaType);
    }

    /**
     * Downloads a JAR described by an already Ed25519-verified catalog, trying the official API/CDN
     * before the original signed GitHub URL. Both routes verify the full size and SHA-256.
     *
     * @param artifact artifact from a verified catalog release, including its signed file name
     * @param destination target file path to write
     * @throws IOException when download or byte verification fails
     */
    public void downloadArtifact(final PluginCatalog.CatalogArtifact artifact, final Path destination)
            throws IOException {
        downloadArtifact(artifact, destination, new DownloadControl(), ignored -> {});
    }

    /**
     * Downloads an already verified catalog artifact with cancellation and worker-thread progress.
     * Mirror transport and byte verification failures restart from the signed GitHub source.
     *
     * @param artifact artifact from an Ed25519-verified catalog release
     * @param destination target file path to write
     * @param control cancellation shared across both routes
     * @param progress observer of received bytes for the current attempt
     * @throws IOException when download or byte verification fails
     */
    public void downloadArtifact(
            final PluginCatalog.CatalogArtifact artifact,
            final Path destination,
            final DownloadControl control,
            final Consumer<DownloadProgress> progress)
            throws IOException {
        Objects.requireNonNull(artifact, "artifact");
        final String fileName = artifact.fileName();
        final String mediaType = artifact.mediaType();
        final Pattern expectedPattern;
        if (PluginCatalog.CatalogArtifact.MEDIA_TYPE.equals(mediaType)) {
            expectedPattern = JAR_FILE_NAME_PATTERN;
        } else if (PluginCatalog.CatalogArtifact.MEDIA_TYPE_ZIP.equals(mediaType)) {
            expectedPattern = ZIP_FILE_NAME_PATTERN;
        } else {
            throw new IOException("unsupported catalog artifact mediaType: " + mediaType);
        }
        if (fileName.length() > 255 || !expectedPattern.matcher(fileName).matches()) {
            throw new IOException("invalid catalog artifact fileName: " + fileName);
        }
        downloadArtifact(
                URI.create(artifact.url()),
                artifact.size(),
                artifact.sha256(),
                destination,
                control,
                progress,
                fileName,
                mediaType);
    }

    private void downloadArtifact(
            final URI artifactUrl,
            final long expectedSize,
            final String expectedSha256,
            final Path destination,
            final DownloadControl control,
            final Consumer<DownloadProgress> progress,
            final String signedFileName,
            final String acceptMediaType)
            throws IOException {
        Objects.requireNonNull(artifactUrl, "artifactUrl");
        Objects.requireNonNull(expectedSha256, "expectedSha256");
        Objects.requireNonNull(destination, "destination");
        Objects.requireNonNull(control, "control");
        Objects.requireNonNull(progress, "progress");
        Objects.requireNonNull(acceptMediaType, "acceptMediaType");
        if (expectedSize <= 0L || expectedSize > PluginCatalogVerifier.MAX_ARTIFACT_BYTES) {
            throw new IOException("expected artifact size is outside the 1..32 MiB bound: " + expectedSize);
        }
        if (!SHA256_PATTERN.matcher(expectedSha256).matches()) {
            throw new IOException("expectedSha256 must be lowercase 64-hex");
        }
        validateInitialArtifactUri(artifactUrl);

        final long deadlineNanos = HttpDeadlines.deadlineNanos(artifactDeadline);
        if (signedFileName != null) {
            final URI mirror =
                    URI.create(CatalogDocumentFetcher.ARTIFACTS_API_PREFIX + expectedSha256 + "/" + signedFileName);
            final URI cdn =
                    URI.create(CatalogDocumentFetcher.ARTIFACTS_CDN_PREFIX + expectedSha256 + "/" + signedFileName);
            // Reserve most of the total budget for the original source if the mirror is missing or invalid.
            final long mirrorNanos =
                    Math.min(MIRROR_DEADLINE.toNanos(), Math.max(1, HttpDeadlines.remainingNanos(deadlineNanos) / 3));
            try {
                downloadAttempt(
                        mirror,
                        expectedSize,
                        expectedSha256,
                        destination,
                        control,
                        progress,
                        System.nanoTime() + mirrorNanos,
                        cdn,
                        acceptMediaType);
                return;
            } catch (DownloadFailure failure) {
                if (!mirrorUnavailable(failure)) throw failure;
                checkDownload(deadlineNanos, control);
                notifyProgress(progress, 0, expectedSize);
            }
        }
        for (int attempt = 1; ; attempt++) {
            try {
                downloadAttempt(
                        artifactUrl,
                        expectedSize,
                        expectedSha256,
                        destination,
                        control,
                        progress,
                        deadlineNanos,
                        null,
                        acceptMediaType);
                return;
            } catch (DownloadFailure failure) {
                if (attempt >= artifactAttempts
                        || control.isCancelled()
                        || !(failure.code().equals("PLUGIN_DOWNLOAD_RESPONSE_TIMEOUT")
                                || failure.code().equals("PLUGIN_DOWNLOAD_READ_TIMEOUT"))) throw failure;
                checkDownload(deadlineNanos, control);
            }
        }
    }

    private static boolean mirrorUnavailable(final DownloadFailure failure) {
        return switch (failure.code()) {
            case "PLUGIN_MIRROR_UNAVAILABLE",
                    "PLUGIN_DOWNLOAD_RESPONSE_TIMEOUT",
                    "PLUGIN_DOWNLOAD_READ_TIMEOUT",
                    "PLUGIN_DOWNLOAD_CONNECTION_FAILED",
                    "PLUGIN_DOWNLOAD_READ_FAILED",
                    "PLUGIN_ARTIFACT_SIZE_MISMATCH",
                    "PLUGIN_ARTIFACT_HASH_MISMATCH",
                    "PLUGIN_DOWNLOAD_DEADLINE_EXCEEDED" -> true;
            default -> false;
        };
    }

    private void downloadAttempt(
            final URI artifactUrl,
            final long expectedSize,
            final String expectedSha256,
            final Path destination,
            final DownloadControl control,
            final Consumer<DownloadProgress> progress,
            final long deadlineNanos,
            final URI approvedCdn,
            final String acceptMediaType)
            throws IOException {
        URI currentUri = artifactUrl;
        for (int redirects = 0; ; redirects++) {
            checkDownload(deadlineNanos, control);
            final HttpURLConnection connection;
            try {
                connection = connectionFactory.open(currentUri);
            } catch (IOException failure) {
                checkDownload(deadlineNanos, control);
                throw new DownloadFailure(
                        "PLUGIN_DOWNLOAD_CONNECTION_FAILED",
                        "Cannot connect to " + currentUri.getHost() + ": " + failure.getMessage(),
                        failure);
            }
            control.connection.set(connection);
            try {
                checkDownload(deadlineNanos, control);
                HttpSecurityDefaults.configureWithIdleReadCap(
                        connection, "GET", CONNECT_TIMEOUT, READ_IDLE_TIMEOUT, deadlineNanos);
                connection.setRequestProperty("Accept", acceptMediaType);
                connection.setRequestProperty("Accept-Encoding", "identity");

                final int status;
                try {
                    status = connection.getResponseCode();
                } catch (SocketTimeoutException failure) {
                    checkDownload(deadlineNanos, control);
                    throw new DownloadFailure(
                            "PLUGIN_DOWNLOAD_RESPONSE_TIMEOUT",
                            "Timed out connecting or waiting for HTTPS response from " + currentUri.getHost(),
                            failure);
                } catch (IOException failure) {
                    checkDownload(deadlineNanos, control);
                    throw new DownloadFailure(
                            "PLUGIN_DOWNLOAD_CONNECTION_FAILED",
                            "Cannot connect to " + currentUri.getHost() + ": " + failure.getMessage(),
                            failure);
                }
                checkDownload(deadlineNanos, control);
                if (HttpRedirectPolicy.isRedirect(status)) {
                    currentUri = HttpRedirectPolicy.resolveNextHop(
                            connection,
                            currentUri,
                            status,
                            redirects,
                            MAX_REDIRECTS,
                            (hop, redirectStatus, nextUri) -> {
                                if (approvedCdn != null) {
                                    if (hop != 0
                                            || redirectStatus != HttpURLConnection.HTTP_MOVED_TEMP
                                            || !approvedCdn.equals(nextUri)) {
                                        throw new IOException("unapproved plugin CDN redirect: " + nextUri);
                                    }
                                } else {
                                    validateRedirectArtifactUri(nextUri);
                                }
                            });
                    continue;
                }
                if (status != HttpURLConnection.HTTP_OK) {
                    throw new DownloadFailure(
                            approvedCdn != null
                                            && (MIRROR_UNAVAILABLE_STATUSES.contains(status)
                                                    || (status >= 500 && status <= 599))
                                    ? "PLUGIN_MIRROR_UNAVAILABLE"
                                    : "PLUGIN_DOWNLOAD_HTTP_FAILED",
                            "Artifact download failed with HTTP " + status,
                            null);
                }
                HttpSecurityDefaults.rejectCompressedContentEncoding(connection);
                final long contentLength = connection.getContentLengthLong();
                if (contentLength >= 0L && contentLength != expectedSize) {
                    throw new DownloadFailure(
                            "PLUGIN_ARTIFACT_SIZE_MISMATCH",
                            "PLUGIN_ARTIFACT_SIZE_MISMATCH: Content-Length " + contentLength + " != " + expectedSize,
                            null);
                }
                final InputStream stream;
                try {
                    stream = connection.getInputStream();
                } catch (IOException failure) {
                    checkDownload(deadlineNanos, control);
                    throw new DownloadFailure(
                            "PLUGIN_DOWNLOAD_READ_FAILED",
                            "Cannot read plugin download from " + currentUri.getHost(),
                            failure);
                }
                try (InputStream input = stream) {
                    streamAndVerifyArtifact(
                            input,
                            expectedSize,
                            expectedSha256,
                            destination,
                            deadlineNanos,
                            connection,
                            control,
                            progress);
                }
                return;
            } finally {
                control.connection.compareAndSet(connection, null);
                HttpSecurityDefaults.disconnectQuietly(connection);
            }
        }
    }

    private static void setDownloadReadTimeout(final HttpURLConnection connection, final long deadlineNanos) {
        connection.setReadTimeout(
                HttpDeadlines.boundedTimeoutMillis(READ_IDLE_TIMEOUT, HttpDeadlines.remainingNanos(deadlineNanos)));
    }

    private static void checkDownload(final long deadlineNanos, final DownloadControl control) throws DownloadFailure {
        if (control.isCancelled() || Thread.currentThread().isInterrupted()) {
            throw new DownloadFailure("PLUGIN_DOWNLOAD_CANCELLED", "Plugin download cancelled", null);
        }
        if (HttpDeadlines.remainingNanos(deadlineNanos) <= 0L) {
            throw new DownloadFailure(
                    "PLUGIN_DOWNLOAD_DEADLINE_EXCEEDED", "Plugin download exceeded its total time budget", null);
        }
    }

    private static void streamAndVerifyArtifact(
            final InputStream input,
            final long expectedSize,
            final String expectedSha256,
            final Path destination,
            final long deadlineNanos,
            final HttpURLConnection connection,
            final DownloadControl control,
            final Consumer<DownloadProgress> progress)
            throws IOException {
        if (input == null) {
            throw new DownloadFailure(
                    "PLUGIN_ARTIFACT_SIZE_MISMATCH",
                    "PLUGIN_ARTIFACT_SIZE_MISMATCH: empty artifact response stream",
                    null);
        }
        final MessageDigest digest = Sha256.digest();
        long total = 0L;
        final byte[] buffer = new byte[ARTIFACT_READ_BUFFER_BYTES];
        boolean completed = false;
        boolean opened = false;
        try {
            try (OutputStream output = new java.io.BufferedOutputStream(
                    Files.newOutputStream(
                            destination,
                            StandardOpenOption.CREATE,
                            StandardOpenOption.TRUNCATE_EXISTING,
                            StandardOpenOption.WRITE),
                    ARTIFACT_WRITE_BUFFER_BYTES)) {
                opened = true;
                notifyProgress(progress, 0, expectedSize);
                for (int read; ; ) {
                    checkDownload(deadlineNanos, control);
                    setDownloadReadTimeout(connection, deadlineNanos);
                    try {
                        read = input.read(buffer);
                    } catch (SocketTimeoutException failure) {
                        checkDownload(deadlineNanos, control);
                        throw new DownloadFailure(
                                "PLUGIN_DOWNLOAD_READ_TIMEOUT", "Plugin download stopped receiving data", failure);
                    } catch (IOException failure) {
                        checkDownload(deadlineNanos, control);
                        throw new DownloadFailure(
                                "PLUGIN_DOWNLOAD_READ_FAILED",
                                "Plugin download interrupted: " + failure.getMessage(),
                                failure);
                    }
                    checkDownload(deadlineNanos, control);
                    if (read < 0) break;
                    if (read == 0) continue;
                    if (read > expectedSize - total) {
                        throw new DownloadFailure(
                                "PLUGIN_ARTIFACT_SIZE_MISMATCH",
                                "PLUGIN_ARTIFACT_SIZE_MISMATCH: stream exceeded expected size " + expectedSize,
                                null);
                    }
                    digest.update(buffer, 0, read);
                    output.write(buffer, 0, read);
                    total += read;
                    notifyProgress(progress, total, expectedSize);
                }
                if (total != expectedSize) {
                    throw new DownloadFailure(
                            "PLUGIN_ARTIFACT_SIZE_MISMATCH",
                            "PLUGIN_ARTIFACT_SIZE_MISMATCH: read " + total + " bytes, expected " + expectedSize,
                            null);
                }
                final byte[] actualHash = digest.digest();
                final byte[] expectedHash = HexFormat.of().parseHex(expectedSha256);
                if (!MessageDigest.isEqual(expectedHash, actualHash)) {
                    throw new DownloadFailure(
                            "PLUGIN_ARTIFACT_HASH_MISMATCH",
                            "PLUGIN_ARTIFACT_HASH_MISMATCH: downloaded JAR SHA-256 mismatch",
                            null);
                }
            } catch (DownloadFailure failure) {
                throw failure;
            } catch (IOException failure) {
                throw new DownloadFailure(
                        "PLUGIN_DOWNLOAD_WRITE_FAILED",
                        "Cannot write plugin download: " + failure.getMessage(),
                        failure);
            }
            checkDownload(deadlineNanos, control);
            completed = true;
        } finally {
            if (!completed && opened) {
                try {
                    Files.deleteIfExists(destination);
                } catch (IOException failure) {
                    throw new DownloadFailure(
                            "PLUGIN_DOWNLOAD_WRITE_FAILED", "Cannot discard rejected plugin download", failure);
                }
            }
        }
    }

    private static void notifyProgress(
            final Consumer<DownloadProgress> progress, final long received, final long total) {
        try {
            progress.accept(new DownloadProgress(received, total));
        } catch (RuntimeException ignored) {
            // A UI observer must not alter artifact verification or installation.
        }
    }

    /**
     * Validates that {@code uri} is a strict HTTPS endpoint without credentials, query, or fragment.
     *
     * @param uri the uri
     * @param name the name
     * @return the require strict https endpoint
     */
    public static URI requireStrictHttpsEndpoint(final URI uri, final String name) {
        Objects.requireNonNull(uri, name);
        if (!"https".equalsIgnoreCase(uri.getScheme())
                || uri.getHost() == null
                || uri.getHost().isBlank()
                || uri.getUserInfo() != null
                || uri.getRawQuery() != null
                || uri.getRawFragment() != null) {
            throw new IllegalArgumentException(
                    name + " must be an https URI without credentials, query, or fragment: " + uri);
        }
        return uri;
    }

    /**
     * Validates that an initial artifact download URL targets an approved GitHub Release path over HTTPS.
     *
     * @param uri the uri
     * @throws IOException if an error occurs
     */
    public static void validateInitialArtifactUri(final URI uri) throws IOException {
        Objects.requireNonNull(uri, "uri");
        if (!"https".equalsIgnoreCase(uri.getScheme())
                || uri.getHost() == null
                || !"github.com".equalsIgnoreCase(uri.getHost())
                || (uri.getPort() != -1 && uri.getPort() != 443)
                || uri.getUserInfo() != null
                || uri.getRawQuery() != null
                || uri.getRawFragment() != null
                || uri.getRawPath() == null
                || !GITHUB_RELEASE_PATH.matcher(uri.getRawPath()).matches()) {
            throw new IOException("unapproved artifact download URL: " + uri);
        }
    }

    private static void validateRedirectArtifactUri(final URI uri) throws IOException {
        if (!"https".equalsIgnoreCase(uri.getScheme())
                || uri.getHost() == null
                || (uri.getPort() != -1 && uri.getPort() != 443)
                || uri.getUserInfo() != null
                || uri.getRawFragment() != null) {
            throw new IOException("unapproved redirect URI: " + uri);
        }
        final String host = uri.getHost().toLowerCase(Locale.ROOT);
        if (!ALLOWED_ARTIFACT_HOSTS.contains(host)) {
            throw new IOException("unapproved redirect host: " + host);
        }
    }

    /** Outcome of a catalog fetch with ETag revalidation. */
    public sealed interface CatalogFetchResult permits CatalogFetchResult.Fetched, CatalogFetchResult.NotModified {

        /**
         * HTTP 200 outcome carrying fresh catalog bytes, signature bytes, and optional ETag.
         *
         * @param catalogBytes the catalog bytes
         * @param signatureBytes the signature bytes
         * @param etag the etag
         */
        record Fetched(byte[] catalogBytes, byte[] signatureBytes, Optional<String> etag)
                implements CatalogFetchResult {
            /**
             * Creates a new {@code Fetched} instance.
             *
             * @param catalogBytes the catalog bytes
             * @param signatureBytes the signature bytes
             * @param etag the etag
             */
            public Fetched {
                catalogBytes =
                        Objects.requireNonNull(catalogBytes, "catalogBytes").clone();
                signatureBytes =
                        Objects.requireNonNull(signatureBytes, "signatureBytes").clone();
                etag = Objects.requireNonNull(etag, "etag");
            }
        }

        /**
         * HTTP 304 outcome indicating the cached catalog remains current.
         *
         * @param etag the etag
         */
        record NotModified(Optional<String> etag) implements CatalogFetchResult {
            /**
             * Creates a new {@code NotModified} instance.
             *
             * @param etag the etag
             */
            public NotModified {
                etag = Objects.requireNonNull(etag, "etag");
            }
        }
    }
}
