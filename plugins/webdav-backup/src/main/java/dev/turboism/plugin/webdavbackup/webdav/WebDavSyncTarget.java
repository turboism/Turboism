package dev.turboism.plugin.webdavbackup.webdav;

import dev.turboism.sdk.cubism.backup.BackupArtifactHandle;
import dev.turboism.sdk.cubism.backup.BackupSyncTarget;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.security.cert.X509Certificate;
import java.time.Duration;
import java.time.Instant;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.Set;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509TrustManager;
import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;
import org.xml.sax.SAXException;

/**
 * Minimal JDK-only WebDAV {@link BackupSyncTarget}: MKCOL collection creation,
 * PROPFIND existence probe and Depth 1 listing, PUT upload, streaming GET
 * download, and DELETE, with bounded retry and backoff for 5xx/network
 * failures.
 *
 * <p>Safety: credentials are only ever sent in the {@code Authorization}
 * header; URLs, status codes, and file names may be logged, but never the
 * password (see {@link WebDavConfig#toString()}). Redirects are never
 * followed, so the Authorization header can never be re-issued to another
 * origin; a 3xx response is a fail-closed diagnostic. Zero third-party
 * dependencies ({@code java.net.http} and JDK XML parsers with XXE disabled).</p>
 */
public final class WebDavSyncTarget implements BackupSyncTarget, AutoCloseable {

    private static final String DAV_NAMESPACE = "DAV:";

    private static final String DAV_DEPTH_0_PROBE =
            "<?xml version=\"1.0\"?>" + "<d:propfind xmlns:d=\"DAV:\"><d:prop><d:resourcetype/></d:prop></d:propfind>";

    private static final String DAV_DEPTH_1_LIST = "<?xml version=\"1.0\" encoding=\"utf-8\"?>"
            + "<d:propfind xmlns:d=\"DAV:\"><d:prop>"
            + "<d:resourcetype/><d:getcontentlength/><d:getlastmodified/>"
            + "</d:prop></d:propfind>";

    private static final int DOWNLOAD_BUFFER_BYTES = 16 * 1024;

    /**
     * Supplies a fresh {@link OutputStream} for each streaming {@link #download}
     * attempt so retries never append onto a partial previous attempt.
     */
    @FunctionalInterface
    public interface StreamSink {
        /**
         * Opens a fresh destination stream for one download attempt.
         *
         * @return an open output stream that the caller will close
         * @throws IOException if the destination stream cannot be opened
         */
        OutputStream open() throws IOException;
    }

    /** Bound on waiting for an owned reader pool to drain after close. */
    private static final Duration OWNED_POOL_SHUTDOWN_BOUND = Duration.ofSeconds(5);

    private static final java.util.concurrent.atomic.AtomicInteger OWNED_POOL_SEQUENCE =
            new java.util.concurrent.atomic.AtomicInteger();

    private final WebDavConfig config;
    private final HttpClient client;
    private final java.util.function.Consumer<String> diagnostics;
    private final java.util.concurrent.ExecutorService uploadWorkers;
    private final java.util.concurrent.ExecutorService ownedWorkers;
    private final Set<URI> verifiedCollections = ConcurrentHashMap.newKeySet();
    private final Object collectionLock = new Object();

    /**
     * Creates a new {@code WebDavSyncTarget} instance.
     *
     * @param config the config
     */
    public WebDavSyncTarget(final WebDavConfig config) {
        this(config, reason -> {});
    }

    /**
     * Test seam: a diagnostics sink receives sanitized failure reasons (never credentials).
     *
     * @param config the config
     * @param diagnostics the diagnostics
     */
    public WebDavSyncTarget(final WebDavConfig config, final java.util.function.Consumer<String> diagnostics) {
        this(config, diagnostics, null);
    }

