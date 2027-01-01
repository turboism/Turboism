package dev.turboism.pluginmanagement;

import dev.turboism.delivery.http.HttpConnectionFactory;

import static org.junit.jupiter.api.Assertions.*;

import dev.turboism.pluginmanagement.PluginCatalog.CatalogArtifact;
import dev.turboism.pluginmanagement.PluginCatalogClient.DownloadControl;
import dev.turboism.pluginmanagement.PluginCatalogClient.DownloadFailure;
import dev.turboism.pluginmanagement.PluginCatalogClient.DownloadProgress;
import dev.turboism.pluginmanagement.PluginCatalogVerifier.PluginCatalogVerificationException;
import dev.turboism.pluginmanagement.PluginCatalogVerifier.TrustedKey;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.SocketTimeoutException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.MessageDigest;
import java.security.Signature;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import javax.net.ssl.SSLHandshakeException;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class PluginCatalogDownloadTest {
    private static final URI ARTIFACT = URI.create("https://github.com/turboism/test/releases/download/v1/test.jar");
    private static final URI ZIP_ARTIFACT =
            URI.create("https://github.com/turboism/test/releases/download/v1/test.zip");
    private static final byte[] BYTES = new byte[] {1, 2, 3, 4};

    @TempDir
    Path home;

    @Test
    void verifiesBytesAndReportsProgress() throws Exception {
        final List<DownloadProgress> progress = new ArrayList<>();
        final List<URI> requests = new ArrayList<>();
        final Path target = home.resolve("download.jar");
        client(uri -> {
                    requests.add(uri);
                    return new Response();
                })
                .downloadArtifact(ARTIFACT, BYTES.length, hash(), target, new DownloadControl(), progress::add);
        assertEquals(List.of(ARTIFACT), requests);
        assertArrayEquals(BYTES, Files.readAllBytes(target));
        assertEquals(new DownloadProgress(0, 4), progress.get(0));
        assertEquals(new DownloadProgress(4, 4), progress.get(progress.size() - 1));
    }

    @Test
    void retriesTransientResponseTimeoutOnlyOnce() throws Exception {
        final AtomicInteger attempts = new AtomicInteger();
        final PluginCatalogClient client = client(uri -> attempts.incrementAndGet() == 1
                ? new Response() {
                    @Override
                    public int getResponseCode() throws IOException {
                        throw new SocketTimeoutException("test timeout");
                    }
                }
                : new Response());
        client.downloadArtifact(ARTIFACT, 4, hash(), home.resolve("download.jar"));
        assertEquals(2, attempts.get());
    }

    @Test
    void repeatedReadTimeoutFallsBackThenStopsAfterTwoOriginAttempts() throws Exception {
        final AtomicInteger attempts = new AtomicInteger();
        final PluginCatalogClient client = client(uri -> {
            attempts.incrementAndGet();
            return new Response() {
                @Override
                public InputStream getInputStream() {
                    return new InputStream() {
                        @Override
                        public int read() throws IOException {
                            throw new SocketTimeoutException("idle");
                        }
                    };
                }
            };
        });
        final Path target = home.resolve("download.jar");
        final var failure = assertThrows(DownloadFailure.class, () -> client.downloadArtifact(artifact(), target));
        assertEquals("PLUGIN_DOWNLOAD_READ_TIMEOUT", failure.code());
        assertEquals(3, attempts.get());
        assertFalse(Files.exists(target));
    }

    @Test
    void neverRetriesOrPublishesHashMismatch() throws Exception {
        final AtomicInteger attempts = new AtomicInteger();
        final var client = client(uri -> {
            attempts.incrementAndGet();
            return new Response();
        });
        final Path target = home.resolve("download.jar");
        final var failure =
                assertThrows(DownloadFailure.class, () -> client.downloadArtifact(ARTIFACT, 4, "0".repeat(64), target));
        assertEquals("PLUGIN_ARTIFACT_HASH_MISMATCH", failure.code());
        assertEquals(1, attempts.get());
        assertFalse(Files.exists(target));
    }

    @Test
    void reportsDiskFailureWithoutDeletingAnExistingDirectory() throws Exception {
        final Path target = Files.createDirectory(home.resolve("directory"));
        final List<URI> requests = new ArrayList<>();
        final var failure = assertThrows(
                DownloadFailure.class,
                () -> client(uri -> {
                            requests.add(uri);
                            return uri.equals(apiUri()) ? redirect(cdnUri().toString()) : new Response();
                        })
                        .downloadArtifact(artifact(), target));
        assertEquals("PLUGIN_DOWNLOAD_WRITE_FAILED", failure.code());
        assertEquals(List.of(apiUri(), cdnUri()), requests);
        assertTrue(Files.isDirectory(target));
    }

    @Test
    void cancellationDisconnectsBlockedRequestWithoutBlockingEdt() throws Exception {
        final CountDownLatch entered = new CountDownLatch(1);
        final CountDownLatch disconnected = new CountDownLatch(1);
        final AtomicBoolean disconnectOnEdt = new AtomicBoolean();
        final var control = new DownloadControl();
        final var client = client(uri -> new Response() {
            @Override
            public int getResponseCode() throws IOException {
                entered.countDown();
                try {
                    if (!disconnected.await(5, TimeUnit.SECONDS)) throw new IOException("test stalled");
                } catch (InterruptedException failure) {
                    Thread.currentThread().interrupt();
                }
                throw new IOException("disconnected");
            }

            @Override
            public void disconnect() {
                if (SwingUtilities.isEventDispatchThread()) disconnectOnEdt.set(true);
                disconnected.countDown();
            }
        });
        final var work = CompletableFuture.supplyAsync(() -> assertThrows(
                DownloadFailure.class,
                () -> client.downloadArtifact(
                        ARTIFACT, 4, hash(), home.resolve("download.jar"), control, ignored -> {})));
        assertTrue(entered.await(5, TimeUnit.SECONDS));
        SwingUtilities.invokeAndWait(() -> assertTrue(control.cancel()));
        assertEquals("PLUGIN_DOWNLOAD_CANCELLED", work.get(5, TimeUnit.SECONDS).code());
        assertFalse(disconnectOnEdt.get());
        assertFalse(Files.exists(home.resolve("download.jar")));
    }

    @Test
    void cancellationFromProgressDeletesPartialDownload() throws Exception {
        final var control = new DownloadControl();
        final Path target = home.resolve("download.jar");
        final var failure = assertThrows(
                DownloadFailure.class,
                () -> client(uri -> new Response()).downloadArtifact(ARTIFACT, 4, hash(), target, control, progress -> {
                    if (progress.receivedBytes() > 0) control.cancel();
                }));
        assertEquals("PLUGIN_DOWNLOAD_CANCELLED", failure.code());
        assertFalse(Files.exists(target));
        assertFalse(control.beginCommit());
    }

    @Test
    void commitBoundaryRejectsLateCancellation() {
        final var control = new DownloadControl();
        assertTrue(control.beginCommit());
        assertFalse(control.cancel());
        assertFalse(control.isCancelled());
        assertFalse(control.canCancel());
    }

    @Test
    void totalBudgetRejectsLateReadAndCleansOutput() throws Exception {
        final var client = new PluginCatalogClient(
                PluginCatalogClient.CATALOG_URI,
                PluginCatalogClient.SIGNATURE_URI,
                Duration.ofMillis(50),
                uri -> new Response() {
                    @Override
                    public InputStream getInputStream() {
                        return new ByteArrayInputStream(BYTES) {
                            @Override
                            public synchronized int read(byte[] bytes, int offset, int length) {
                                try {
                                    Thread.sleep(100);
                                } catch (InterruptedException failure) {
                                    Thread.currentThread().interrupt();
                                }
                                return super.read(bytes, offset, length);
                            }
                        };
                    }
                });
        final Path target = home.resolve("download.jar");
        final var failure = assertThrows(DownloadFailure.class, () -> client.downloadArtifact(artifact(), target));
        assertEquals("PLUGIN_DOWNLOAD_DEADLINE_EXCEEDED", failure.code());
        assertFalse(Files.exists(target));
    }

    @Test
    void refusesRedirectOutsideApprovedHosts() throws Exception {
        final var client = client(uri -> new Response() {
            @Override
            public int getResponseCode() {
                return 302;
            }

            @Override
            public String getHeaderField(String name) {
                return "Location".equals(name) ? "https://unapproved.example/plugin.jar" : null;
            }
        });
        final IOException failure = assertThrows(
                IOException.class, () -> client.downloadArtifact(artifact(), home.resolve("download.jar")));
        assertTrue(failure.getMessage().contains("unapproved plugin CDN redirect"));
    }

    @Test
    void downloadsThroughExactApiAndCdnContractWithoutContactingGithub() throws Exception {
        final List<URI> requests = new ArrayList<>();
        final Path target = home.resolve("accelerated.jar");
        client(uri -> {
                    requests.add(uri);
                    return uri.getHost().equals("api.turboism.dev") ? redirect(cdnUri().toString()) : new Response();
                })
                .downloadArtifact(artifact(), target);
        assertEquals(List.of(apiUri(), cdnUri()), requests);
        assertArrayEquals(BYTES, Files.readAllBytes(target));
    }

    @Test
    void missingOrUnavailableApiAutomaticallyUsesSignedGithubUrl() throws Exception {
        for (int status : List.of(403, 404, 408, 410, 429, 500, 501, 503, 507, 599)) {
            final List<URI> requests = new ArrayList<>();
            client(uri -> {
                        requests.add(uri);
                        return uri.getHost().equals("api.turboism.dev") ? response(status) : new Response();
                    })
                    .downloadArtifact(artifact(), home.resolve("fallback-" + status + ".jar"));
            assertEquals(List.of(apiUri(), ARTIFACT), requests);
        }
    }

    @Test
    void unavailableCdnFallsBackAndKeepsGithubReleaseRedirectSupport() throws Exception {
        for (boolean timeout : List.of(false, true)) {
            final List<URI> requests = new ArrayList<>();
            final URI githubCdn = URI.create("https://release-assets.githubusercontent.com/assets/test.jar?token=test");
            client(uri -> {
                        requests.add(uri);
                        if (uri.getHost().equals("api.turboism.dev")) return redirect(cdnUri().toString());
                        if (uri.getHost().equals("dl.turboism.dev")) {
                            if (!timeout) return response(503);
                            return new Response() {
                                @Override
                                public int getResponseCode() throws IOException {
                                    throw new SocketTimeoutException("CDN offline");
                                }
                            };
                        }
                        return uri.equals(ARTIFACT) ? redirect(githubCdn.toString()) : new Response();
                    })
                    .downloadArtifact(artifact(), home.resolve("cdn-fallback-" + timeout + ".jar"));
            assertEquals(List.of(apiUri(), cdnUri(), ARTIFACT, githubCdn), requests);
        }
    }

    @Test
    void partialCdnNetworkFailureRestartsOriginalDownloadFromZero() throws Exception {
        final List<URI> requests = new ArrayList<>();
        final List<DownloadProgress> progress = new ArrayList<>();
        final Path target = home.resolve("partial-fallback.jar");
        client(uri -> {
                    requests.add(uri);
                    if (uri.getHost().equals("api.turboism.dev")) return redirect(cdnUri().toString());
                    if (!uri.getHost().equals("dl.turboism.dev")) return new Response();
                    return new Response() {
                        @Override
                        public InputStream getInputStream() {
                            return new InputStream() {
                                boolean sent;

                                @Override
                                public int read() throws IOException {
                                    if (sent) throw new SocketTimeoutException("interrupted CDN body");
                                    sent = true;
                                    return BYTES[0];
                                }
                            };
                        }
                    };
                })
                .downloadArtifact(artifact(), target, new DownloadControl(), progress::add);
        assertEquals(List.of(apiUri(), cdnUri(), ARTIFACT), requests);
        assertArrayEquals(BYTES, Files.readAllBytes(target));
        final int partial = progress.indexOf(new DownloadProgress(1, 4));
        assertTrue(partial >= 0);
        assertTrue(progress.subList(partial + 1, progress.size()).contains(new DownloadProgress(0, 4)));
    }

    @Test
    void mirrorRedirectCannotChangeHashFilenameHostPortOrQuery() throws Exception {
        final String expected = cdnUri().toString();
        for (String location : List.of(
                expected.replace(hash(), "0".repeat(64)), expected.replace("test.jar", "other.jar"),
                expected.replace("dl.turboism.dev", "unapproved.example"), expected + "?url=other",
                expected.replace("https:", "http:"), expected.replace("dl.turboism.dev", "dl.turboism.dev:444"))) {
            final AtomicInteger requests = new AtomicInteger();
            assertThrows(
                    IOException.class,
                    () -> client(uri -> {
                                requests.incrementAndGet();
                                return redirect(location);
                            })
                            .downloadArtifact(artifact(), home.resolve("redirect.jar")));
            assertEquals(1, requests.get());
        }
    }

    @Test
    void invalidCdnBytesAreDiscardedBeforeVerifiedGithubFallback() throws Exception {
        for (String defect : List.of("hash", "short", "long", "empty", "null", "length")) {
            final List<URI> requests = new ArrayList<>();
            final Path target = home.resolve("invalid-cdn-" + defect + ".jar");
            client(uri -> {
                        requests.add(uri);
                        if (uri.equals(apiUri())) return redirect(cdnUri().toString());
                        if (uri.equals(ARTIFACT)) {
                            assertFalse(Files.exists(target), "Rejected CDN file must be discarded: " + defect);
                            return new Response();
                        }
                        return new Response() {
                            @Override
                            public long getContentLengthLong() {
                                return defect.equals("length") ? 3 : BYTES.length;
                            }

                            @Override
                            public InputStream getInputStream() {
                                return switch (defect) {
                                    case "hash" -> new ByteArrayInputStream(new byte[] {4, 3, 2, 1});
                                    case "short" -> new ByteArrayInputStream(new byte[] {1, 2});
                                    case "long" -> new ByteArrayInputStream(new byte[] {1, 2, 3, 4, 5});
                                    case "empty" -> new ByteArrayInputStream(new byte[0]);
                                    case "null" -> null;
                                    default -> new ByteArrayInputStream(BYTES);
                                };
                            }
                        };
                    })
                    .downloadArtifact(artifact(), target);
            assertEquals(List.of(apiUri(), cdnUri(), ARTIFACT), requests);
            assertArrayEquals(BYTES, Files.readAllBytes(target));
        }
    }

    @Test
    void corruptGithubFallbackIsStillRejectedWithoutRetry() throws Exception {
        final List<URI> requests = new ArrayList<>();
        final Path target = home.resolve("corrupt-cdn.jar");
        final var failure = assertThrows(
                DownloadFailure.class,
                () -> client(uri -> {
                            requests.add(uri);
                            if (uri.getHost().equals("api.turboism.dev")) return redirect(cdnUri().toString());
                            return new Response() {
                                @Override
                                public InputStream getInputStream() {
                                    return new ByteArrayInputStream(new byte[] {4, 3, 2, 1});
                                }
                            };
                        })
                        .downloadArtifact(artifact(), target));
        assertEquals("PLUGIN_ARTIFACT_HASH_MISMATCH", failure.code());
        assertEquals(List.of(apiUri(), cdnUri(), ARTIFACT), requests);
        assertFalse(Files.exists(target));
    }

    @Test
    void cancellationAtCdnDoesNotStartGithubFallback() throws Exception {
        final List<URI> requests = new ArrayList<>();
        final DownloadControl control = new DownloadControl();
        final var failure = assertThrows(
                DownloadFailure.class,
                () -> client(uri -> {
                            requests.add(uri);
                            if (uri.getHost().equals("api.turboism.dev")) return redirect(cdnUri().toString());
                            control.cancel();
                            return new Response();
                        })
                        .downloadArtifact(artifact(), home.resolve("cancelled.jar"), control, ignored -> {}));
        assertEquals("PLUGIN_DOWNLOAD_CANCELLED", failure.code());
        assertEquals(List.of(apiUri(), cdnUri()), requests);
    }

    @Test
    void accelerationUsesCatalogFilenameAndFallbackRetainsOriginalUrl() throws Exception {
        final List<URI> requests = new ArrayList<>();
        final CatalogArtifact entry = new CatalogArtifact(
                CatalogArtifact.MEDIA_TYPE,
                "signed-name.jar",
                ARTIFACT.toString(),
                hash(),
                "0".repeat(64),
                BYTES.length);
        client(uri -> {
                    requests.add(uri);
                    return uri.getHost().equals("api.turboism.dev") ? response(404) : new Response();
                })
                .downloadArtifact(entry, home.resolve("named.jar"));
        assertEquals(
                List.of(
                        URI.create("https://api.turboism.dev/v1/plugins/artifacts/" + hash() + "/signed-name.jar"),
                        ARTIFACT),
                requests);
    }

    @Test
    void unsafeCatalogFilenameIsRejectedBeforeNetworkAccess() throws Exception {
        final AtomicInteger requests = new AtomicInteger();
        for (String fileName : List.of(
                "../test.jar",
                "test.jar?x=1",
                "test%2f.jar",
                "test.jar#x",
                "test.zip",
                "test.tar.gz",
                "test.JAR",
                "test.Jar")) {
            final CatalogArtifact entry = new CatalogArtifact(
                    CatalogArtifact.MEDIA_TYPE, fileName, ARTIFACT.toString(), hash(), "0".repeat(64), BYTES.length);
            assertThrows(
                    IOException.class,
                    () -> client(uri -> {
                                requests.incrementAndGet();
                                return new Response();
                            })
                            .downloadArtifact(entry, home.resolve("unsafe.jar")));
        }
        for (String fileName : List.of(
                "../test.zip",
                "test.zip?x=1",
                "test%2f.zip",
                "test.zip#x",
                "test.jar",
                "test.tar.gz",
                "test.ZIP",
                "test.Zip")) {
            final CatalogArtifact entry = new CatalogArtifact(
                    CatalogArtifact.MEDIA_TYPE_ZIP,
                    fileName,
                    ZIP_ARTIFACT.toString(),
                    hash(),
                    "0".repeat(64),
                    BYTES.length);
            assertThrows(
                    IOException.class,
                    () -> client(uri -> {
                                requests.incrementAndGet();
                                return new Response();
                            })
                            .downloadArtifact(entry, home.resolve("unsafe.zip")));
        }
        for (String mediaType : List.of("application/octet-stream", "APPLICATION/ZIP", "APPLICATION/JAVA-ARCHIVE")) {
            final CatalogArtifact entry = new CatalogArtifact(
                    mediaType, "test.zip", ZIP_ARTIFACT.toString(), hash(), "0".repeat(64), BYTES.length);
            assertThrows(
                    IOException.class,
                    () -> client(uri -> {
                                requests.incrementAndGet();
                                return new Response();
                            })
                            .downloadArtifact(entry, home.resolve("unsupported-media.zip")));
        }
        assertEquals(0, requests.get());
    }

    @Test
    void downloadsZipArtifactThroughExactApiAndCdnContractWithMatchingAcceptHeader() throws Exception {
        final List<URI> requests = new ArrayList<>();
        final List<String> acceptHeaders = new ArrayList<>();
        final Path target = home.resolve("accelerated.zip");
        client(uri -> {
                    requests.add(uri);
                    return uri.getHost().equals("api.turboism.dev")
                            ? recordingRedirect(zipCdnUri().toString(), acceptHeaders)
                            : recordingResponse(acceptHeaders);
                })
                .downloadArtifact(zipArtifact(), target);
        assertEquals(List.of(zipApiUri(), zipCdnUri()), requests);
        assertEquals(List.of(CatalogArtifact.MEDIA_TYPE_ZIP, CatalogArtifact.MEDIA_TYPE_ZIP), acceptHeaders);
        assertArrayEquals(BYTES, Files.readAllBytes(target));
    }

    @Test
    void zipArtifactFallsBackToSignedGithubReleaseUrlWithMatchingAcceptHeader() throws Exception {
        final List<URI> requests = new ArrayList<>();
        final List<String> acceptHeaders = new ArrayList<>();
        final Path target = home.resolve("fallback.zip");
        client(uri -> {
                    requests.add(uri);
                    return uri.getHost().equals("api.turboism.dev")
                            ? recordingResponse(404, acceptHeaders)
                            : recordingResponse(acceptHeaders);
                })
                .downloadArtifact(zipArtifact(), target);
        assertEquals(List.of(zipApiUri(), ZIP_ARTIFACT), requests);
        assertEquals(List.of(CatalogArtifact.MEDIA_TYPE_ZIP, CatalogArtifact.MEDIA_TYPE_ZIP), acceptHeaders);
        assertArrayEquals(BYTES, Files.readAllBytes(target));
    }

    @Test
    void jarArtifactSendsJarAcceptHeaderOnApiAndCdn() throws Exception {
        final List<String> acceptHeaders = new ArrayList<>();
        final Path target = home.resolve("accept-check.jar");
        client(uri -> uri.getHost().equals("api.turboism.dev")
                        ? recordingRedirect(cdnUri().toString(), acceptHeaders)
                        : recordingResponse(acceptHeaders))
                .downloadArtifact(artifact(), target);
        assertEquals(List.of(CatalogArtifact.MEDIA_TYPE, CatalogArtifact.MEDIA_TYPE), acceptHeaders);
        assertArrayEquals(BYTES, Files.readAllBytes(target));
    }

    @Test
    void uriOverloadSelectsAcceptHeaderByExtension() throws Exception {
        final List<String> jarAcceptHeaders = new ArrayList<>();
        client(uri -> recordingResponse(jarAcceptHeaders))
                .downloadArtifact(ARTIFACT, BYTES.length, hash(), home.resolve("uri-check.jar"));
        assertEquals(List.of(CatalogArtifact.MEDIA_TYPE), jarAcceptHeaders);

        final List<String> zipAcceptHeaders = new ArrayList<>();
        client(uri -> recordingResponse(zipAcceptHeaders))
                .downloadArtifact(ZIP_ARTIFACT, BYTES.length, hash(), home.resolve("uri-check.zip"));
        assertEquals(List.of(CatalogArtifact.MEDIA_TYPE_ZIP), zipAcceptHeaders);

        assertThrows(
                IOException.class,
                () -> client(uri -> new Response())
                        .downloadArtifact(
                                URI.create("https://github.com/turboism/test/releases/download/v1/test.ZIP"),
                                BYTES.length,
                                hash(),
                                home.resolve("uppercase.zip")));
    }

    @Test
    void zipMirrorRedirectCannotChangeHashOrFilename() throws Exception {
        final String expected = zipCdnUri().toString();
        for (String location : List.of(
                expected.replace(hash(), "0".repeat(64)),
                expected.replace("test.zip", "other.zip"),
                expected.replace("test.zip", "test.jar"))) {
            final AtomicInteger requests = new AtomicInteger();
            assertThrows(
                    IOException.class,
                    () -> client(uri -> {
                                requests.incrementAndGet();
                                return redirect(location);
                            })
                            .downloadArtifact(zipArtifact(), home.resolve("redirect.zip")));
            assertEquals(1, requests.get());
        }
    }

    @Test
    void zipCatalogArtifactAcceptsZipFilenameAndRejectsMismatchedExtension() throws Exception {
        final URI zipArtifact = URI.create("https://github.com/example/plugin/releases/download/v1.0.0/test.zip");
        final List<URI> requests = new ArrayList<>();
        final CatalogArtifact validZip = new CatalogArtifact(
                CatalogArtifact.MEDIA_TYPE_ZIP,
                "signed-python.zip",
                zipArtifact.toString(),
                hash(),
                "0".repeat(64),
                BYTES.length);
        final Path target = home.resolve("python-plugin.zip");
        client(uri -> {
                    requests.add(uri);
                    return uri.getHost().equals("api.turboism.dev") ? response(404) : new Response();
                })
                .downloadArtifact(validZip, target);
        assertEquals(
                List.of(
                        URI.create("https://api.turboism.dev/v1/plugins/artifacts/" + hash() + "/signed-python.zip"),
                        zipArtifact),
                requests);
        assertArrayEquals(BYTES, Files.readAllBytes(target));

        final AtomicInteger rejectedRequests = new AtomicInteger();
        for (String fileName : List.of("../test.zip", "test.zip?x=1", "test.jar")) {
            final CatalogArtifact invalidZip = new CatalogArtifact(
                    CatalogArtifact.MEDIA_TYPE_ZIP,
                    fileName,
                    zipArtifact.toString(),
                    hash(),
                    "0".repeat(64),
                    BYTES.length);
            assertThrows(
                    IOException.class,
                    () -> client(uri -> {
                                rejectedRequests.incrementAndGet();
                                return new Response();
                            })
                            .downloadArtifact(invalidZip, home.resolve("unsafe.zip")));
        }
        assertEquals(0, rejectedRequests.get());
    }

    @Test
    void cdnTlsFailureFallsBackToSignedGithubUrl() throws Exception {
        final List<URI> requests = new ArrayList<>();
        final Path target = home.resolve("tls-fallback.jar");
        client(uri -> {
                    requests.add(uri);
                    if (uri.equals(apiUri())) return redirect(cdnUri().toString());
                    if (uri.equals(cdnUri())) throw new SSLHandshakeException("CDN handshake failed");
                    return new Response();
                })
                .downloadArtifact(artifact(), target);
        assertEquals(List.of(apiUri(), cdnUri(), ARTIFACT), requests);
        assertArrayEquals(BYTES, Files.readAllBytes(target));
    }

    @Test
    void artifactSizeLimitIs32MiBAndClientRejectsAboveLimitWith32MiBMessage() throws Exception {
        final long sixteenMiB = 16L * 1024L * 1024L;
        final long thirtyTwoMiB = 32L * 1024L * 1024L;
        assertEquals(thirtyTwoMiB, PluginCatalogVerifier.MAX_ARTIFACT_BYTES);

        final AtomicInteger rejectedRequests = new AtomicInteger();
        final IOException aboveLimit = assertThrows(
                IOException.class,
                () -> client(uri -> {
                            rejectedRequests.incrementAndGet();
                            return new Response();
                        })
                        .downloadArtifact(ZIP_ARTIFACT, thirtyTwoMiB + 1L, hash(), home.resolve("oversized.zip")));
        assertTrue(aboveLimit.getMessage().contains("1..32 MiB"), aboveLimit.getMessage());
        assertEquals(0, rejectedRequests.get());

        // 16 MiB and 32 MiB expected sizes pass the pre-flight bound check (reaching the HTTP layer).
        for (long boundary : List.of(sixteenMiB, thirtyTwoMiB)) {
            final AtomicInteger attempts = new AtomicInteger();
            assertThrows(
                    DownloadFailure.class,
                    () -> client(uri -> {
                                attempts.incrementAndGet();
                                return response(404);
                            })
                            .downloadArtifact(
                                    ZIP_ARTIFACT, boundary, hash(), home.resolve("boundary-" + boundary + ".zip")));
            assertTrue(attempts.get() >= 1, "expected HTTP layer to be reached for size " + boundary);
        }
    }

    @Test
    void verifierAccepts16MiBAnd32MiBArtifactsAndIsolatesOversizedReleases() throws Exception {
        final long sixteenMiB = 16L * 1024L * 1024L;
        final long twentyFourMiB = 24L * 1024L * 1024L;
        final long thirtyTwoMiB = 32L * 1024L * 1024L;
        final KeyPair keyPair = KeyPairGenerator.getInstance("Ed25519").generateKeyPair();
        final PluginCatalogVerifier verifier = new PluginCatalogVerifier(
                Map.of("test-v1", new TrustedKey("test-v1", "test-pem", "test", keyPair.getPublic())), false);

        final String catalogJson = """
                {
                  "format": "turboism.plugin.catalog",
                  "schemaVersion": 2,
                  "catalogVersion": 7,
                  "publishedAt": "2026-09-01T00:00:00Z",
                  "plugins": [
                    %s,
                    %s,
                    %s
                  ]
                }
                """.formatted(
                catalogPluginJson(
                        "com.example.boundary",
                        "boundary-plugin",
                        List.of(
                                catalogReleaseJson(
                                        "1.0.0", CatalogArtifact.MEDIA_TYPE, "boundary-1.0.0.jar", sixteenMiB),
                                catalogReleaseJson(
                                        "2.0.0", CatalogArtifact.MEDIA_TYPE_ZIP, "boundary-2.0.0.zip", thirtyTwoMiB))),
                catalogPluginJson(
                        "com.example.mixed",
                        "mixed-plugin",
                        List.of(
                                catalogReleaseJson(
                                        "1.0.0", CatalogArtifact.MEDIA_TYPE_ZIP, "mixed-1.0.0.zip", twentyFourMiB),
                                catalogReleaseJson(
                                        "2.0.0",
                                        CatalogArtifact.MEDIA_TYPE_ZIP,
                                        "mixed-2.0.0.zip",
                                        thirtyTwoMiB + 1L))),
                catalogPluginJson(
                        "com.example.oversized-only",
                        "oversized-only",
                        List.of(catalogReleaseJson(
                                "1.0.0", CatalogArtifact.MEDIA_TYPE_ZIP, "too-large-1.0.0.zip", thirtyTwoMiB + 1L))));

        final byte[] catalogBytes = catalogJson.getBytes(StandardCharsets.UTF_8);
        final byte[] signatureBytes = signCatalogEnvelope(catalogBytes, keyPair, "test-v1");

        final PluginCatalog verified = verifier.verify(catalogBytes, signatureBytes);
        assertEquals(2, verified.plugins().size());

        final var boundary = verified.findPlugin("com.example.boundary").orElseThrow();
        assertEquals(2, boundary.releases().size());
        assertEquals(sixteenMiB, boundary.releases().get(0).artifact().size());
        assertEquals(thirtyTwoMiB, boundary.releases().get(1).artifact().size());

        final var mixed = verified.findPlugin("com.example.mixed").orElseThrow();
        assertEquals(1, mixed.releases().size());
        assertEquals("1.0.0", mixed.releases().get(0).version());
        assertEquals(twentyFourMiB, mixed.releases().get(0).artifact().size());

        assertTrue(verified.findPlugin("com.example.oversized-only").isEmpty());

        // Structural errors (size=0) must still fail closed.
        final String zeroSizeCatalog = """
                {
                  "format": "turboism.plugin.catalog",
                  "schemaVersion": 2,
                  "catalogVersion": 8,
                  "publishedAt": "2026-09-01T00:00:00Z",
                  "plugins": [
                    %s
                  ]
                }
                """.formatted(catalogPluginJson(
                "com.example.zero",
                "zero-plugin",
                List.of(catalogReleaseJson("1.0.0", CatalogArtifact.MEDIA_TYPE, "zero-1.0.0.jar", 0L))));
        final byte[] zeroBytes = zeroSizeCatalog.getBytes(StandardCharsets.UTF_8);
        final byte[] zeroSig = signCatalogEnvelope(zeroBytes, keyPair, "test-v1");
        final var schemaFailure =
                assertThrows(PluginCatalogVerificationException.class, () -> verifier.verify(zeroBytes, zeroSig));
        assertEquals("PLUGIN_CATALOG_SCHEMA_INVALID", schemaFailure.code());
    }

    private static String catalogPluginJson(final String id, final String slug, final List<String> releasesJson) {
        return """
                {
                  "id": "%s",
                  "slug": "%s",
                  "name": "Example %s",
                  "summary": "Example summary for %s",
                  "trust": "reviewed-third-party",
                  "author": "Example Author",
                  "license": "MIT",
                  "repository": "https://github.com/example/%s",
                  "support": "https://github.com/example/%s/issues",
                  "localizations": {},
                  "releases": [%s]
                }
                """.formatted(id, slug, slug, slug, slug, slug, String.join(",", releasesJson));
    }

    private static String catalogReleaseJson(
            final String version, final String mediaType, final String fileName, final long size) {
        final String sha = "a".repeat(64);
        final String descSha = "b".repeat(64);
        return """
                {
                  "version": "%s",
                  "channel": "stable",
                  "status": "active",
                  "publishedAt": "2026-09-01T00:00:00Z",
                  "category": "workflow",
                  "tags": ["workflow"],
                  "turboismApi": "[0.70.0,1.0.0)",
                  "requiresCubism": false,
                  "cubismVersions": [],
                  "platforms": ["windows-x64"],
                  "dependencies": [],
                  "permissions": [],
                  "releaseUrl": "https://github.com/example/plugin/releases/tag/v%s",
                  "artifact": {
                    "mediaType": "%s",
                    "fileName": "%s",
                    "url": "https://github.com/example/plugin/releases/download/v%s/%s",
                    "sha256": "%s",
                    "descriptorSha256": "%s",
                    "size": %d
                  }
                }
                """.formatted(version, version, mediaType, fileName, version, fileName, sha, descSha, size);
    }

    private static byte[] signCatalogEnvelope(final byte[] catalogBytes, final KeyPair keyPair, final String keyId)
            throws Exception {
        final String catalogSha =
                HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(catalogBytes));
        final Signature sig = Signature.getInstance("Ed25519");
        sig.initSign(keyPair.getPrivate());
        sig.update(catalogBytes);
        final String sigBase64 = Base64.getEncoder().encodeToString(sig.sign());
        final String envelope = """
                {
                  "format": "turboism.plugin.catalog.signature",
                  "schemaVersion": 2,
                  "algorithm": "Ed25519",
                  "keyId": "%s",
                  "catalogSha256": "%s",
                  "signature": "%s"
                }
                """.formatted(keyId, catalogSha, sigBase64);
        return envelope.getBytes(StandardCharsets.UTF_8);
    }

    private static CatalogArtifact artifact() throws IOException {
        return new CatalogArtifact(
                CatalogArtifact.MEDIA_TYPE, "test.jar", ARTIFACT.toString(), hash(), "0".repeat(64), BYTES.length);
    }

    private static CatalogArtifact zipArtifact() throws IOException {
        return new CatalogArtifact(
                CatalogArtifact.MEDIA_TYPE_ZIP,
                "test.zip",
                ZIP_ARTIFACT.toString(),
                hash(),
                "0".repeat(64),
                BYTES.length);
    }

    private static URI apiUri() throws IOException {
        return URI.create("https://api.turboism.dev/v1/plugins/artifacts/" + hash() + "/test.jar");
    }

    private static URI cdnUri() throws IOException {
        return URI.create("https://dl.turboism.dev/plugins/" + hash() + "/test.jar");
    }

    private static URI zipApiUri() throws IOException {
        return URI.create("https://api.turboism.dev/v1/plugins/artifacts/" + hash() + "/test.zip");
    }

    private static URI zipCdnUri() throws IOException {
        return URI.create("https://dl.turboism.dev/plugins/" + hash() + "/test.zip");
    }

    private static Response recordingResponse(final List<String> acceptHeaders) throws IOException {
        return recordingResponse(200, acceptHeaders);
    }

    private static Response recordingResponse(final int status, final List<String> acceptHeaders) throws IOException {
        return new Response() {
            @Override
            public int getResponseCode() {
                acceptHeaders.add(getRequestProperty("Accept"));
                return status;
            }
        };
    }

    private static Response recordingRedirect(final String location, final List<String> acceptHeaders)
            throws IOException {
        return new Response() {
            @Override
            public int getResponseCode() {
                acceptHeaders.add(getRequestProperty("Accept"));
                return 302;
            }

            @Override
            public String getHeaderField(String name) {
                return "Location".equals(name) ? location : null;
            }
        };
    }

    private static Response response(final int status) throws IOException {
        return new Response() {
            @Override
            public int getResponseCode() {
                return status;
            }
        };
    }

    private static Response redirect(final String location) throws IOException {
        return new Response() {
            @Override
            public int getResponseCode() {
                return 302;
            }

            @Override
            public String getHeaderField(String name) {
                return "Location".equals(name) ? location : null;
            }
        };
    }

    private static PluginCatalogClient client(HttpConnectionFactory factory) {
        return new PluginCatalogClient(
                PluginCatalogClient.CATALOG_URI,
                PluginCatalogClient.SIGNATURE_URI,
                Duration.ofSeconds(1),
                Duration.ofSeconds(5),
                factory);
    }

    private static String hash() throws IOException {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(BYTES));
        } catch (java.security.NoSuchAlgorithmException failure) {
            throw new IOException(failure);
        }
    }

    private static class Response extends HttpURLConnection {
        Response() throws IOException {
            super(ARTIFACT.toURL());
        }

        @Override
        public void connect() {}

        @Override
        public void disconnect() {}

        @Override
        public boolean usingProxy() {
            return false;
        }

        @Override
        public int getResponseCode() throws IOException {
            return 200;
        }

        @Override
        public long getContentLengthLong() {
            return BYTES.length;
        }

        @Override
        public InputStream getInputStream() {
            return new ByteArrayInputStream(BYTES);
        }
    }

    @Test
    void fetchCatalogReadmeFallsBackFromLocalizedVariantToEnglishAndFormats8DigitGeneration() throws Exception {
        final List<URI> requested = new ArrayList<>();
        final PluginCatalogClient client = client(uri -> {
            requested.add(uri);
            if (uri.getPath().endsWith("/README_zh.md")) {
                return statusResponse(uri, 404, "");
            }
            if (uri.getPath().endsWith("/README.md")) {
                return statusResponse(uri, 200, "# English Fallback\n\nDetails.");
            }
            return statusResponse(uri, 404, "");
        });

        final Optional<String> result =
                client.fetchCatalogReadme(69L, "dev.turboism.sample", "1.2.3", Locale.SIMPLIFIED_CHINESE);

        assertEquals(Optional.of("# English Fallback\n\nDetails."), result);
        assertEquals(2, requested.size());
        assertEquals(
                "/api/v2/generations/00000069/readmes/dev.turboism.sample/1.2.3/README_zh.md",
                requested.get(0).getPath());
        assertEquals(
                "/api/v2/generations/00000069/readmes/dev.turboism.sample/1.2.3/README.md",
                requested.get(1).getPath());
    }

    @Test
    void fetchCatalogReadmeReturnsLocalizedMarkdownWhenPresentAndHandlesMissingOrServerErrors() throws Exception {
        final PluginCatalogClient localizedClient = client(uri -> {
            if (uri.getPath().endsWith("/README_ja.md")) {
                return statusResponse(uri, 200, "# 日本語 README");
            }
            return statusResponse(uri, 404, "");
        });
        assertEquals(
                Optional.of("# 日本語 README"),
                localizedClient.fetchCatalogReadme(12L, "dev.turboism.sample", "1.0.0", Locale.JAPANESE));

        final PluginCatalogClient missingClient = client(uri -> statusResponse(uri, 404, ""));
        assertTrue(missingClient
                .fetchCatalogReadme(12L, "dev.turboism.sample", "1.0.0", Locale.KOREAN)
                .isEmpty());
        assertTrue(missingClient
                .fetchCatalogReadme(0L, "dev.turboism.sample", "1.0.0", Locale.ENGLISH)
                .isEmpty());

        final PluginCatalogClient errorClient = client(uri -> statusResponse(uri, 503, "Service Unavailable"));
        assertThrows(
                IOException.class,
                () -> errorClient.fetchCatalogReadme(12L, "dev.turboism.sample", "1.0.0", Locale.ENGLISH));
        assertThrows(
                IOException.class, () -> missingClient.fetchCatalogReadme(12L, "../escape", "1.0.0", Locale.ENGLISH));
    }

    @Test
    void fetchCatalogReadmeRejectsHtmlFallbackPagesAndContinuesToNextVariant() throws Exception {
        final PluginCatalogClient fallbackToEnglish = client(uri -> {
            if (uri.getPath().endsWith("/README_zh.md")) {
                return statusResponse(
                        uri,
                        200,
                        "<!DOCTYPE html><html><body><script>self.__next_f.push([])</script></body></html>",
                        "text/html; charset=utf-8");
            }
            if (uri.getPath().endsWith("/README.md")) {
                return statusResponse(uri, 200, "# Real Markdown", "text/markdown; charset=utf-8");
            }
            return statusResponse(uri, 404, "");
        });
        assertEquals(
                Optional.of("# Real Markdown"),
                fallbackToEnglish.fetchCatalogReadme(12L, "dev.turboism.sample", "1.2.7", Locale.SIMPLIFIED_CHINESE));

        final PluginCatalogClient allHtmlClient = client(uri ->
                statusResponse(uri, 200, "<!doctype html><html><body>Next.js 404 shell</body></html>", "text/html"));
        assertTrue(allHtmlClient
                .fetchCatalogReadme(12L, "dev.turboism.sample", "1.2.7", Locale.SIMPLIFIED_CHINESE)
                .isEmpty());
    }

    @Test
    void fetchCatalogChangelogFallsBackFromLocalizedVariantsToEnglishAndFormats8DigitGeneration() throws Exception {
        final List<URI> requested = new ArrayList<>();
        final PluginCatalogClient client = client(uri -> {
            requested.add(uri);
            if (uri.getPath().endsWith("/CHANGELOG_zh.md")) {
                return statusResponse(uri, 404, "");
            }
            if (uri.getPath().endsWith("/CHANGELOG.md")) {
                return statusResponse(uri, 200, "## 1.2.3\n\n- Fixed crash on load.");
            }
            return statusResponse(uri, 404, "");
        });

        final Optional<String> result =
                client.fetchCatalogChangelog(69L, "dev.turboism.sample", "1.2.3", Locale.SIMPLIFIED_CHINESE);

        assertEquals(Optional.of("## 1.2.3\n\n- Fixed crash on load."), result);
        assertEquals(2, requested.size());
        assertEquals(
                "/api/v2/generations/00000069/changelogs/dev.turboism.sample/1.2.3/CHANGELOG_zh.md",
                requested.get(0).getPath());
        assertEquals(
                "/api/v2/generations/00000069/changelogs/dev.turboism.sample/1.2.3/CHANGELOG.md",
                requested.get(1).getPath());

        final PluginCatalogClient jaKoClient = client(uri -> {
            if (uri.getPath().endsWith("/CHANGELOG_ja.md")) {
                return statusResponse(uri, 200, "## 1.0.0\n\n- 日本語の変更点");
            }
            if (uri.getPath().endsWith("/CHANGELOG_ko.md")) {
                return statusResponse(uri, 200, "## 1.0.0\n\n- 한국어 변경 로그");
            }
            return statusResponse(uri, 404, "");
        });
        assertEquals(
                Optional.of("## 1.0.0\n\n- 日本語の変更点"),
                jaKoClient.fetchCatalogChangelog(12L, "dev.turboism.sample", "1.0.0", Locale.JAPANESE));
        assertEquals(
                Optional.of("## 1.0.0\n\n- 한국어 변경 로그"),
                jaKoClient.fetchCatalogChangelog(12L, "dev.turboism.sample", "1.0.0", Locale.KOREAN));
    }

    @Test
    void fetchCatalogChangelogEnforcesSecurityBounds64KiBCapAndHtmlFallback() throws Exception {
        final PluginCatalogClient missingClient = client(uri -> statusResponse(uri, 404, ""));
        assertTrue(missingClient
                .fetchCatalogChangelog(12L, "dev.turboism.sample", "1.0.0", Locale.ENGLISH)
                .isEmpty());
        assertTrue(missingClient
                .fetchCatalogChangelog(0L, "dev.turboism.sample", "1.0.0", Locale.ENGLISH)
                .isEmpty());

        assertThrows(
                IOException.class,
                () -> missingClient.fetchCatalogChangelog(12L, "../escape", "1.0.0", Locale.ENGLISH));
        assertThrows(
                IOException.class,
                () -> missingClient.fetchCatalogChangelog(12L, "dev.turboism.sample", "1.0/bad", Locale.ENGLISH));

        assertThrows(
                IllegalArgumentException.class,
                () -> new PluginCatalogClient(
                        URI.create("http://plugin.turboism.dev/api/v2/catalog.json"),
                        PluginCatalogClient.SIGNATURE_URI,
                        Duration.ofSeconds(5),
                        uri -> statusResponse(uri, 200, "## Insecure")));

        final String oversized = "a".repeat(PluginCatalogClient.MAX_CHANGELOG_BYTES + 1);
        final PluginCatalogClient oversizedClient = client(uri -> statusResponse(uri, 200, oversized));
        assertThrows(
                IOException.class,
                () -> oversizedClient.fetchCatalogChangelog(12L, "dev.turboism.sample", "1.0.0", Locale.ENGLISH));

        final PluginCatalogClient htmlFallbackClient = client(uri -> {
            if (uri.getPath().endsWith("/CHANGELOG_zh.md")) {
                return statusResponse(uri, 200, "<!DOCTYPE html><html><body>404</body></html>", "text/html");
            }
            if (uri.getPath().endsWith("/CHANGELOG.md")) {
                return statusResponse(uri, 200, "## Valid Changelog", "text/markdown");
            }
            return statusResponse(uri, 404, "");
        });
        assertEquals(
                Optional.of("## Valid Changelog"),
                htmlFallbackClient.fetchCatalogChangelog(
                        12L, "dev.turboism.sample", "1.0.0", Locale.SIMPLIFIED_CHINESE));

        final PluginCatalogClient allHtmlClient = client(
                uri -> statusResponse(uri, 200, "<!doctype html><html><body>Next.js 404</body></html>", "text/html"));
        assertTrue(allHtmlClient
                .fetchCatalogChangelog(12L, "dev.turboism.sample", "1.0.0", Locale.ENGLISH)
                .isEmpty());
    }

    private static HttpURLConnection statusResponse(final URI uri, final int status, final String body)
            throws IOException {
        return statusResponse(uri, status, body, null);
    }

    private static HttpURLConnection statusResponse(
            final URI uri, final int status, final String body, final String contentType) throws IOException {
        final byte[] bytes = body.getBytes(java.nio.charset.StandardCharsets.UTF_8);
        return new HttpURLConnection(uri.toURL()) {
            @Override
            public void connect() {}

            @Override
            public void disconnect() {}

            @Override
            public boolean usingProxy() {
                return false;
            }

            @Override
            public int getResponseCode() {
                return status;
            }

            @Override
            public String getContentType() {
                return contentType;
            }

            @Override
            public InputStream getInputStream() {
                return new ByteArrayInputStream(bytes);
            }

            @Override
            public InputStream getErrorStream() {
                return new ByteArrayInputStream(bytes);
            }
        };
    }
}
