package dev.turboism.plugin.webdavbackup.webdav;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import dev.turboism.plugin.webdavbackup.TestBackupArtifactHandle;
import dev.turboism.sdk.cubism.backup.BackupArtifactHandle;
import java.io.File;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class WebDavSyncTargetTest {

    @TempDir
    Path temporary;

    private HttpServer server;
    private final List<String> requests = new CopyOnWriteArrayList<>();
    private final List<String> rawRequests = new CopyOnWriteArrayList<>();
    private final List<String> putBodies = new CopyOnWriteArrayList<>();
    private final List<String> putContentLengths = new CopyOnWriteArrayList<>();
    private Function<String, Integer> statusOverride = path -> null;
    private volatile String redirectLocation;
    private volatile String propfindBody;
    private volatile String lastPropfindDepth;
    private volatile byte[] getBody;
    private volatile Long getDeclaredContentLength;
    private final AtomicInteger getCalls = new AtomicInteger();
    private final AtomicInteger putCalls = new AtomicInteger();
    private final List<String> diagnostics = new CopyOnWriteArrayList<>();

    @BeforeEach
    void startServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", this::handle);
        server.setExecutor(Executors.newCachedThreadPool());
        server.start();
    }

    @AfterEach
    void stopServer() {
        server.stop(0);
    }

    private void handle(final HttpExchange exchange) throws IOException {
        final String method = exchange.getRequestMethod();
        final URI requestUri = exchange.getRequestURI();
        final String path = requestUri.getPath();
        requests.add(method + " " + path);
        rawRequests.add(method + " " + requestUri.getRawPath()
                + (requestUri.getRawQuery() == null ? "" : "?" + requestUri.getRawQuery()));
        if ("PUT".equals(method)) {
            putCalls.incrementAndGet();
        } else if ("GET".equals(method)) {
            getCalls.incrementAndGet();
        }
        if (redirectLocation != null) {
            exchange.getResponseHeaders().set("Location", redirectLocation);
            exchange.sendResponseHeaders(302, -1);
            exchange.close();
            return;
        }
        final Integer forced = statusOverride.apply(method + " " + path);
        if (forced != null) {
            exchange.sendResponseHeaders(forced, -1);
            exchange.close();
            return;
        }
        switch (method) {
            case "MKCOL" -> {
                // The mock collection already exists: 405 (Method Not Allowed) is
                // what a real WebDAV server returns for MKCOL on an existing collection.
                exchange.sendResponseHeaders(405, -1);
            }
            case "PROPFIND" -> {
                lastPropfindDepth = exchange.getRequestHeaders().getFirst("Depth");
                final String xml = propfindBody;
                if (xml != null) {
                    final byte[] bytes = xml.getBytes(java.nio.charset.StandardCharsets.UTF_8);
                    exchange.getResponseHeaders().set("Content-Type", "application/xml; charset=utf-8");
                    exchange.sendResponseHeaders(207, bytes.length);
                    exchange.getResponseBody().write(bytes);
                } else {
                    exchange.sendResponseHeaders(207, -1);
                }
            }
            case "GET" -> {
                final byte[] payload = getBody != null ? getBody : new byte[0];
                final Long declared = getDeclaredContentLength;
                if (declared != null) {
                    exchange.sendResponseHeaders(200, declared);
                    exchange.getResponseBody().write(payload);
                } else {
                    exchange.sendResponseHeaders(200, payload.length);
                    exchange.getResponseBody().write(payload);
                }
            }
            case "PUT" -> {
                putContentLengths.add(exchange.getRequestHeaders().getFirst("Content-Length"));
                putBodies.add(new String(exchange.getRequestBody().readAllBytes()));
                exchange.sendResponseHeaders(201, -1);
            }
            case "DELETE" -> {
                exchange.sendResponseHeaders(204, -1);
            }
            default -> exchange.sendResponseHeaders(501, -1);
        }
        exchange.close();
    }

    private WebDavConfig config(
            final boolean enabled,
            final int retryMax,
            final long retryBaseDelayMs,
            final String remotePath,
            final String username,
            final String password) {
        return new WebDavConfig(
                enabled,
                URI.create("http://127.0.0.1:" + server.getAddress().getPort()),
                username,
                password,
                remotePath,
                true,
                retryMax,
                retryBaseDelayMs,
                10);
    }

    private BackupArtifactHandle artifact(final String name) throws IOException {
        final Path file = temporary.resolve(name);
        Files.writeString(file, "backup-content-" + name);
        return TestBackupArtifactHandle.of(file);
    }

    @Test
    void uploadsThroughMkcolPropfindAndPutWithTheArtifactName() throws Exception {
        WebDavSyncTarget target =
                new WebDavSyncTarget(config(true, 0, 0, "/turboism-backup", "", ""), diagnostics::add);
        BackupArtifactHandle artifact = artifact("model_backup2026_08_08_1200.cmo3");
        target.sync(List.of(artifact));
        assertTrue(requests.contains("MKCOL /turboism-backup"), "collection must be ensured with MKCOL");
        assertTrue(
                requests.contains("PROPFIND /turboism-backup"),
                "an existing collection (405) must be confirmed with PROPFIND");
        assertTrue(requests.contains("PUT /turboism-backup/model_backup2026_08_08_1200.cmo3"));
        assertEquals("backup-content-model_backup2026_08_08_1200.cmo3", putBodies.get(0));
        assertEquals(1, putCalls.get());
        assertTrue(
                diagnostics.stream()
                        .anyMatch(line -> line.startsWith("webdav:put-ok file=model_backup2026_08_08_1200.cmo3 remote=")
                                && line.contains(" bytes=")
                                && line.endsWith(" attempts=1")),
                "a successful upload must emit the sanitized put-ok diagnostic");
        assertTrue(
                diagnostics.stream().noneMatch(line -> line.contains("s3cret")),
                "diagnostics must never carry credentials");
    }

    @Test
    void uploadsIntoTheRootCollectionWhenRemotePathIsRoot() throws Exception {
        WebDavSyncTarget target = new WebDavSyncTarget(config(true, 0, 0, "/", "", ""), diagnostics::add);
        BackupArtifactHandle artifact = artifact("model_backup2026_08_08_1201.cmo3");
        target.sync(List.of(artifact));
        assertTrue(requests.contains("PUT /model_backup2026_08_08_1201.cmo3"));
    }

    @Test
    void retriesFiveHundredStatusWithBackoffThenSucceeds() throws Exception {
        // 500 once, then success on the second attempt
        statusOverride = path -> path.startsWith("PUT ") && putCalls.get() == 1 ? 500 : null;
        WebDavSyncTarget target = new WebDavSyncTarget(config(true, 2, 5, "/backup", "", ""), diagnostics::add);
        BackupArtifactHandle artifact = artifact("model_backup2026_08_08_1202.cmo3");
        target.sync(List.of(artifact));
        assertEquals(2, putCalls.get(), "first PUT must fail with 500 and be retried");
        assertTrue(requests.contains("PUT /backup/model_backup2026_08_08_1202.cmo3"));
        assertTrue(
                diagnostics.stream()
                        .anyMatch(line -> line.startsWith("webdav:put-ok file=model_backup2026_08_08_1202.cmo3")
                                && line.endsWith(" attempts=2")),
                "a retried upload must report the final attempt count");
    }

    @Test
    void exhaustsRetriesAndFailsClosedWithoutCorruptingTheDiagnostics() throws Exception {
        statusOverride = path -> path.startsWith("PUT ") ? 503 : null;
        WebDavSyncTarget target = new WebDavSyncTarget(config(true, 2, 2, "/backup", "", ""), diagnostics::add);
        BackupArtifactHandle artifact = artifact("model_backup2026_08_08_1203.cmo3");
        assertThrows(IllegalStateException.class, () -> target.sync(List.of(artifact)));
        assertEquals(3, putCalls.get(), "1 + retryMax attempts");
        assertTrue(
                diagnostics.stream().anyMatch(line -> line.contains("put-exhausted")),
                "sanitized diagnostic must not contain credentials");
    }

    @Test
    void authenticationHeaderCarriesBasicCredentialsButNeverLogsThem() throws Exception {
        final List<String> putAuthHeaders = new CopyOnWriteArrayList<>();
        server.createContext("/auth", exchange -> {
            if ("PUT".equals(exchange.getRequestMethod())) {
                putAuthHeaders.add(exchange.getRequestHeaders().getFirst("Authorization"));
            }
            exchange.sendResponseHeaders(201, -1);
            exchange.close();
        });
        WebDavSyncTarget target =
                new WebDavSyncTarget(config(true, 0, 0, "/auth", "alice", "s3cret!"), diagnostics::add);
        BackupArtifactHandle artifact = artifact("model_backup2026_08_08_1204.cmo3");
        target.sync(List.of(artifact));
        assertEquals(1, putAuthHeaders.size());
        assertEquals("Basic YWxpY2U6czNjcmV0IQ==", putAuthHeaders.get(0));
        for (String line : diagnostics) {
            assertFalse(line.contains("s3cret!"), "credentials must never reach diagnostics");
        }
        assertFalse(target.toString().contains("s3cret!"), "config toString must redact the password");
    }

    @Test
    void disabledTargetSkipsUploadEntirely() throws Exception {
        WebDavSyncTarget target = new WebDavSyncTarget(config(false, 0, 0, "/backup", "", ""), diagnostics::add);
        BackupArtifactHandle artifact = artifact("model_backup2026_08_08_1205.cmo3");
        target.sync(List.of(artifact));
        assertTrue(requests.isEmpty(), "disabled target must not touch the network");
    }

    @Test
    void deleteRemovesRemoteResources() throws Exception {
        WebDavSyncTarget target = new WebDavSyncTarget(config(true, 0, 0, "/backup", "", ""), diagnostics::add);
        target.delete("old_backup2026_08_07_1200.cmo3");
        assertTrue(requests.contains("DELETE /backup/old_backup2026_08_07_1200.cmo3"));
    }

    @Test
    void pathNormalizationRejectsParentEscapesAndCollapsesDots() {
        assertEquals("/a/b", WebDavConfig.normalizePath("/a/./b"));
        assertEquals("/a/b", WebDavConfig.normalizePath("a//b/"), "normalizePath documents no trailing slash");
        assertEquals("/", WebDavConfig.normalizePath(""));
        assertEquals("/", WebDavConfig.normalizePath("/"));
        assertThrows(IllegalArgumentException.class, () -> WebDavConfig.normalizePath("../escape"));
        assertThrows(IllegalArgumentException.class, () -> WebDavConfig.normalizePath("/a/../../escape"));
        assertThrows(
                IllegalArgumentException.class,
                () -> new WebDavConfig(true, URI.create("ftp://host"), "", "", "/x", true, 0, 0, 10));
        assertThrows(
                IllegalArgumentException.class,
                () -> new WebDavConfig(true, URI.create("http://user:pass@host/"), "", "", "/x", true, 0, 0, 10));
    }

    @Test
    void verifyProbesTheCollectionThroughMkcolAndPropfind() {
        WebDavSyncTarget target =
                new WebDavSyncTarget(config(true, 0, 0, "/turboism-backup", "", ""), diagnostics::add);
        target.verify();
        assertTrue(requests.contains("MKCOL /turboism-backup"), "verify must probe with MKCOL");
        assertTrue(
                requests.contains("PROPFIND /turboism-backup"),
                "an existing collection (405) must be confirmed with PROPFIND");
        assertTrue(putCalls.get() == 0, "verify must never upload");
    }

    @Test
    void verifyProbesEvenWhenTheTargetIsDisabled() {
        WebDavSyncTarget target =
                new WebDavSyncTarget(config(false, 0, 0, "/turboism-backup", "", ""), diagnostics::add);
        target.verify();
        assertFalse(requests.isEmpty(), "verify must be independent of the enabled flag");
    }

    @Test
    void verifyFailsClosedWithTheHttpStatusAndNeverLeaksCredentials() {
        statusOverride = path -> (path.startsWith("MKCOL ") || path.startsWith("PROPFIND ")) ? 401 : null;
        WebDavSyncTarget target =
                new WebDavSyncTarget(config(true, 0, 0, "/turboism-backup", "alice", "s3cret!"), diagnostics::add);
        final IllegalStateException failure = assertThrows(IllegalStateException.class, target::verify);
        assertTrue(failure.getMessage().contains("401"), "the status must be reported");
        assertTrue(!failure.getMessage().contains("s3cret!"), "credentials must never leak");
        for (String line : diagnostics) {
            assertTrue(!line.contains("s3cret!"), "credentials must never reach diagnostics");
        }
    }

    @Test
    void encodesEachUriSegmentWhenUploadingArtifacts() throws Exception {
        WebDavSyncTarget target = new WebDavSyncTarget(config(true, 0, 0, "/turbo ism/备份", "", ""), diagnostics::add);
        BackupArtifactHandle artifact = artifact("model 备份 #1.cmo3");
        target.sync(List.of(artifact));
        assertTrue(
                rawRequests.contains("MKCOL /turbo%20ism/%E5%A4%87%E4%BB%BD"),
                "collection segments must be percent-encoded, got " + rawRequests);
        assertTrue(
                rawRequests.contains("PUT /turbo%20ism/%E5%A4%87%E4%BB%BD/model%20%E5%A4%87%E4%BB%BD%20%231.cmo3"),
                "file name segments must be percent-encoded, got " + rawRequests);
        assertTrue(
                requests.contains("PUT /turbo ism/备份/model 备份 #1.cmo3"),
                "the decoded resource name must be the original file name");
    }

    @Test
    void encodesQueryMarkSegmentsOnPosixHosts() throws Exception {
        // '?' is a reserved NTFS character: such artifact names can only exist
        // on POSIX hosts, so the lane is gated to them.
        Assumptions.assumeTrue(File.separatorChar == '/', "file names containing '?' cannot exist on this file system");
        WebDavSyncTarget target = new WebDavSyncTarget(config(true, 0, 0, "/turbo ism/备份", "", ""), diagnostics::add);
        BackupArtifactHandle artifact = artifact("model 备份 #1?.cmo3");
        target.sync(List.of(artifact));
        assertTrue(
                rawRequests.contains("PUT /turbo%20ism/%E5%A4%87%E4%BB%BD/model%20%E5%A4%87%E4%BB%BD%20%231%3F.cmo3"),
                "a literal '?' must be percent-encoded, got " + rawRequests);
    }

    @Test
    void encodesLiteralPercentCharactersInArtifactNames() throws Exception {
        WebDavSyncTarget target = new WebDavSyncTarget(config(true, 0, 0, "/backup", "", ""), diagnostics::add);
        target.sync(List.of(artifact("rate 100%.cmo3")));
        assertTrue(
                rawRequests.contains("PUT /backup/rate%20100%25.cmo3"),
                "a literal percent must become %25, got " + rawRequests);
    }

    @Test
    void joinsBaseUrlPathAndCollectionWithoutDoubleSlashes() throws Exception {
        for (String suffix : List.of("/dav", "/dav/")) {
            final WebDavConfig base = new WebDavConfig(
                    true,
                    URI.create("http://127.0.0.1:" + server.getAddress().getPort() + suffix),
                    "",
                    "",
                    "/backup",
                    true,
                    0,
                    0,
                    10);
            new WebDavSyncTarget(base, diagnostics::add).sync(List.of(artifact("model_backup2026_08_08_1300.cmo3")));
            assertTrue(
                    rawRequests.contains("PUT /dav/backup/model_backup2026_08_08_1300.cmo3"),
                    "base suffix " + suffix + " must join without a double slash, got " + rawRequests);
        }
        assertTrue(
                rawRequests.stream().noneMatch(line -> line.contains("//")),
                "no request path may contain a double slash, got " + rawRequests);
    }

    @Test
    void ignoresQueryOnTheConfiguredRootUrlInsteadOfCorruptingThePath() throws Exception {
        final WebDavConfig base = new WebDavConfig(
                true,
                URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/dav?tag=1"),
                "",
                "",
                "/backup",
                true,
                0,
                0,
                10);
        new WebDavSyncTarget(base, diagnostics::add).sync(List.of(artifact("model_backup2026_08_08_1301.cmo3")));
        assertTrue(
                rawRequests.contains("PUT /dav/backup/model_backup2026_08_08_1301.cmo3"),
                "a query on the root URL must not corrupt the request path, got " + rawRequests);
    }

    @Test
    void redirectsFailClosedAndNeverCarryCredentialsToAnotherOrigin() throws Exception {
        final List<String> redirectedRequests = new CopyOnWriteArrayList<>();
        final List<String> redirectedAuthHeaders = new CopyOnWriteArrayList<>();
        final HttpServer otherOrigin = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        try {
            otherOrigin.createContext("/", exchange -> {
                redirectedRequests.add(exchange.getRequestMethod() + " "
                        + exchange.getRequestURI().getPath());
                redirectedAuthHeaders.add(exchange.getRequestHeaders().getFirst("Authorization"));
                exchange.sendResponseHeaders(201, -1);
                exchange.close();
            });
            otherOrigin.start();
            redirectLocation = "http://127.0.0.1:" + otherOrigin.getAddress().getPort() + "/stolen";
            final WebDavSyncTarget target =
                    new WebDavSyncTarget(config(true, 0, 0, "/backup", "alice", "s3cret!"), diagnostics::add);
            assertThrows(
                    IllegalStateException.class,
                    () -> target.sync(List.of(artifact("model_backup2026_08_08_1302.cmo3"))),
                    "a redirect must fail closed rather than be followed");
            assertTrue(
                    redirectedRequests.isEmpty(),
                    "no request may be reissued to another origin, got " + redirectedRequests);
            assertTrue(redirectedAuthHeaders.isEmpty(), "credentials must never leave the configured origin");
            assertTrue(
                    diagnostics.stream().anyMatch(line -> line.contains("redirect")),
                    "a redirect must produce a diagnostic, got " + diagnostics);
        } finally {
            otherOrigin.stop(0);
        }
    }

    @Test
    void uploadsStreamTheArtifactWithAFixedContentLength() throws Exception {
        WebDavSyncTarget target = new WebDavSyncTarget(config(true, 0, 0, "/backup", "", ""), diagnostics::add);
        final Path file = temporary.resolve("streamed.cmo3");
        Files.writeString(file, "streamed-content");
        final AtomicInteger opens = new AtomicInteger();
        target.sync(List.of(countingHandle(file, opens)));

        assertEquals(1, putCalls.get());
        assertEquals(1, opens.get(), "one attempt opens the artifact stream exactly once");
        assertEquals(
                List.of(String.valueOf("streamed-content".length())),
                putContentLengths,
                "the streamed PUT still carries the exact Content-Length");
        assertEquals("streamed-content", putBodies.get(0));
    }

    @Test
    void uploadReopensTheArtifactStreamOnEveryRetry() throws Exception {
        statusOverride = path -> path.startsWith("PUT ") && putCalls.get() == 1 ? 500 : null;
        WebDavSyncTarget target = new WebDavSyncTarget(config(true, 2, 5, "/backup", "", ""), diagnostics::add);
        final Path file = temporary.resolve("retried.cmo3");
        Files.writeString(file, "retried-content");
        final AtomicInteger opens = new AtomicInteger();
        target.sync(List.of(countingHandle(file, opens)));

        assertEquals(2, putCalls.get(), "the failed PUT must be retried");
        assertEquals(2, opens.get(), "each attempt re-opens the artifact stream");
        assertEquals(
                List.of("retried-content"),
                putBodies,
                "the successful attempt uploads the artifact body streamed from its own open");
    }

    @Test
    void unreadableArtifactFailsTheUploadThroughTheRetryPath() throws Exception {
        WebDavSyncTarget target = new WebDavSyncTarget(config(true, 0, 0, "/backup", "", ""), diagnostics::add);
        final AtomicInteger opens = new AtomicInteger();
        final BackupArtifactHandle vanished = new BackupArtifactHandle() {
            @Override
            public dev.turboism.sdk.cubism.backup.BackupArtifact artifact() {
                return new dev.turboism.sdk.cubism.backup.BackupArtifact("vanished.cmo3", 10, false);
            }

            @Override
            public long lastModifiedMillis() {
                return -1L;
            }

            @Override
            public java.io.InputStream openStream() throws IOException {
                opens.incrementAndGet();
                throw new IOException("vanished");
            }

            @Override
            public void discard() {}
        };

        final IllegalStateException failure =
                assertThrows(IllegalStateException.class, () -> target.sync(List.of(vanished)));
        assertTrue(failure.getMessage().contains("vanished.cmo3"), "the open failure surfaces as an upload failure");
        assertEquals(1, opens.get(), "the artifact stream was attempted once and not swallowed");
    }

    private static BackupArtifactHandle countingHandle(final Path file, final AtomicInteger opens) {
        final BackupArtifactHandle delegate = TestBackupArtifactHandle.of(file);
        return new BackupArtifactHandle() {
            @Override
            public dev.turboism.sdk.cubism.backup.BackupArtifact artifact() {
                return delegate.artifact();
            }

            @Override
            public long lastModifiedMillis() {
                return delegate.lastModifiedMillis();
            }

            @Override
            public java.io.InputStream openStream() throws IOException {
                opens.incrementAndGet();
                return delegate.openStream();
            }

            @Override
            public void discard() throws IOException {
                delegate.discard();
            }
        };
    }

    @Test
    void uploadRejectsMissingOrEmptyArtifacts() throws Exception {
        WebDavSyncTarget target = new WebDavSyncTarget(config(true, 0, 0, "/backup", "", ""), diagnostics::add);
        assertThrows(
                IllegalStateException.class,
                () -> target.upload(TestBackupArtifactHandle.of(temporary.resolve("missing.cmo3"))));
        Path empty = temporary.resolve("empty_backup2026_08_08_1206.cmo3");
        Files.writeString(empty, "");
        assertThrows(IllegalStateException.class, () -> target.upload(TestBackupArtifactHandle.of(empty)));
    }

    @Test
    void cachesVerifiedCollectionAcrossBatchAndSubsequentUploads() throws Exception {
        WebDavSyncTarget target =
                new WebDavSyncTarget(config(true, 0, 0, "/turboism-backup", "", ""), diagnostics::add);
        final List<BackupArtifactHandle> firstBatch = List.of(
                artifact("batch1_01.cmo3"),
                artifact("batch1_02.cmo3"),
                artifact("batch1_03.cmo3"),
                artifact("batch1_04.cmo3"),
                artifact("batch1_05.cmo3"));
        target.sync(firstBatch);

        assertEquals(1, countMethod("MKCOL"), "first batch must send at most 1 MKCOL");
        assertEquals(1, countMethod("PROPFIND"), "first batch must send at most 1 PROPFIND");
        assertEquals(5, countMethod("PUT"), "first batch must send 1 PUT per artifact");

        final List<BackupArtifactHandle> secondBatch = List.of(
                artifact("batch2_01.cmo3"),
                artifact("batch2_02.cmo3"),
                artifact("batch2_03.cmo3"),
                artifact("batch2_04.cmo3"),
                artifact("batch2_05.cmo3"));
        target.sync(secondBatch);

        assertEquals(1, countMethod("MKCOL"), "subsequent batch must send 0 additional MKCOL requests");
        assertEquals(1, countMethod("PROPFIND"), "subsequent batch must send 0 additional PROPFIND requests");
        assertEquals(10, countMethod("PUT"), "subsequent batch must send N PUT requests");
    }

    @Test
    void invalidatesCacheRecreatesCollectionAndSucceedsOn404And409AfterRemoteDeletion() throws Exception {
        for (int missingStatus : List.of(404, 409)) {
            for (int retryMax : List.of(0, 2)) {
                requests.clear();
                putCalls.set(0);
                final String remotePath = "/deleted-" + missingStatus + "-r" + retryMax;
                final java.util.concurrent.atomic.AtomicBoolean collectionDeleted =
                        new java.util.concurrent.atomic.AtomicBoolean(false);
                statusOverride = req -> {
                    if (req.equals("MKCOL " + remotePath) && collectionDeleted.compareAndSet(true, false)) {
                        return 201; // recreated collection
                    }
                    if (req.startsWith("PUT " + remotePath + "/") && collectionDeleted.get()) {
                        return missingStatus;
                    }
                    return null;
                };

                WebDavSyncTarget target =
                        new WebDavSyncTarget(config(true, retryMax, 1, remotePath, "", ""), diagnostics::add);
                target.sync(List.of(artifact("first-" + missingStatus + "-" + retryMax + ".cmo3")));
                assertEquals(1, countMethod("MKCOL"));
                assertEquals(1, countMethod("PROPFIND"));
                assertEquals(1, countMethod("PUT"));

                // Simulate external deletion of the remote collection between syncs.
                collectionDeleted.set(true);
                target.sync(List.of(artifact("recovered-" + missingStatus + "-" + retryMax + ".cmo3")));
                assertEquals(
                        2,
                        countMethod("MKCOL"),
                        "404/409 on PUT must invalidate cache and run MKCOL once (status=" + missingStatus
                                + ", retryMax=" + retryMax + ")");
                assertEquals(1, countMethod("PROPFIND"), "201 from recreated MKCOL needs no PROPFIND");
                assertEquals(
                        3,
                        countMethod("PUT"),
                        "failed PUT followed by retried PUT after MKCOL (status=" + missingStatus + ", retryMax="
                                + retryMax + ")");

                // Subsequent upload must reuse the re-cached collection without metadata requests.
                target.sync(List.of(artifact("after-" + missingStatus + "-" + retryMax + ".cmo3")));
                assertEquals(2, countMethod("MKCOL"), "recreated collection must be cached for subsequent uploads");
                assertEquals(4, countMethod("PUT"));
            }
        }
    }

    @Test
    void verifyAlwaysProbesLiveEvenAfterCacheIsPopulatedAndPopulatesCacheOnSuccess() throws Exception {
        WebDavSyncTarget target =
                new WebDavSyncTarget(config(true, 0, 0, "/turboism-backup", "", ""), diagnostics::add);
        target.sync(List.of(artifact("cached_01.cmo3")));
        assertEquals(1, countMethod("MKCOL"));
        assertEquals(1, countMethod("PROPFIND"));

        target.verify();
        assertEquals(2, countMethod("MKCOL"), "verify() must bypass the cache and issue a live MKCOL");
        assertEquals(2, countMethod("PROPFIND"), "verify() must bypass the cache and issue a live PROPFIND");

        // Fresh target: verify() first should populate the cache for subsequent uploads.
        requests.clear();
        WebDavSyncTarget verifiedFirst =
                new WebDavSyncTarget(config(true, 0, 0, "/verified-first", "", ""), diagnostics::add);
        verifiedFirst.verify();
        assertEquals(1, countMethod("MKCOL"));
        assertEquals(1, countMethod("PROPFIND"));

        verifiedFirst.sync(List.of(artifact("after_verify.cmo3")));
        assertEquals(1, countMethod("MKCOL"), "upload after verify() must reuse cached collection");
        assertEquals(1, countMethod("PROPFIND"), "upload after verify() must reuse cached collection");
        assertEquals(1, countMethod("PUT"));
    }

    @Test
    void concurrentFirstUploadsProbeCollectionAtMostOnce() throws Exception {
        final WebDavSyncTarget target =
                new WebDavSyncTarget(config(true, 0, 0, "/concurrent-cold", "", ""), diagnostics::add);
        final int workers = 4;
        final List<BackupArtifactHandle> handles = new java.util.ArrayList<>();
        for (int i = 0; i < workers; i++) {
            handles.add(artifact("concurrent_" + i + ".cmo3"));
        }
        final java.util.concurrent.CountDownLatch ready = new java.util.concurrent.CountDownLatch(workers);
        final java.util.concurrent.CountDownLatch start = new java.util.concurrent.CountDownLatch(1);
        final java.util.concurrent.ExecutorService pool = Executors.newFixedThreadPool(workers);
        try {
            final List<java.util.concurrent.Future<?>> futures = new java.util.ArrayList<>();
            for (BackupArtifactHandle handle : handles) {
                futures.add(pool.submit(() -> {
                    ready.countDown();
                    try {
                        start.await();
                    } catch (InterruptedException interrupted) {
                        Thread.currentThread().interrupt();
                        throw new RuntimeException(interrupted);
                    }
                    target.upload(handle);
                }));
            }
            assertTrue(ready.await(5, java.util.concurrent.TimeUnit.SECONDS));
            start.countDown();
            for (java.util.concurrent.Future<?> future : futures) {
                future.get(10, java.util.concurrent.TimeUnit.SECONDS);
            }
        } finally {
            pool.shutdownNow();
            target.close();
        }

        assertEquals(1, countMethod("MKCOL"), "concurrent cold-cache uploads must send at most 1 MKCOL");
        assertEquals(1, countMethod("PROPFIND"), "concurrent cold-cache uploads must send at most 1 PROPFIND");
        assertEquals(workers, countMethod("PUT"), "every concurrent upload must send 1 PUT");
    }

    @Test
    void listSnapshotsSendsDepthOnePropfindParsesMetadataDecodesNamesAndSortsNewestFirst() {
        propfindBody = """
                <?xml version="1.0" encoding="utf-8"?>
                <D:multistatus xmlns:D="DAV:">
                  <D:response>
                    <D:href>/turboism-backup/</D:href>
                    <D:propstat>
                      <D:prop><D:resourcetype><D:collection/></D:resourcetype></D:prop>
                      <D:status>HTTP/1.1 200 OK</D:status>
                    </D:propstat>
                  </D:response>
                  <D:response>
                    <D:href>/turboism-backup/subfolder/</D:href>
                    <D:propstat>
                      <D:prop><D:resourcetype><D:collection/></D:resourcetype></D:prop>
                      <D:status>HTTP/1.1 200 OK</D:status>
                    </D:propstat>
                  </D:response>
                  <D:response>
                    <D:href>/turboism-backup/older.cmo3</D:href>
                    <D:propstat>
                      <D:prop>
                        <D:getcontentlength>1024</D:getcontentlength>
                        <D:getlastmodified>Sat, 08 Aug 2026 10:00:00 GMT</D:getlastmodified>
                        <D:resourcetype/>
                      </D:prop>
                      <D:status>HTTP/1.1 200 OK</D:status>
                    </D:propstat>
                  </D:response>
                  <D:response>
                    <D:href>/turboism-backup/model%20%E5%A4%87%E4%BB%BD+v2.cmo3</D:href>
                    <D:propstat>
                      <D:prop>
                        <D:getcontentlength>4096</D:getcontentlength>
                        <D:getlastmodified>Sun, 09 Aug 2026 12:30:00 GMT</D:getlastmodified>
                      </D:prop>
                      <D:status>HTTP/1.1 200 OK</D:status>
                    </D:propstat>
                  </D:response>
                  <D:response>
                    <D:href>/turboism-backup/no-metadata.cmo3</D:href>
                    <D:propstat>
                      <D:prop><D:resourcetype/></D:prop>
                      <D:status>HTTP/1.1 200 OK</D:status>
                    </D:propstat>
                  </D:response>
                  <D:response>
                    <D:href>/turboism-backup/sub/nested.cmo3</D:href>
                    <D:propstat>
                      <D:prop><D:getcontentlength>10</D:getcontentlength></D:prop>
                      <D:status>HTTP/1.1 200 OK</D:status>
                    </D:propstat>
                  </D:response>
                </D:multistatus>
                """;
        final WebDavSyncTarget target =
                new WebDavSyncTarget(config(true, 0, 0, "/turboism-backup", "", ""), diagnostics::add);

        final List<RemoteBackupEntry> entries = target.listSnapshots();

        assertEquals("1", lastPropfindDepth, "listSnapshots must send Depth: 1");
        assertEquals(3, entries.size(), "must exclude self, subcollections, and nested paths");
        assertEquals("model 备份+v2.cmo3", entries.get(0).fileName());
        assertEquals(4096L, entries.get(0).sizeBytes());
        assertEquals(
                java.util.Optional.of(java.time.Instant.parse("2026-08-09T12:30:00Z")),
                entries.get(0).lastModified());
        assertEquals("older.cmo3", entries.get(1).fileName());
        assertEquals(1024L, entries.get(1).sizeBytes());
        assertEquals("no-metadata.cmo3", entries.get(2).fileName());
        assertEquals(-1L, entries.get(2).sizeBytes());
        assertTrue(entries.get(2).lastModified().isEmpty());
    }

    @Test
    void listSnapshotsRejectsXxeAndMalformedXml() {
        final WebDavSyncTarget target =
                new WebDavSyncTarget(config(true, 0, 0, "/turboism-backup", "", ""), diagnostics::add);

        propfindBody = """
                <?xml version="1.0" encoding="utf-8"?>
                <!DOCTYPE foo [ <!ENTITY xxe SYSTEM "file:///etc/passwd"> ]>
                <D:multistatus xmlns:D="DAV:">
                  <D:response><D:href>/turboism-backup/&xxe;.cmo3</D:href></D:response>
                </D:multistatus>
                """;
        final IllegalStateException xxeFailure = assertThrows(IllegalStateException.class, target::listSnapshots);
        assertTrue(xxeFailure.getMessage().contains("invalid xml"));

        propfindBody = "<D:multistatus xmlns:D=\"DAV:\"><D:response>";
        final IllegalStateException malformedFailure = assertThrows(IllegalStateException.class, target::listSnapshots);
        assertTrue(malformedFailure.getMessage().contains("invalid xml"));
    }

    @Test
    void listSnapshotsAndDownloadFailClosedOnRedirectsWithoutLeakingLocationTokenOrCredentials() {
        redirectLocation = "https://other.example/redirect?token=topsecret-token-value";
        final WebDavSyncTarget target =
                new WebDavSyncTarget(config(true, 0, 0, "/backup", "alice", "s3cret!"), diagnostics::add);

        final IllegalStateException propfindRedirect = assertThrows(IllegalStateException.class, target::listSnapshots);
        assertTrue(propfindRedirect.getMessage().contains("302"));
        assertFalse(propfindRedirect.getMessage().contains("topsecret-token-value"));
        assertFalse(propfindRedirect.getMessage().contains("s3cret!"));

        final IllegalStateException getRedirect = assertThrows(
                IllegalStateException.class, () -> target.download("model.cmo3", java.io.ByteArrayOutputStream::new));
        assertTrue(getRedirect.getMessage().contains("302"));
        assertFalse(getRedirect.getMessage().contains("topsecret-token-value"));
        assertFalse(getRedirect.getMessage().contains("s3cret!"));
        for (String line : diagnostics) {
            assertFalse(line.contains("topsecret-token-value"));
            assertFalse(line.contains("s3cret!"));
        }
    }

    @Test
    void downloadStreamsPayloadAndRetriesTransientFiveHundred() throws Exception {
        final byte[] expected = "streamed-remote-snapshot-content".getBytes(java.nio.charset.StandardCharsets.UTF_8);
        getBody = expected;
        statusOverride = req -> req.startsWith("GET ") && getCalls.get() == 1 ? 503 : null;
        final WebDavSyncTarget target = new WebDavSyncTarget(config(true, 2, 5, "/backup", "", ""), diagnostics::add);
        final java.io.ByteArrayOutputStream captured = new java.io.ByteArrayOutputStream();

        final long bytes = target.download("model 备份.cmo3", () -> {
            captured.reset();
            return captured;
        });

        assertEquals(expected.length, bytes);
        assertEquals(2, getCalls.get(), "transient 503 must be retried");
        org.junit.jupiter.api.Assertions.assertArrayEquals(expected, captured.toByteArray());
        assertTrue(rawRequests.contains("GET /backup/model%20%E5%A4%87%E4%BB%BD.cmo3"));
    }

    @Test
    void downloadDoesNotRetryClientErrorsAndRejectsPathTraversal() {
        statusOverride = req -> req.startsWith("GET ") ? 404 : null;
        final WebDavSyncTarget target = new WebDavSyncTarget(config(true, 2, 5, "/backup", "", ""), diagnostics::add);

        final IllegalStateException notFound = assertThrows(
                IllegalStateException.class, () -> target.download("missing.cmo3", java.io.ByteArrayOutputStream::new));
        assertTrue(notFound.getMessage().contains("404"));
        assertEquals(1, getCalls.get(), "404 must fail immediately without retry");

        assertThrows(
                IllegalArgumentException.class,
                () -> target.download("../escape.cmo3", java.io.ByteArrayOutputStream::new));
        assertThrows(
                IllegalArgumentException.class,
                () -> target.download("sub/file.cmo3", java.io.ByteArrayOutputStream::new));
        assertThrows(
                IllegalArgumentException.class,
                () -> target.download("sub\\file.cmo3", java.io.ByteArrayOutputStream::new));
    }

    @Test
    void downloadDetectsIncompleteBodyAgainstContentLength() {
        getBody = "short".getBytes(java.nio.charset.StandardCharsets.UTF_8);
        getDeclaredContentLength = 100L;
        final WebDavSyncTarget target = new WebDavSyncTarget(config(true, 0, 0, "/backup", "", ""), diagnostics::add);

        final IllegalStateException incomplete = assertThrows(
                IllegalStateException.class,
                () -> target.download("truncated.cmo3", java.io.ByteArrayOutputStream::new));
        assertTrue(
                incomplete.getMessage().contains("incomplete")
                        || incomplete.getMessage().contains("exhausted"),
                "truncated stream must fail closed, got: " + incomplete.getMessage());
    }

    @Test
    void verifyAsyncSucceedsAndCancelsInFlightRequestPromptly() throws Exception {
        try (WebDavSyncTarget target =
                new WebDavSyncTarget(config(true, 0, 0, "/async-ok", "", ""), diagnostics::add)) {
            target.verifyAsync().get(5, TimeUnit.SECONDS);
            assertTrue(requests.contains("MKCOL /async-ok"));
            assertTrue(requests.contains("PROPFIND /async-ok"));
        }

        final CountDownLatch requestReceived = new CountDownLatch(1);
        final CountDownLatch releaseServer = new CountDownLatch(1);
        server.createContext("/slow-probe", exchange -> {
            requestReceived.countDown();
            try {
                releaseServer.await(10, TimeUnit.SECONDS);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            } finally {
                exchange.close();
            }
        });

        try (WebDavSyncTarget slowTarget =
                new WebDavSyncTarget(config(true, 0, 0, "/slow-probe", "", ""), diagnostics::add)) {
            final CompletableFuture<Void> future = slowTarget.verifyAsync();
            assertTrue(requestReceived.await(5, TimeUnit.SECONDS), "probe request should reach server");
            assertFalse(future.isDone(), "probe must remain in flight while server hangs");

            final long cancelStartNanos = System.nanoTime();
            assertTrue(future.cancel(true), "verifyAsync future must be cancelable");
            assertTrue(future.isCancelled(), "future must report cancelled immediately");
            assertThrows(CancellationException.class, future::join);
            final long elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - cancelStartNanos);
            assertTrue(elapsedMs < 2000L, "cancellation must complete promptly without waiting for timeout");
        } finally {
            releaseServer.countDown();
        }
    }

    private long countMethod(final String method) {
        final String prefix = method + " ";
        return requests.stream().filter(req -> req.startsWith(prefix)).count();
    }
}