    /**
     * @param uploadExecutor the caller-scoped executor that runs the body
     *        publisher's reader drains and this client's dependent HTTP work;
     *        {@code null} builds an owned self-timing-out pool released by
     *        {@link #close()}. An injected executor is never shut down here —
     *        its owner (the plugin) closes it with the rest of its lifecycle.
     * @param config the config
     * @param diagnostics the diagnostics
     */
    public WebDavSyncTarget(
            final WebDavConfig config,
            final java.util.function.Consumer<String> diagnostics,
            final java.util.concurrent.ExecutorService uploadExecutor) {
        this.config = Objects.requireNonNull(config, "config");
        this.diagnostics = Objects.requireNonNull(diagnostics, "diagnostics");
        this.ownedWorkers = uploadExecutor == null ? ownedWorkerPool() : null;
        this.uploadWorkers = uploadExecutor != null ? uploadExecutor : ownedWorkers;
        HttpClient.Builder builder = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(config.timeoutSeconds()))
                .executor(uploadWorkers)
                .followRedirects(HttpClient.Redirect.NEVER);
        if (!config.verifyTls()) {
            diagnostics.accept(
                    "webdav:tls-verification-disabled accepts any certificate and is interceptable (MITM risk)");
            builder.sslContext(permissiveSslContext());
        }
        this.client = builder.build();
    }

    /**
     * Releases an owned worker pool; an injected executor stays open (its owner
     * shuts it down). Dependent HTTP work queued to a shut-down executor fails
     * the send instead of leaking.
     */
    @Override
    public void close() {
        final java.util.concurrent.ExecutorService owned = ownedWorkers;
        if (owned == null) {
            return;
        }
        owned.shutdownNow();
        try {
            if (!owned.awaitTermination(
                    OWNED_POOL_SHUTDOWN_BOUND.toMillis(), java.util.concurrent.TimeUnit.MILLISECONDS)) {
                diagnostics.accept("webdav:reader-pool lingered past the shutdown bound");
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }

    /**
     * The fallback pool for callers that do not inject an executor: daemon
     * threads that retire themselves seconds after going idle, so a forgotten
     * {@link #close()} cannot pin the plugin classloader forever.
     */
    private static java.util.concurrent.ExecutorService ownedWorkerPool() {
        final java.util.concurrent.ThreadPoolExecutor pool = new java.util.concurrent.ThreadPoolExecutor(
                0,
                2,
                5L,
                java.util.concurrent.TimeUnit.SECONDS,
                new java.util.concurrent.LinkedBlockingQueue<>(),
                runnable -> {
                    final Thread thread =
                            new Thread(runnable, "webdav-upload-reader-owned-" + OWNED_POOL_SEQUENCE.incrementAndGet());
                    thread.setDaemon(true);
                    return thread;
                });
        pool.allowCoreThreadTimeOut(true);
        return pool;
    }

    @Override
    public void sync(final List<BackupArtifactHandle> newArtifacts) {
        Objects.requireNonNull(newArtifacts, "newArtifacts");
        if (!config.enabled()) {
            return;
        }
        for (BackupArtifactHandle artifact : newArtifacts) {
            upload(artifact);
        }
    }

    /**
     * Probes the configured endpoint (MKCOL + PROPFIND on the remote
     * collection), independent of the {@code enabled} flag, and fails closed
     * with the failing HTTP status (or a sanitized network reason) when the
     * endpoint is unreachable or unauthenticated. Always bypasses the
     * collection cache to probe the server live, and records the collection URI
     * in the cache on success. Credentials never appear in the failure message.
     */
    public void verify() {
        final URI collectionUri = targetUri(config.remotePath(), null);
        try {
            ensureCollection(collectionUri);
            verifiedCollections.add(collectionUri);
        } catch (RuntimeException failure) {
            verifiedCollections.remove(collectionUri);
            throw failure;
        }
    }

    /**
     * Starts an asynchronous, cooperatively cancelable connectivity probe (MKCOL + PROPFIND)
     * using {@link HttpClient#sendAsync}. Cancelling the returned future cancels the currently
     * in-flight HTTP request immediately without polling or timers.
     *
     * @return future completing normally on verified connectivity, or exceptionally on failure/cancellation
     */
    public CompletableFuture<Void> verifyAsync() {
        final URI collectionUri = targetUri(config.remotePath(), null);
        final AtomicReference<CompletableFuture<?>> inFlight = new AtomicReference<>();
        final AtomicBoolean cancelled = new AtomicBoolean();
        final CompletableFuture<Void> result = new CompletableFuture<>() {
            @Override
            public boolean cancel(final boolean mayInterruptIfRunning) {
                cancelled.set(true);
                final CompletableFuture<?> current = inFlight.getAndSet(null);
                if (current != null) {
                    current.cancel(mayInterruptIfRunning);
                }
                return super.cancel(mayInterruptIfRunning);
            }
        };

        final HttpRequest mkcolRequest = request("MKCOL", collectionUri, HttpRequest.BodyPublishers.noBody())
                .build();
        final CompletableFuture<HttpResponse<Void>> mkcolFuture =
                client.sendAsync(mkcolRequest, HttpResponse.BodyHandlers.discarding());
        inFlight.set(mkcolFuture);
        if (cancelled.get()) {
            mkcolFuture.cancel(true);
            return result;
        }

        mkcolFuture.whenComplete((mkcolResponse, mkcolError) -> {
            inFlight.compareAndSet(mkcolFuture, null);
            if (cancelled.get() || result.isCancelled()) {
                return;
            }
            if (mkcolError != null) {
                verifiedCollections.remove(collectionUri);
                result.completeExceptionally(wrapAsyncFailure("MKCOL", mkcolError));
                return;
            }
            try {
                rejectRedirect("MKCOL", mkcolResponse);
                final int created = mkcolResponse.statusCode();
                if (created == 201) {
                    verifiedCollections.add(collectionUri);
                    result.complete(null);
                    return;
                }
                if (created / 100 == 5) {
                    throw new IllegalStateException("webdav mkcol failed: " + created);
                }
                final HttpRequest propfindRequest = request(
                                "PROPFIND", collectionUri, HttpRequest.BodyPublishers.ofString(DAV_DEPTH_0_PROBE))
                        .header("Depth", "0")
                        .header("Content-Type", "application/xml")
                        .build();
                final CompletableFuture<HttpResponse<Void>> propfindFuture =
                        client.sendAsync(propfindRequest, HttpResponse.BodyHandlers.discarding());
                inFlight.set(propfindFuture);
                if (cancelled.get() || result.isCancelled()) {
                    propfindFuture.cancel(true);
                    return;
                }
                propfindFuture.whenComplete((propfindResponse, propfindError) -> {
                    inFlight.compareAndSet(propfindFuture, null);
                    if (cancelled.get() || result.isCancelled()) {
                        return;
                    }
                    if (propfindError != null) {
                        verifiedCollections.remove(collectionUri);
                        result.completeExceptionally(wrapAsyncFailure("PROPFIND", propfindError));
                        return;
                    }
                    try {
                        rejectRedirect("PROPFIND", propfindResponse);
                        final int probed = propfindResponse.statusCode();
                        if (probed / 100 != 2) {
                            throw new IllegalStateException(
                                    "webdav collection unavailable: mkcol=" + created + " propfind=" + probed);
                        }
                        verifiedCollections.add(collectionUri);
                        result.complete(null);
                    } catch (RuntimeException failure) {
                        verifiedCollections.remove(collectionUri);
                        result.completeExceptionally(failure);
                    }
                });
            } catch (RuntimeException failure) {
                verifiedCollections.remove(collectionUri);
                result.completeExceptionally(failure);
            }
        });
        return result;
    }

    private static Throwable wrapAsyncFailure(final String method, final Throwable failure) {
        final Throwable unwrapped =
                failure instanceof CompletionException && failure.getCause() != null ? failure.getCause() : failure;
        if (unwrapped instanceof CancellationException || unwrapped instanceof RuntimeException) {
            return unwrapped;
        }
        return new IllegalStateException("webdav request failed: " + method, unwrapped);
    }

    /**
     * Uploads one artifact (cached MKCOL + PROPFIND + PUT with retry); fails closed on error.
     *
     * @param artifact the artifact
     */
    public void upload(final BackupArtifactHandle artifact) {
        Objects.requireNonNull(artifact, "artifact");
        if (artifact.sizeBytes() <= 0) {
            throw new IllegalStateException("backup artifact is empty: " + artifact.fileName());
        }
        final String collection = config.remotePath();
        final URI collectionUri = targetUri(collection, null);
        final boolean usedCachedCollection = ensureCollectionCached(collectionUri);
        putWithRetry(artifact, collectionUri, targetUri(collection, artifact.fileName()), usedCachedCollection);
    }

    /**
     * Opens a fresh read stream for one upload attempt. {@link
     * BoundedInputStreamBodyPublisher} stream suppliers cannot throw checked
     * exceptions, so an {@link IOException} is wrapped; the request fails (and
     * enters the normal retry path) instead of silently uploading nothing.
     */
    private static InputStream openStreamUnchecked(final BackupArtifactHandle artifact) {
        try {
            return artifact.openStream();
        } catch (IOException failure) {
            throw new java.io.UncheckedIOException("backup artifact is unreadable: " + artifact.fileName(), failure);
        }
    }

    /**
     * Lists direct child backup files in the configured remote collection via
     * WebDAV {@code PROPFIND} ({@code Depth: 1}). Collections, self-references,
     * and unsafe/path-traversing hrefs are filtered out; returned entries are
     * sorted newest first. Redirects are never followed and XML external
     * entities are disabled.
     *
     * @return immutable list of remote backup entries sorted newest first
     */
    public List<RemoteBackupEntry> listSnapshots() {
        final URI collectionUri = targetUri(config.remotePath(), null);
        final HttpRequest propfind = request(
                        "PROPFIND", collectionUri, HttpRequest.BodyPublishers.ofString(DAV_DEPTH_1_LIST))
                .header("Depth", "1")
                .header("Content-Type", "application/xml; charset=utf-8")
                .build();
        final HttpResponse<byte[]> response;
        try {
            response = client.send(propfind, HttpResponse.BodyHandlers.ofByteArray());
            rejectRedirect("PROPFIND", response);
        } catch (IOException failure) {
            throw new IllegalStateException("webdav propfind failed", failure);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("webdav propfind interrupted", interrupted);
        }
        final int status = response.statusCode();
        if (status != 207 && status / 100 != 2) {
            throw new IllegalStateException("webdav propfind failed: " + status);
        }
        final byte[] body = response.body();
        if (body == null || body.length == 0) {
            throw new IllegalStateException("webdav propfind invalid xml: empty response body");
        }
        final List<RemoteBackupEntry> entries = parseMultistatus(body, collectionUri);
        diagnostics.accept("webdav:list-ok count=" + entries.size());
        return entries;
    }

    /**
     * Downloads one remote file via HTTP {@code GET} into the streaming output
     * supplied by {@code sink}, with bounded retry and exponential backoff on
     * transient 5xx, 429, or network failures. Rejects path-traversing
     * filenames and HTTP 3xx redirects, and verifies {@code Content-Length}
     * completeness when reported by the server.
     *
     * @param remoteFileName validated single-segment remote filename
     * @param sink opens a fresh output stream for each attempt
     * @return total bytes streamed to the destination
     */
    public long download(final String remoteFileName, final StreamSink sink) {
        final String safeName = validateRemoteFileName(remoteFileName);
        Objects.requireNonNull(sink, "sink");
        final URI target = targetUri(config.remotePath(), safeName);
        final int maxAttempts = 1 + config.retryMax();
        IOException lastNetwork = null;
        for (int attempt = 1; attempt <= maxAttempts; attempt++) {
            try {
                final HttpResponse<InputStream> response = client.send(
                        request("GET", target, HttpRequest.BodyPublishers.noBody())
                                .build(),
                        HttpResponse.BodyHandlers.ofInputStream());
                try (InputStream body = response.body()) {
                    rejectRedirect("GET", response);
                    final int status = response.statusCode();
                    if (status == 200) {
                        final OptionalLong expectedLength = response.headers().firstValueAsLong("Content-Length");
                        final long copied = copyToSink(body, sink);
                        if (expectedLength.isPresent()
                                && expectedLength.getAsLong() >= 0L
                                && copied != expectedLength.getAsLong()) {
                            throw new IOException("webdav get incomplete stream: expected=" + expectedLength.getAsLong()
                                    + " actual=" + copied + " file=" + safeName);
                        }
                        diagnostics.accept(
                                "webdav:get-ok file=" + safeName + " bytes=" + copied + " attempts=" + attempt);
                        return copied;
                    }
                    if (status / 100 != 5 && status != 429) {
                        throw new IllegalStateException("webdav get failed: " + status + " file=" + safeName);
                    }
                    lastNetwork = new IOException("webdav get status " + status);
                }
            } catch (IOException failure) {
                lastNetwork = failure;
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException("webdav get interrupted: " + safeName, interrupted);
            }
            if (attempt < maxAttempts) {
                backoff(attempt);
            }
        }
        diagnostics.accept("webdav:get-exhausted file=" + safeName);
        throw new IllegalStateException("webdav get exhausted retries: " + safeName, lastNetwork);
    }

    /**
     * Validates that {@code fileName} is a single, safe filename segment with
     * no path traversal ({@code ..}, {@code .}), path separators ({@code /},
     * {@code \}), NUL bytes, or ASCII control characters.
     *
     * @param fileName candidate filename
     * @return the validated filename
     * @throws IllegalArgumentException when the filename is blank or unsafe
     */
    public static String validateRemoteFileName(final String fileName) {
        if (fileName == null || fileName.isBlank()) {
            throw new IllegalArgumentException("invalid remote file name: blank");
        }
        if (".".equals(fileName) || "..".equals(fileName)) {
            throw new IllegalArgumentException("invalid remote file name: dot segment");
        }
        if (fileName.contains("/") || fileName.contains("\\") || fileName.indexOf('\0') >= 0) {
            throw new IllegalArgumentException("invalid remote file name: path separator");
        }
        for (int i = 0; i < fileName.length(); i++) {
            final char c = fileName.charAt(i);
            if (c < 0x20 || c == 0x7F) {
                throw new IllegalArgumentException("invalid remote file name: control character");
            }
        }
        return fileName;
    }

    private static long copyToSink(final InputStream in, final StreamSink sink) throws IOException {
        try (OutputStream out = Objects.requireNonNull(sink.open(), "sink.open()")) {
            final byte[] buffer = new byte[DOWNLOAD_BUFFER_BYTES];
            long total = 0L;
            int read;
            while ((read = in.read(buffer)) != -1) {
                if (Thread.currentThread().isInterrupted()) {
                    throw new IOException("webdav get stream interrupted");
                }
                out.write(buffer, 0, read);
                total += read;
            }
            out.flush();
            return total;
        }
    }

    /**
     * Deletes one remote resource (used for cleanup and tests).
     *
     * @param remotePath the remote path
     */
    public void delete(final String remotePath) {
        final HttpResponse<Void> response =
                send(request("DELETE", targetUri(config.remotePath(), remotePath), HttpRequest.BodyPublishers.noBody())
                        .build());
        if (response.statusCode() != 204 && response.statusCode() != 404) {
            throw new IllegalStateException("webdav delete failed: " + response.statusCode() + " path=" + remotePath);
        }
    }

    /**
     * Ensures the remote collection exists, returning {@code true} when served
     * from the instance-scoped cache without contacting the server.
     */
    private boolean ensureCollectionCached(final URI collectionUri) {
        if (verifiedCollections.contains(collectionUri)) {
            return true;
        }
        synchronized (collectionLock) {
            if (verifiedCollections.contains(collectionUri)) {
                return true;
            }
            ensureCollection(collectionUri);
            verifiedCollections.add(collectionUri);
            return false;
        }
    }

    /**
     * Invalidates a stale cached collection entry and recreates/verifies the
     * collection live before retrying a failed PUT.
     */
    private void recreateCollection(final URI collectionUri) {
        synchronized (collectionLock) {
            verifiedCollections.remove(collectionUri);
            ensureCollection(collectionUri);
            verifiedCollections.add(collectionUri);
        }
    }

    private void ensureCollection(final URI collectionUri) {
        final int created = send(request("MKCOL", collectionUri, HttpRequest.BodyPublishers.noBody())
                        .build())
                .statusCode();
        if (created == 201) {
            return; // collection created
        }
        if (created / 100 == 5) {
            throw new IllegalStateException("webdav mkcol failed: " + created);
        }
        // 405 (already exists) and other 4xx codes are confirmed with a PROPFIND
        // probe before uploading (RFC 4918 servers may answer 409/403 for an
        // existing collection).
        final int probed = send(request(
                                "PROPFIND", collectionUri, HttpRequest.BodyPublishers.ofString(DAV_DEPTH_0_PROBE))
                        .header("Depth", "0")
                        .header("Content-Type", "application/xml")
                        .build())
                .statusCode();
        if (probed / 100 != 2) {
            throw new IllegalStateException("webdav collection unavailable: mkcol=" + created + " propfind=" + probed);
        }
    }

    private void putWithRetry(
            final BackupArtifactHandle artifact,
            final URI collectionUri,
            final URI target,
            final boolean usedCachedCollection) {
        final String fileName = artifact.fileName();
        final int maxAttempts = 1 + config.retryMax();
        boolean collectionRecreated = false;
        int putAttempts = 0;
        IOException lastNetwork = null;
        for (int attempt = 1; attempt <= maxAttempts; attempt++) {
            putAttempts++;
            try {
                // Stream the artifact through the bounded demand-driven
                // publisher: a fixed Content-Length keeps the request honest
                // while the supplier reopens the artifact on every attempt,
                // so a mid-upload mutation or a stale stream fails the send
                // instead of corrupting it. Unlike ofInputStream — which
                // drags the whole artifact through the managed heap as fresh
                // per-item garbage — the payload moves through heap chunks
                // bounded by demand, so both resident heap and native
                // (direct-buffer) usage stay bounded.
                final HttpResponse<Void> response = client.send(
                        request(
                                        "PUT",
                                        target,
                                        new BoundedInputStreamBodyPublisher(
                                                () -> openStreamUnchecked(artifact),
                                                artifact.sizeBytes(),
                                                uploadWorkers))
                                .header("Content-Type", "application/octet-stream")
                                .build(),
                        HttpResponse.BodyHandlers.discarding());
                final int status = response.statusCode();
                if (status == 200 || status == 201) {
                    diagnostics.accept("webdav:put-ok file=" + fileName + " remote=" + target + " bytes="
                            + artifact.sizeBytes() + " attempts=" + putAttempts);
                    return;
                }
                rejectRedirect("PUT", response);
                if ((status == 404 || status == 409) && !collectionRecreated) {
                    verifiedCollections.remove(collectionUri);
                    if (attempt < maxAttempts || usedCachedCollection) {
                        collectionRecreated = true;
                        recreateCollection(collectionUri);
                        if (attempt == maxAttempts) {
                            // Stale cache hit with retryMax == 0: allow the single post-MKCOL retry.
                            attempt--;
                        }
                        continue;
                    }
                }
                if (status / 100 != 5 && status != 429) {
                    throw new IllegalStateException("webdav put failed: " + status + " file=" + fileName);
                }
                lastNetwork = new IOException("webdav put status " + status);
            } catch (java.io.UncheckedIOException failure) {
                // An artifact that fails to open mid-upload surfaces here: fold
                // it into the same retry/failure path as a network error.
                lastNetwork = new IOException(failure.getMessage(), failure);
            } catch (IOException failure) {
                lastNetwork = failure;
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException("webdav put interrupted: " + fileName, interrupted);
            }
            if (attempt < maxAttempts) {
                backoff(attempt);
            }
        }
        diagnostics.accept("webdav:put-exhausted file=" + fileName);
        throw new IllegalStateException("webdav put exhausted retries: " + fileName, lastNetwork);
    }

    private void backoff(final int attempt) {
        final long delay = Math.min(config.retryBaseDelayMs() * (1L << (attempt - 1)), 30_000L);
        try {
            TimeUnit.MILLISECONDS.sleep(delay);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("webdav retry backoff interrupted", interrupted);
        }
    }

    /**
     * Builds the request URI from the configured root URL plus the collection
     * and file name. The root URL may carry its own path (with or without a
     * trailing slash); each collection/file-name segment is percent-encoded by
     * the multi-argument {@link URI} constructor, so spaces, {@code #},
     * {@code %}, {@code ?} and non-ASCII characters in artifact names can
     * never corrupt the path or spill into a query/fragment. A query or
     * fragment on the configured root URL is not carried into the request.
     */
    private URI targetUri(final String collection, final String fileName) {
        final URI base = config.url();
        final StringBuilder path = new StringBuilder();
        final String basePath = base.getPath() == null ? "" : base.getPath();
        if (!basePath.isEmpty() && !"/".equals(basePath)) {
            path.append(basePath.endsWith("/") ? basePath.substring(0, basePath.length() - 1) : basePath);
        }
        for (String segment : collection.split("/")) {
            if (!segment.isEmpty()) {
                path.append('/').append(segment);
            }
        }
        if (fileName != null) {
            path.append('/').append(fileName);
        }
        if (path.length() == 0) {
            path.append('/');
        }
        try {
            return new URI(base.getScheme(), base.getAuthority(), path.toString(), null, null);
        } catch (java.net.URISyntaxException failure) {
            throw new IllegalStateException("webdav target uri is invalid", failure);
        }
    }

    private HttpRequest.Builder request(final String method, final URI target, final HttpRequest.BodyPublisher body) {
        final HttpRequest.Builder builder = HttpRequest.newBuilder(target)
                .timeout(Duration.ofSeconds(config.timeoutSeconds()))
                .method(method, body);
        if (config.username() != null && !config.username().isBlank()) {
            final String token = Base64.getEncoder()
                    .encodeToString((config.username() + ":" + config.password()).getBytes(StandardCharsets.UTF_8));
            builder.header("Authorization", "Basic " + token);
        }
        return builder;
    }

    private HttpResponse<Void> send(final HttpRequest request) {
        try {
            final HttpResponse<Void> response = client.send(request, HttpResponse.BodyHandlers.discarding());
            rejectRedirect(request.method(), response);
            return response;
        } catch (IOException failure) {
            throw new IllegalStateException("webdav request failed: " + request.method(), failure);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("webdav request interrupted: " + request.method(), interrupted);
        }
    }

    /**
     * Fails closed on any 3xx: the client never follows redirects, so the
     * Authorization header can only ever reach the configured origin. The
     * diagnostic carries the redirect status and the target authority only —
     * never the full {@code Location} value, which may embed server-issued
     * tokens.
     */
    private void rejectRedirect(final String method, final HttpResponse<?> response) {
        final int status = response.statusCode();
        if (status < 300 || status > 399) {
            return;
        }
        final String location = response.headers().firstValue("Location").orElse(null);
        final String target = redirectAuthority(location);
        diagnostics.accept(
                "webdav:redirect-not-followed method=" + method + " status=" + status + " location=" + target);
        throw new IllegalStateException("webdav " + method + " redirected (status=" + status + ", location=" + target
                + "); redirects are not followed");
    }

    private static String redirectAuthority(final String location) {
        if (location == null || location.isBlank()) {
            return "<none>";
        }
        try {
            final URI uri = URI.create(location.trim());
            final String authority = uri.getRawAuthority();
            if (authority == null) {
                return "<relative>";
            }
            return (uri.getScheme() == null ? "" : uri.getScheme() + "://") + authority;
        } catch (IllegalArgumentException failure) {
            return "<invalid>";
        }
    }

    /**
     * Trust-all TLS context for the verifyTls=false opt-out. Any certificate is
     * accepted, so a network attacker can present a forged endpoint certificate
     * and intercept the backup traffic; the settings UI and README carry the
     * same warning and construction emits a diagnostics WARN.
     */
    private static SSLContext permissiveSslContext() {
        try {
            final TrustManager[] trustAll = {
                new X509TrustManager() {
                    @Override
                    public void checkClientTrusted(X509Certificate[] chain, String authType) {}

                    @Override
                    public void checkServerTrusted(X509Certificate[] chain, String authType) {}

                    @Override
                    public X509Certificate[] getAcceptedIssuers() {
                        return new X509Certificate[0];
                    }
                }
            };
            final SSLContext context = SSLContext.getInstance("TLS");
            context.init(null, trustAll, new SecureRandom());
            return context;
        } catch (Exception failure) {
            throw new IllegalStateException("webdav permissive TLS context unavailable", failure);
        }
    }

    static List<RemoteBackupEntry> parseMultistatus(final byte[] xmlBytes, final URI collectionUri) {
        final Document document = parseXmlSecurely(xmlBytes);
        final String normalizedCollectionPath = normalizeCollectionRawPath(collectionUri.getRawPath());
        final List<RemoteBackupEntry> entries = new ArrayList<>();
        final NodeList responseNodes = document.getElementsByTagNameNS("*", "response");
        for (int i = 0; i < responseNodes.getLength(); i++) {
            final Node node = responseNodes.item(i);
            if (!(node instanceof Element responseElement)) {
                continue;
            }
            final String href = firstDirectChildText(responseElement, "href");
            if (href == null || href.isBlank()) {
                continue;
            }
            final Element okProp = findOkPropElement(responseElement);
            if (okProp != null && isCollectionResource(okProp)) {
                continue;
            }
            final String fileName = extractSafeDirectChildFileName(href, normalizedCollectionPath);
            if (fileName == null) {
                continue;
            }
            final long sizeBytes = okProp == null ? -1L : parseContentLength(okProp);
            final Optional<Instant> lastModified = okProp == null ? Optional.empty() : parseLastModified(okProp);
            entries.add(new RemoteBackupEntry(fileName, sizeBytes, lastModified));
        }
        entries.sort(RemoteBackupEntry.NEWEST_FIRST);
        return List.copyOf(entries);
    }

    private static Document parseXmlSecurely(final byte[] xmlBytes) {
        try {
            final DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
            factory.setNamespaceAware(true);
            factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            factory.setFeature("http://xml.org/sax/features/external-general-entities", false);
            factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
            factory.setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false);
            factory.setXIncludeAware(false);
            factory.setExpandEntityReferences(false);
            try {
                factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
                factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
            } catch (IllegalArgumentException ignored) {
                // Some JAXP implementations reject optional attributes when disallow-doctype-decl is already set.
            }
            final DocumentBuilder builder = factory.newDocumentBuilder();
            builder.setErrorHandler(null);
            return builder.parse(new ByteArrayInputStream(xmlBytes));
        } catch (ParserConfigurationException | SAXException | IOException failure) {
            throw new IllegalStateException("webdav propfind invalid xml", failure);
        }
    }

    private static Element findOkPropElement(final Element responseElement) {
        Element fallbackProp = null;
        final NodeList children = responseElement.getChildNodes();
        for (int i = 0; i < children.getLength(); i++) {
            final Node child = children.item(i);
            if (!(child instanceof Element propstat) || !isDavElement(propstat, "propstat")) {
                continue;
            }
            final Element prop = firstDirectChildElement(propstat, "prop");
            if (prop == null) {
                continue;
            }
            final String status = firstDirectChildText(propstat, "status");
            if (status == null || status.isBlank()) {
                if (fallbackProp == null) {
                    fallbackProp = prop;
                }
            } else if (status.contains(" 200 ") || status.endsWith(" 200")) {
                return prop;
            }
        }
        return fallbackProp;
    }

    private static boolean isCollectionResource(final Element propElement) {
        final Element resourceType = firstDirectChildElement(propElement, "resourcetype");
        return resourceType != null && firstDirectChildElement(resourceType, "collection") != null;
    }

    private static long parseContentLength(final Element propElement) {
        final String text = firstDirectChildText(propElement, "getcontentlength");
        if (text == null || text.isBlank()) {
            return -1L;
        }
        try {
            final long parsed = Long.parseLong(text.trim());
            return parsed >= 0L ? parsed : -1L;
        } catch (NumberFormatException ignored) {
            return -1L;
        }
    }

    private static Optional<Instant> parseLastModified(final Element propElement) {
        final String text = firstDirectChildText(propElement, "getlastmodified");
        if (text == null || text.isBlank()) {
            return Optional.empty();
        }
        final String trimmed = text.trim();
        try {
            return Optional.of(ZonedDateTime.parse(trimmed, DateTimeFormatter.RFC_1123_DATE_TIME)
                    .toInstant());
        } catch (DateTimeParseException ignored) {
            try {
                return Optional.of(Instant.parse(trimmed));
            } catch (DateTimeParseException ignoredIso) {
                return Optional.empty();
            }
        }
    }

    private static String extractSafeDirectChildFileName(final String href, final String normalizedCollectionPath) {
        final String rawPath = extractRawPath(href);
        if (rawPath == null || rawPath.isEmpty() || rawPath.endsWith("/")) {
            return null;
        }
        final String normalizedItemPath = normalizeCollectionRawPath(rawPath);
        if (normalizedItemPath.equals(normalizedCollectionPath)) {
            return null;
        }
        final int lastSlash = normalizedItemPath.lastIndexOf('/');
        if (lastSlash < 0 || lastSlash == normalizedItemPath.length() - 1) {
            return null;
        }
        final String parentPath = lastSlash == 0 ? "/" : normalizedItemPath.substring(0, lastSlash);
        final String decodedParent = decodePercentUtf8(parentPath);
        final String decodedCollection = decodePercentUtf8(normalizedCollectionPath);
        if (decodedParent == null || !decodedParent.equals(decodedCollection)) {
            return null;
        }
        final String rawSegment = normalizedItemPath.substring(lastSlash + 1);
        final String decoded = decodePercentUtf8(rawSegment);
        if (decoded == null) {
            return null;
        }
        try {
            return validateRemoteFileName(decoded);
        } catch (IllegalArgumentException unsafe) {
            return null;
        }
    }

    private static String extractRawPath(final String href) {
        final String trimmed = href.trim();
        try {
            final URI parsed = URI.create(trimmed);
            return parsed.getRawPath();
        } catch (IllegalArgumentException invalidUri) {
            final int query = trimmed.indexOf('?');
            final String noQuery = query >= 0 ? trimmed.substring(0, query) : trimmed;
            final int fragment = noQuery.indexOf('#');
            final String clean = fragment >= 0 ? noQuery.substring(0, fragment) : noQuery;
            return clean.startsWith("/") ? clean : null;
        }
    }

    private static String normalizeCollectionRawPath(final String rawPath) {
        if (rawPath == null || rawPath.isEmpty() || "/".equals(rawPath)) {
            return "/";
        }
        int end = rawPath.length();
        while (end > 1 && rawPath.charAt(end - 1) == '/') {
            end--;
        }
        final String trimmed = rawPath.substring(0, end);
        return trimmed.startsWith("/") ? trimmed : "/" + trimmed;
    }

    /**
     * Decodes RFC 3986 percent-encoded UTF-8 bytes without turning {@code '+'}
     * into space. Returns {@code null} on malformed {@code '%'} escapes.
     */
    private static String decodePercentUtf8(final String encoded) {
        final ByteArrayOutputStream out = new ByteArrayOutputStream(encoded.length());
        for (int i = 0; i < encoded.length(); i++) {
            final char c = encoded.charAt(i);
            if (c == '%') {
                if (i + 2 >= encoded.length()) {
                    return null;
                }
                final int hi = Character.digit(encoded.charAt(i + 1), 16);
                final int lo = Character.digit(encoded.charAt(i + 2), 16);
                if (hi < 0 || lo < 0) {
                    return null;
                }
                out.write((hi << 4) | lo);
                i += 2;
            } else {
                final byte[] bytes = String.valueOf(c).getBytes(StandardCharsets.UTF_8);
                out.write(bytes, 0, bytes.length);
            }
        }
        return out.toString(StandardCharsets.UTF_8);
    }

    private static boolean isDavElement(final Element element, final String localName) {
        final String actualLocal = element.getLocalName() != null ? element.getLocalName() : element.getNodeName();
        if (!localName.equals(actualLocal)) {
            return false;
        }
        final String ns = element.getNamespaceURI();
        return ns == null || DAV_NAMESPACE.equals(ns);
    }

    private static Element firstDirectChildElement(final Element parent, final String localName) {
        final NodeList children = parent.getChildNodes();
        for (int i = 0; i < children.getLength(); i++) {
            final Node child = children.item(i);
            if (child instanceof Element element && isDavElement(element, localName)) {
                return element;
            }
        }
        return null;
    }

    private static String firstDirectChildText(final Element parent, final String localName) {
        final Element child = firstDirectChildElement(parent, localName);
        return child == null ? null : child.getTextContent();
    }
}
