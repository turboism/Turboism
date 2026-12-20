package dev.turboism.update;

import static org.junit.jupiter.api.Assertions.*;

import com.fasterxml.jackson.databind.node.ObjectNode;
import com.sun.net.httpserver.HttpServer;
import dev.turboism.core.FrameworkBuildInfo;
import dev.turboism.core.runtime.DefaultWorkBudgetPolicy;
import dev.turboism.core.runtime.RuntimeScheduler;
import dev.turboism.core.runtime.work.PluginWorkExecutorRegistry;
import dev.turboism.sdk.runtime.RuntimeSettings;
import dev.turboism.sdk.runtime.RuntimeSettingsService;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.Signature;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

final class FrameworkInstallationReceiptLoaderTest {
    @TempDir
    Path temporary;

    @Test
    void injectedFileBoundaryClosesOnSuccessAndVerificationFailure() throws Exception {
        final Fixture f = new Fixture();
        final var closes = new java.util.concurrent.atomic.AtomicInteger();
        final FrameworkInstallationFiles.Factory factory = root -> {
            final var delegate = FrameworkInstallationFiles.system(root);
            return new FrameworkInstallationFiles() {
                @Override
                public String rootIdentity() throws IOException {
                    return delegate.rootIdentity();
                }

                @Override
                public byte[] document(Path path, int limit) throws IOException, InterruptedException {
                    return delegate.document(path, limit);
                }

                @Override
                public void verify(UpdateManifestEntry entry) throws IOException, InterruptedException {
                    delegate.verify(entry);
                }

                @Override
                public void close() {
                    closes.incrementAndGet();
                }
            };
        };
        final var loader = new FrameworkInstallationReceiptLoader(
                f.root, f.verifier, () -> f.info, () -> f.root.resolve("turboism-agent.jar"), factory);
        loader.load();
        assertEquals(1, closes.get());
        Files.writeString(f.root.resolve("turboism-agent.jar"), "changed");
        assertThrows(IOException.class, loader::load);
        assertEquals(2, closes.get());
    }

    @Test
    void historicalAuthenticationAndPrivateEvidenceDoNotAdmitOldBuildAsNewTarget() throws Exception {
        final Fixture f = new Fixture();
        final var evidence = f.loader().load();
        assertEquals(f.info, evidence.loaded());
        assertFalse(evidence.hashes().containsKey("plugins/acp.jar"));
        assertEquals("user", Files.readString(f.root.resolve("plugins/acp.jar")));
        assertEquals(49, f.verifier.authenticate(f.manifest, f.envelope).buildNumber());
        final var replay = new UpdateVerificationContext(
                "1.0.0",
                "stable",
                49,
                "b".repeat(40),
                "1.0.0",
                "windows-x64",
                InstalledBuild.from(f.info),
                evidence.hashes());
        assertEquals(
                "BUILD_NOT_NEWER",
                assertThrows(
                                UpdateManifestVerifier.UpdateManifestVerificationException.class,
                                () -> f.verifier.verify(f.manifest, f.envelope, replay, Instant.now()))
                        .errorCode());
        assertArrayEquals(f.manifest, Files.readAllBytes(f.documents.resolve("manifest.json")));
    }

    @ParameterizedTest
    @ValueSource(strings = {"source", "build", "channel", "version", "dirty", "local", "unknown", "artifact"})
    void rejectsMismatchWithLoadedIdentity(final String mode) throws Exception {
        final Fixture f = new Fixture();
        final var original = f.info;
        if (!mode.equals("artifact")) {
            f.info = new FrameworkBuildInfo(
                    mode.equals("version") ? "1.1.0" : original.version(),
                    mode.equals("channel") ? FrameworkBuildInfo.Channel.BETA : original.channel(),
                    mode.equals("unknown") ? OptionalLong.empty() : OptionalLong.of(mode.equals("build") ? 48 : 49),
                    mode.equals("source") ? "c".repeat(40) : original.sourceRevision(),
                    mode.equals("local") ? "local" : "ci",
                    mode.equals("dirty"));
        }
        final var loader = new FrameworkInstallationReceiptLoader(
                f.root,
                f.verifier,
                () -> f.info,
                () -> mode.equals("artifact") ? f.root.resolve("other.jar") : f.root.resolve("turboism-agent.jar"));
        assertThrows(IOException.class, loader::load);
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "missing-index",
                "missing-doc",
                "missing-file",
                "modified-file",
                "tampered-manifest",
                "bad-signature",
                "root",
                "path",
                "layout",
                "schema-overflow",
                "duplicate",
                "unknown-field",
                "oversized",
                "oversized-manifest",
                "oversized-envelope",
                "unreadable",
                "symlink-file",
                "hardlink-file",
                "symlink-index",
                "hardlink-index",
                "symlink-parent",
                "permissions-file",
                "permissions-index",
                "permissions-state"
            })
    void rejectsCorruptOrUnsafeReceiptWithoutWritingInstallation(final String mode) throws Exception {
        // Windows via NIO has neither a hard-link count nor POSIX mode bits. Those two checks are defence in depth
        // only: every file is still re-hashed against the signed receipt, so they are skipped there, and the
        // limitation is documented in FrameworkInstallationFiles.Local rather than silently claimed.
        final boolean posix = Files.getFileStore(temporary).supportsFileAttributeView("posix");
        org.junit.jupiter.api.Assumptions.assumeTrue(
                posix
                        || !java.util.List.of("hardlink-file", "hardlink-index", "permissions-file")
                                .contains(mode),
                "needs POSIX link count / permission bits; bytes are still verified by hash");
        final Fixture f = new Fixture();
        final Path agent = f.root.resolve("turboism-agent.jar");
        switch (mode) {
            case "missing-index" -> Files.delete(f.index);
            case "missing-doc" -> Files.delete(f.documents.resolve("manifest.json"));
            case "missing-file" -> Files.delete(agent);
            case "modified-file" -> Files.writeString(agent, "changed");
            case "tampered-manifest" -> Files.writeString(f.documents.resolve("manifest.json"), "{}");
            case "bad-signature" -> {
                final ObjectNode signature = (ObjectNode) UpdateFileSupport.JSON.readTree(f.envelope);
                signature.put("signature", Base64.getEncoder().encodeToString(new byte[64]));
                Files.write(
                        f.documents.resolve("manifest.json.sig"), UpdateFileSupport.JSON.writeValueAsBytes(signature));
            }
            case "root", "path", "layout", "schema-overflow", "unknown-field" -> {
                final ObjectNode index = (ObjectNode) UpdateFileSupport.JSON.readTree(Files.readAllBytes(f.index));
                switch (mode) {
                    case "root" -> index.put("rootIdentity", "0".repeat(64));
                    case "path" -> index.put("manifestSha256", "../../elsewhere");
                    case "layout" -> index.put("layout", "nsis");
                    case "schema-overflow" ->
                        index.put("schemaVersion", new java.math.BigInteger("18446744073709551617"));
                    default -> index.put("path", agent.toString());
                }
                Files.write(f.index, UpdateFileSupport.JSON.writeValueAsBytes(index));
            }
            case "duplicate" ->
                Files.writeString(
                        f.index,
                        Files.readString(f.index)
                                .replace("\"schemaVersion\":1", "\"schemaVersion\":1,\"schemaVersion\":1"));
            case "oversized" -> Files.write(f.index, new byte[4097]);
            case "oversized-manifest" ->
                Files.write(f.documents.resolve("manifest.json"), new byte[UpdateManifest.MAX_MANIFEST_BYTES + 1]);
            case "oversized-envelope" ->
                Files.write(
                        f.documents.resolve("manifest.json.sig"),
                        new byte[UpdateManifestVerifier.MAX_ENVELOPE_BYTES + 1]);
            case "unreadable" -> Support.denyRead(agent);
            case "symlink-file", "hardlink-file", "symlink-index", "hardlink-index" -> {
                final Path target = mode.endsWith("index") ? f.index : agent;
                final Path saved = target.resolveSibling("saved");
                Files.move(target, saved);
                if (mode.startsWith("symlink")) Files.createSymbolicLink(target, saved);
                else Files.createLink(target, saved);
            }
            case "symlink-parent" -> {
                final Path lib = f.root.resolve("graal/lib");
                final Path saved = f.root.resolve("graal/saved");
                Files.move(lib, saved);
                Files.createSymbolicLink(lib, saved);
            }
            case "permissions-file" -> Support.groupWritable(agent);
            case "permissions-index" -> Support.worldReadable(f.index);
            case "permissions-state" -> Support.worldReadable(f.index.getParent());
            default -> throw new AssertionError(mode);
        }
        if (mode.equals("bad-signature") || mode.equals("tampered-manifest")) {
            // The documents are authenticated by the signature, not by a digest the index repeats, so
            // edited manifest bytes are refused by the verifier itself.
            assertThrows(
                    UpdateManifestVerifier.UpdateManifestVerificationException.class,
                    () -> f.loader().load());
        } else {
            assertThrows(IOException.class, () -> f.loader().load());
        }
        assertEquals("user", Files.readString(f.root.resolve("plugins/acp.jar")));
    }

    @Test
    void copiedReceiptCannotBindADifferentDirectoryEvenAtSameVersion() throws Exception {
        final Fixture f = new Fixture();
        final Path moved = temporary.resolve("moved");
        Files.move(f.root, moved);
        assertThrows(
                IOException.class,
                () -> new FrameworkInstallationReceiptLoader(moved, f.verifier, () -> f.info).load());
    }

    /**
     * Released indexes still record the manifest digest and keep their documents in a digest-named
     * directory. An installed client must upgrade without moving a byte, so that layout keeps
     * authenticating exactly like the current fixed path.
     */
    @Test
    void legacyIndexWithRetiredManifestDigestAuthenticatesTheSameDocuments() throws Exception {
        final Fixture f = new Fixture();
        final String digest = FrameworkUpdateTaskStore.hash(f.manifest);
        final Path legacyDocuments = f.index.getParent().resolve("receipts").resolve(digest);
        Files.move(f.documents, legacyDocuments);
        final ObjectNode legacy = (ObjectNode) UpdateFileSupport.JSON.readTree(Files.readAllBytes(f.index));
        legacy.put("manifestSha256", digest);
        Files.write(f.index, UpdateFileSupport.JSON.writeValueAsBytes(legacy));
        Support.makePrivate(f.index);

        assertEquals(
                f.loader().load().hashes(),
                new FrameworkInstallationReceiptLoader(f.root, f.verifier, () -> f.info)
                        .load()
                        .hashes());

        // A retired digest that disagrees with the document directory must be refused, not followed.
        legacy.put("manifestSha256", "d".repeat(64));
        Files.write(f.index, UpdateFileSupport.JSON.writeValueAsBytes(legacy));
        Support.makePrivate(f.index);
        assertThrows(IOException.class, () -> f.loader().load());
    }

    @Test
    void rotationKeepsHistoricalKeyButRevocationOverridesBothOldAndNewAuthentication() throws Exception {
        final Fixture f = new Fixture();
        final var next = KeyPairGenerator.getInstance("Ed25519").generateKeyPair();
        final var rotated = new UpdateManifestVerifier(Map.of("fixture", f.keys.getPublic(), "next", next.getPublic()));
        assertNotNull(new FrameworkInstallationReceiptLoader(f.root, rotated, () -> f.info).load());
        final var unknown = new UpdateManifestVerifier(Map.of("next", next.getPublic()));
        assertEquals(
                "UNKNOWN_KEY",
                assertThrows(
                                UpdateManifestVerifier.UpdateManifestVerificationException.class,
                                () -> new FrameworkInstallationReceiptLoader(f.root, unknown, () -> f.info).load())
                        .errorCode());
        final var revoked = new UpdateManifestVerifier(
                Map.of("fixture", f.keys.getPublic(), "next", next.getPublic()), Set.of("fixture"));
        assertEquals(
                "REVOKED_KEY",
                assertThrows(
                                UpdateManifestVerifier.UpdateManifestVerificationException.class,
                                () -> new FrameworkInstallationReceiptLoader(f.root, revoked, () -> f.info).load())
                        .errorCode());
    }

    @Test
    void incompleteSignedLayoutAndPluginsCannotCreateInstallationEvidence() throws Exception {
        final Fixture f = new Fixture();
        f.publish(List.of(f.old.entries().get(0)));
        assertThrows(IOException.class, () -> f.loader().load());
        assertThrows(IllegalArgumentException.class, () -> Fixture.entry("plugins/acp.jar", new byte[0]));
    }

    @Test
    void defaultTrustConfigurationAndDevelopmentArtifactAreUnavailable() throws Exception {
        assertThrows(
                IOException.class,
                () -> FrameworkInstallationReceiptLoader.disabled().load());
        final Fixture f = new Fixture();
        assertThrows(IOException.class, () -> new FrameworkInstallationReceiptLoader(f.root, f.verifier).load());
        Thread.currentThread().interrupt();
        try {
            assertThrows(InterruptedException.class, () -> f.loader().load());
            assertTrue(Thread.currentThread().isInterrupted());
        } finally {
            Thread.interrupted();
        }
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "normal",
                "receipt-before-start",
                "receipt-before-commit",
                "candidate-before-start",
                "candidate-before-commit",
                "receipt-before-recover",
                "receipt-rebind-before-recover",
                "loaded-before-recover",
                "candidate-during-load",
                "safe-before-start",
                "checking-before-start",
                "failed-before-start",
                "legacy-before-start",
                "refreshed-before-start",
                "index-reformat-before-commit"
            })
    void realDiscoveryReceiptAndLoopbackStageRecoverRevalidateLiveAuthority(final String mode) throws Exception {
        final Fixture f = new Fixture();
        final var io = Executors.newSingleThreadExecutor();
        final var timer = Executors.newSingleThreadScheduledExecutor();
        final HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        final RuntimeScheduler scheduler = new RuntimeScheduler(
                new DefaultWorkBudgetPolicy(),
                new PluginWorkExecutorRegistry(1, 8, ignored -> {}, Clock.systemUTC()),
                ignored -> {});
        final var settings = new Settings();
        final var response =
                new java.util.concurrent.atomic.AtomicReference<CompletableFuture<UpdateTransport.Response>>();
        final UpdateTransport transport = etag -> response.get();
        final RuntimeUpdateService service = new RuntimeUpdateService(
                temporary.resolve("service"),
                scheduler,
                settings,
                transport,
                Clock.systemUTC(),
                InstalledBuild.from(f.info),
                Duration.ofDays(1),
                Duration.ofDays(1),
                ignored -> {});
        try {
            assertThrows(IOException.class, () -> service.incrementalRequest(f.loader()));
            final byte[] changed = "new-agent-and-libs".getBytes(java.nio.charset.StandardCharsets.UTF_8);
            final List<UpdateManifestEntry> entries = new ArrayList<>();
            for (final var oldEntry : f.old.entries()) {
                if (oldEntry.relativePath().startsWith("graal/lib/")) continue;
                entries.add(
                        oldEntry.relativePath().equals("turboism-agent.jar")
                                ? Fixture.entry(oldEntry.relativePath(), changed)
                                : oldEntry);
            }
            entries.add(Fixture.entry("graal/lib/sdk-2.0.0.jar", changed));
            final byte[] manifest = new UpdateManifest(
                            1, "fixture", "2.0.0", "stable", 50, "a".repeat(40), "1.0.0", "windows-x64", entries)
                    .toCanonicalBytes();
            final byte[] envelope = f.sign(manifest);
            final var closure = UpdateFileSupport.JSON.createArrayNode();
            final Map<String, Long> objects = new TreeMap<>();
            entries.forEach(e -> objects.put(e.sha256(), e.bytes()));
            objects.forEach(
                    (hash, bytes) -> closure.addObject().put("bytes", bytes).put("sha256", hash));
            final var descriptor = new UpdateIncrementalDiscovery(
                    "2.0.0",
                    "stable",
                    50,
                    "a".repeat(40),
                    new UpdateIncrementalDiscovery.Reference(manifest.length, FrameworkUpdateTaskStore.hash(manifest)),
                    new UpdateIncrementalDiscovery.Reference(envelope.length, FrameworkUpdateTaskStore.hash(envelope)),
                    FrameworkUpdateTaskStore.hash(UpdateFileSupport.JSON.writeValueAsBytes(closure)));
            final var candidate = new UpdateDiscovery.Candidate(
                    UpdateVersion.parseInstalled("2.0.0"),
                    "2.0.0",
                    OptionalLong.of(50),
                    Optional.empty(),
                    List.of(),
                    Optional.of("a".repeat(40)),
                    Optional.of(descriptor));
            final byte[] feed = UpdateFileSupport.JSON.writeValueAsBytes(
                    new UpdateDiscovery(1, "stable", UpdateDiscovery.Status.READY, Optional.of(candidate))
                            .toJson(UpdateFileSupport.JSON));
            response.set(CompletableFuture.completedFuture(new UpdateTransport.Response(200, feed, Optional.empty())));
            service.checkManual().toCompletableFuture().get(3, TimeUnit.SECONDS);
            if (mode.equals("candidate-during-load")) {
                final var changing = new FrameworkInstallationReceiptLoader(f.root, f.verifier, () -> {
                    service.close();
                    return f.info;
                });
                assertThrows(IOException.class, () -> service.incrementalRequest(changing));
                return;
            }
            final var request = service.incrementalRequest(f.loader());
            final Map<String, byte[]> resources = Map.of(
                    "/documents/" + FrameworkUpdateTaskStore.hash(manifest),
                    manifest,
                    "/documents/" + FrameworkUpdateTaskStore.hash(envelope),
                    envelope,
                    "/objects/" + FrameworkUpdateTaskStore.hash(changed) + "/payload",
                    changed);
            final var objectRequests = new java.util.concurrent.atomic.AtomicInteger();
            server.createContext("/", exchange -> {
                if (exchange.getRequestURI().getPath().startsWith("/objects/")) objectRequests.incrementAndGet();
                final byte[] body = resources.get(exchange.getRequestURI().getPath());
                exchange.sendResponseHeaders(body == null ? 404 : 200, body == null ? 0 : body.length);
                if (body != null) exchange.getResponseBody().write(body);
                exchange.close();
            });
            server.start();
            final Path cache = temporary.resolve("cache");
            final var faults = (FrameworkUpdateCache.Faults) point -> {
                if (point.equals("before-commit-claim")) {
                    if (mode.equals("receipt-before-commit"))
                        Files.writeString(f.root.resolve("turboism-agent.jar"), "changed");
                    if (mode.equals("candidate-before-commit")) service.close();
                    if (mode.equals("index-reformat-before-commit"))
                        Files.writeString(f.index, Files.readString(f.index) + "\n");
                }
            };
            final var downloader = new FrameworkUpdateDownloader(
                    cache,
                    FrameworkUpdateSource.loopbackForTest(
                            URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/")),
                    f.verifier,
                    io,
                    timer,
                    Duration.ofMinutes(1),
                    FrameworkUpdateCache.DEFAULT_QUOTA,
                    faults);
            if (mode.equals("receipt-before-start")) Files.delete(f.index);
            if (mode.equals("candidate-before-start")) service.close();
            if (mode.equals("safe-before-start")) settings.save(new RuntimeSettings(true, "INFO", false, false, false));
            if (Set.of("checking-before-start", "failed-before-start", "legacy-before-start", "refreshed-before-start")
                    .contains(mode)) {
                final CompletableFuture<UpdateTransport.Response> next = new CompletableFuture<>();
                response.set(next);
                final var check = service.checkManual();
                if (mode.equals("failed-before-start")) next.completeExceptionally(new IOException("offline"));
                else if (mode.equals("legacy-before-start")) {
                    final var legacy = new UpdateDiscovery.Candidate(
                            UpdateVersion.parseInstalled("2.0.0"),
                            "2.0.0",
                            OptionalLong.of(50),
                            Optional.empty(),
                            List.of());
                    final byte[] legacyFeed = UpdateFileSupport.JSON.writeValueAsBytes(
                            new UpdateDiscovery(1, "stable", UpdateDiscovery.Status.READY, Optional.of(legacy))
                                    .toJson(UpdateFileSupport.JSON));
                    next.complete(new UpdateTransport.Response(200, legacyFeed, Optional.empty()));
                } else if (mode.equals("refreshed-before-start"))
                    next.complete(new UpdateTransport.Response(200, feed, Optional.empty()));
                if (!mode.equals("checking-before-start"))
                    check.toCompletableFuture().get(3, TimeUnit.SECONDS);
            }
            if (mode.endsWith("before-start") && !mode.equals("refreshed-before-start")) {
                assertThrows(IOException.class, () -> service.incrementalRequest(f.loader()));
            }
            if (mode.contains("before-start") || mode.contains("before-commit")) {
                assertThrows(
                        java.util.concurrent.ExecutionException.class,
                        () -> request.stage(downloader, ignored -> {}).get(5, TimeUnit.SECONDS));
                if (Files.exists(cache)) {
                    try (var paths = Files.list(cache)) {
                        for (final Path path : paths.filter(p -> p.toString().endsWith(".json"))
                                .toList()) assertFalse(Files.readString(path).contains("\"STAGED\""));
                    }
                }
                return;
            }
            final var staged = request.stage(downloader, ignored -> {}).get(5, TimeUnit.SECONDS);
            assertEquals(1, objectRequests.get()); // all unchanged root files REUSE; new payload is shared.
            final String id = staged.staged().orElseThrow().id();
            if (mode.equals("receipt-rebind-before-recover")) {
                Files.writeString(f.index, Files.readString(f.index) + "\n");
                final var rebound = service.incrementalRequest(f.loader());
                assertThrows(IllegalArgumentException.class, () -> rebound.recover(id, downloader, ignored -> {}));
            } else if (mode.equals("loaded-before-recover")) {
                f.info = new FrameworkBuildInfo(
                        "1.0.0", FrameworkBuildInfo.Channel.STABLE, OptionalLong.of(49), "c".repeat(40), "ci", false);
                assertThrows(IOException.class, () -> service.incrementalRequest(f.loader()));
            } else if (mode.equals("receipt-before-recover")) {
                Files.writeString(f.index, "{}");
                assertThrows(
                        java.util.concurrent.ExecutionException.class,
                        () -> request.recover(id, downloader, ignored -> {}).get(5, TimeUnit.SECONDS));
            } else {
                final var fresh = service.incrementalRequest(f.loader());
                final var recovered =
                        fresh.recover(id, downloader, ignored -> {}).get(5, TimeUnit.SECONDS);
                assertEquals(id, recovered.staged().orElseThrow().id());
                assertEquals(1, objectRequests.get());
                assertEquals("old:turboism-agent.jar", Files.readString(f.root.resolve("turboism-agent.jar")));
            }
            assertEquals("user", Files.readString(f.root.resolve("plugins/acp.jar")));
        } finally {
            service.close();
            scheduler.shutdown();
            server.stop(0);
            io.shutdownNow();
            timer.shutdownNow();
        }
    }

    private record Upgrade(FrameworkUpdateReceipt.Prepared receipt, Path staged, FrameworkBuildInfo identity) {}

    private Upgrade upgrade(final Fixture f, final String version, final long build, final char revision)
            throws Exception {
        return upgrade(f, version, "stable", build, revision);
    }

    private Upgrade upgrade(
            final Fixture f, final String version, final String channel, final long build, final char revision)
            throws Exception {
        final Path stage = Files.createTempDirectory(temporary, "signed-upgrade-");
        final List<String> paths = new ArrayList<>(UpdateManifestEntry.FRAMEWORK_ROOT_FILES);
        paths.add("graal/lib/sdk-" + version + ".jar");
        final List<UpdateManifestEntry> entries = new ArrayList<>();
        for (final String path : paths) {
            final Path installed = f.root.resolve(path);
            final byte[] bytes = path.equals("turboism-agent.jar") || !Files.exists(installed)
                    ? ("signed:" + version + ":" + path).getBytes(java.nio.charset.StandardCharsets.UTF_8)
                    : Files.readAllBytes(installed);
            entries.add(Fixture.entry(path, bytes));
            if (!Files.exists(installed) || !java.util.Arrays.equals(bytes, Files.readAllBytes(installed))) {
                final Path target = stage.resolve(path);
                Files.createDirectories(target.getParent());
                Files.write(target, bytes);
            }
        }
        final String source = String.valueOf(revision).repeat(40);
        final var manifest =
                new UpdateManifest(1, "fixture", version, channel, build, source, "0.1.0", "windows-x64", entries);
        final byte[] bytes = manifest.toCanonicalBytes();
        final var receipt = FrameworkUpdateReceipt.prepare(f.root, bytes, f.sign(bytes), f.verifier);
        final FrameworkBuildInfo.Channel buildChannel =
                FrameworkBuildInfo.Channel.valueOf(channel.toUpperCase(java.util.Locale.ROOT));
        return new Upgrade(
                receipt,
                stage,
                new FrameworkBuildInfo(version, buildChannel, OptionalLong.of(build), source, "ci", false));
    }

    @Test
    void consecutiveAuthenticatedUpdatesAdvanceReceiptsAndRetireOnlyOwnedOldLibraries() throws Exception {
        final Fixture f = new Fixture();
        Files.writeString(f.root.resolve("config.json"), "user configuration");
        Files.writeString(f.root.resolve("graal/lib/user-addon.jar"), "third party");
        final var applier = new FrameworkUpdateApplier(f.root, temporary.resolve("apply-work"));
        String previous = "1.0.0";
        for (int i = 1; i <= 2; i++) {
            final String version = "1." + i + ".0";
            final var old = f.loader().load();
            final var target = upgrade(f, version, 49 + i, (char) ('b' + i));
            assertEquals(
                    FrameworkUpdateApplier.Outcome.AWAITING_HEALTH,
                    applier.applyAuthenticated(
                                    target.receipt(),
                                    old,
                                    target.staged(),
                                    ("{\"version\":\"" + version + "\"}")
                                            .getBytes(java.nio.charset.StandardCharsets.UTF_8))
                            .outcome());
            f.info = target.identity();
            final var installed = f.loader().load();
            assertEquals(version, installed.loaded().version());
            assertTrue(installed.hashes().containsKey("graal/lib/sdk-" + version + ".jar"));
            assertFalse(Files.exists(f.root.resolve("graal/lib/sdk-" + previous + ".jar")));
            if (i == 1) {
                assertFalse(Files.exists(f.root.resolve("graal/lib/graal-host-1.0.0-all.jar")));
                assertFalse(Files.exists(f.root.resolve("install-script-engine.ps1")));
                assertFalse(Files.exists(f.root.resolve("script-engine.json")));
            }
            assertTrue(applier.confirmHealthy(version, f.root.resolve("turboism-agent.jar")));
            assertEquals("user configuration", Files.readString(f.root.resolve("config.json")));
            assertEquals("user", Files.readString(f.root.resolve("plugins/acp.jar")));
            assertEquals("third party", Files.readString(f.root.resolve("graal/lib/user-addon.jar")));
            previous = version;
        }
    }

    @Test
    void receiptIndexFailureRestoresOldReceiptPayloadAndRetiredLibraries() throws Exception {
        final Fixture f = new Fixture();
        final byte[] index = Files.readAllBytes(f.index);
        final var old = f.loader().load();
        final var target = upgrade(f, "1.1.0", 50, 'c');
        final var applier = new FrameworkUpdateApplier(f.root, temporary.resolve("apply-work"), point -> {
            if (point.equals("after-receipt-index")) throw new IOException("injected index failure");
        });
        assertEquals(
                FrameworkUpdateApplier.Outcome.ROLLED_BACK,
                applier.applyAuthenticated(target.receipt(), old, target.staged(), new byte[] {'{', '}'})
                        .outcome());
        assertArrayEquals(index, Files.readAllBytes(f.index));
        assertEquals(old.hashes(), f.loader().load().hashes());
        assertTrue(Files.exists(f.root.resolve("graal/lib/sdk-1.0.0.jar")));
        assertFalse(Files.exists(f.root.resolve("graal/lib/sdk-1.1.0.jar")));
    }

    /**
     * A released installation keeps its signed documents in a digest-named directory. An update
     * that rolls back must restore that exact directory, not the current fixed path, or the
     * installation is left holding a receipt for an update it no longer contains.
     */
    @Test
    void rollbackRestoresTheLegacyDigestNamedReceiptDirectory() throws Exception {
        final Fixture f = new Fixture();
        final String digest = FrameworkUpdateTaskStore.hash(f.manifest);
        final Path legacyDocuments = f.index.getParent().resolve("receipts").resolve(digest);
        Files.move(f.documents, legacyDocuments);
        final ObjectNode legacyIndex = (ObjectNode) UpdateFileSupport.JSON.readTree(Files.readAllBytes(f.index));
        legacyIndex.put("manifestSha256", digest);
        Files.write(f.index, UpdateFileSupport.JSON.writeValueAsBytes(legacyIndex));
        Support.makePrivate(f.index);

        final byte[] index = Files.readAllBytes(f.index);
        final byte[] documents = Files.readAllBytes(legacyDocuments.resolve("manifest.json"));
        final var old = f.loader().load();
        final var target = upgrade(f, "1.1.0", 50, 'c');
        final var applier = new FrameworkUpdateApplier(f.root, temporary.resolve("apply-work"), point -> {
            if (point.equals("after-receipt-index")) throw new IOException("injected index failure");
        });
        assertEquals(
                FrameworkUpdateApplier.Outcome.ROLLED_BACK,
                applier.applyAuthenticated(target.receipt(), old, target.staged(), new byte[] {'{', '}'})
                        .outcome());
        assertArrayEquals(index, Files.readAllBytes(f.index));
        assertArrayEquals(documents, Files.readAllBytes(legacyDocuments.resolve("manifest.json")));
        assertEquals(old.hashes(), f.loader().load().hashes());
    }

    @Test
    void crashAfterReceiptAdvanceRestoresOldIdentityAndReceiptOnRecovery() throws Exception {
        final Fixture f = new Fixture();
        final byte[] index = Files.readAllBytes(f.index);
        final var old = f.loader().load();
        final var target = upgrade(f, "1.1.0", 50, 'c');
        final class Crash extends Error {}
        final Path work = temporary.resolve("apply-work");
        final var applier = new FrameworkUpdateApplier(f.root, work, point -> {
            if (point.equals("after-receipt-index")) throw new Crash();
        });
        assertThrows(
                Crash.class,
                () -> applier.applyAuthenticated(target.receipt(), old, target.staged(), new byte[] {'{', '}'}));
        assertEquals(
                FrameworkUpdateApplier.Outcome.RECOVERED,
                new FrameworkUpdateApplier(f.root, work).recover().outcome());
        assertArrayEquals(index, Files.readAllBytes(f.index));
        assertEquals(old.hashes(), f.loader().load().hashes());
    }

    @Test
    void appliedReceiptIndexAndRollbackBackupStayPrivateUnderWideInheritedAcl() throws Exception {
        org.junit.jupiter.api.Assumptions.assumeFalse(
                Files.getFileStore(temporary).supportsFileAttributeView("posix"),
                "POSIX enforces receipt privacy via owner-only mode bits");
        final Fixture f = new Fixture();
        final Path work = temporary.resolve("apply-work");
        Files.createDirectories(work);
        Support.wideInheritableAcl(work); // simulate a host whose %TEMP% propagates untrusted principals
        final var old = f.loader().load();
        final var target = upgrade(f, "1.1.0", 50, 'c');
        final var applier = new FrameworkUpdateApplier(f.root, work, point -> {
            if (point.equals("before-receipt-index")) Support.wideInheritableAcl(f.index.getParent());
        });
        assertEquals(
                FrameworkUpdateApplier.Outcome.AWAITING_HEALTH,
                applier.applyAuthenticated(
                                target.receipt(),
                                old,
                                target.staged(),
                                ("{\"version\":\"1.1.0\"}").getBytes(java.nio.charset.StandardCharsets.UTF_8))
                        .outcome());
        Support.makePrivate(f.index.getParent()); // judge only the index file, not the widened state directory
        assertTrue(Support.aclPrivate(f.index), "applied receipt index must not inherit the wide state ACL");
        assertTrue(
                Support.aclPrivate(work.resolve("backup/receipt-index.json")),
                "receipt index backup must be written private, not copied with the wide work ACL");
        f.info = target.identity();
        assertEquals("1.1.0", f.loader().load().loaded().version());
    }

    @Test
    void receiptIndexRestorePublishesPrivateStateInsteadOfWideCopiedBackup() throws Exception {
        org.junit.jupiter.api.Assumptions.assumeFalse(
                Files.getFileStore(temporary).supportsFileAttributeView("posix"),
                "POSIX enforces receipt privacy via owner-only mode bits");
        final Fixture f = new Fixture();
        final byte[] original = Files.readAllBytes(f.index);
        final Path work = temporary.resolve("apply-work");
        Files.createDirectories(work);
        Support.wideInheritableAcl(work); // a wide backup must never be copied onto the live index
        final var old = f.loader().load();
        final var target = upgrade(f, "1.1.0", 50, 'c');
        final var applier = new FrameworkUpdateApplier(f.root, work, point -> {
            if (point.equals("after-receipt-index")) throw new IOException("injected index failure");
        });
        assertEquals(
                FrameworkUpdateApplier.Outcome.ROLLED_BACK,
                applier.applyAuthenticated(target.receipt(), old, target.staged(), new byte[] {'{', '}'})
                        .outcome());
        assertTrue(Support.aclPrivate(f.index), "restored receipt index must be private, not a wide-ACL copy");
        assertArrayEquals(original, Files.readAllBytes(f.index));
        assertEquals(old.hashes(), f.loader().load().hashes());
    }

    @Test
    void modifiedOwnedFileAndUnownedNewTargetCannotBeOverwritten() throws Exception {
        for (final boolean modifiedOld : List.of(true, false)) {
            final Fixture f = new Fixture();
            final var old = f.loader().load();
            final var target = upgrade(f, "1.1.0", 50, 'c');
            final Path conflict = f.root.resolve(modifiedOld ? "graal/lib/sdk-1.0.0.jar" : "graal/lib/sdk-1.1.0.jar");
            Files.writeString(conflict, "user changes");
            final var applier = new FrameworkUpdateApplier(f.root, Files.createTempDirectory(temporary, "work-"));
            assertThrows(
                    IOException.class,
                    () -> applier.applyAuthenticated(target.receipt(), old, target.staged(), new byte[] {'{', '}'}));
            assertEquals("user changes", Files.readString(conflict));
            assertArrayEquals(f.manifest, Files.readAllBytes(f.documents.resolve("manifest.json")));
        }
    }

    private Path helperStage(final Fixture f, final Upgrade target) throws Exception {
        final Path directory = Files.createTempDirectory(temporary, "helper-stage-");
        Files.move(target.staged(), directory.resolve("files"));
        final byte[] bytes = target.receipt().manifest().toCanonicalBytes();
        Files.write(directory.resolve("manifest.json"), bytes);
        Files.write(directory.resolve("manifest.json.sig"), f.sign(bytes));
        return directory;
    }

    private int runInstalledHelper(final Fixture f, final Path stage) {
        return FrameworkUpdateHelper.runInstalled(
                new String[] {
                    "--root",
                    f.root.toString(),
                    "--stage",
                    stage.toString(),
                    "--work",
                    FrameworkUpdateHealth.workDirectory(f.root).toString()
                },
                System.out,
                System.err,
                Map.of("fixture", f.keys.getPublic()),
                ProcessHandle::of,
                java.time.Instant::now);
    }

    @Test
    void coldHelperUsesSignedOldIdentityNotMutableInstalledBuildAndAdvancesReceipt() throws Exception {
        final Fixture f = new Fixture();
        Files.writeString(f.root.resolve("installed-build.json"), "{\"version\":\"99.0.0\",\"buildNumber\":99999}");
        final var target = upgrade(f, "1.1.0", 50, 'c');
        final Path stage = helperStage(f, target);
        assertEquals(FrameworkUpdateHelper.EXIT_APPLIED, runInstalledHelper(f, stage));
        f.info = target.identity();
        assertEquals("1.1.0", f.loader().load().loaded().version());
        assertFalse(Files.exists(f.root.resolve("graal/lib/sdk-1.0.0.jar")));
        assertTrue(Files.exists(FrameworkUpdateHealth.workDirectory(f.root).resolve("backup/receipt-index.json")));
    }

    @Test
    void nextLaunchInstalledHelperAppliesPendingTaskWithoutPriorHelperProcess() throws Exception {
        final Fixture f = new Fixture();
        final var target = upgrade(f, "1.1.0", 50, 'c');
        final Path stage = helperStage(f, target);
        final Path work = FrameworkUpdateHealth.workDirectory(f.root);
        FrameworkUpdatePendingTask.write(work, f.root, stage, "1.1.0");
        assertTrue(FrameworkUpdatePendingTask.read(work).isPresent());

        final int status = FrameworkUpdateHelper.runInstalled(
                new String[] {
                    "--root", f.root.toString(),
                    "--work", work.toString(),
                    "--prepare-launch", Long.toString(ProcessHandle.current().pid())
                },
                System.out,
                System.err,
                Map.of("fixture", f.keys.getPublic()),
                ProcessHandle::of,
                java.time.Instant::now);
        assertEquals(FrameworkUpdateHelper.EXIT_APPLIED, status);
        assertFalse(FrameworkUpdatePendingTask.read(work).isPresent(), "pending task must be consumed");
        f.info = target.identity();
        assertEquals("1.1.0", f.loader().load().loaded().version());
        assertFalse(Files.exists(f.root.resolve("graal/lib/sdk-1.0.0.jar")));
        assertTrue(Files.exists(work.resolve("journal.json")));

        // Confirm health on successful startup
        final var applier = new FrameworkUpdateApplier(f.root, work);
        assertTrue(applier.confirmHealthy("1.1.0", f.root.resolve("turboism-agent.jar")));
        assertFalse(Files.exists(work.resolve("journal.json")));
    }

    /**
     * Real second JVM reading on-disk pending.json and applying authentic Ed25519 signed update with real installed
     * receipt. Note: this is independent child-process execution evidence, not physical machine power-loss / kernel
     * crash evidence.
     */
    @Test
    void realChildProcessNextLaunchAppliesVerifiedPendingTaskUsingInstalledAuthorityNonPowerLossEvidence()
            throws Exception {
        final Fixture f = new Fixture();
        final var target = upgrade(f, "1.1.0", 50, 'c');
        final Path stage = helperStage(f, target);
        final Path work = FrameworkUpdateHealth.workDirectory(f.root);
        FrameworkUpdatePendingTask.write(work, f.root, stage, "1.1.0");
        assertTrue(FrameworkUpdatePendingTask.read(work).isPresent());

        // Test-only entry point: pass the fixture public key file to the child process
        final Path keyFile = Files.createTempFile(temporary, "fixture-key-", ".b64");
        Files.writeString(
                keyFile, Base64.getEncoder().encodeToString(f.keys.getPublic().getEncoded()));

        final long launcherPid = ProcessHandle.current().pid();
        final Process child = new ProcessBuilder(
                        Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                        "-cp",
                        System.getProperty("java.class.path"),
                        "dev.turboism.update.TestKeyHelperMain",
                        keyFile.toString(),
                        "--installed",
                        "--root",
                        f.root.toString(),
                        "--work",
                        work.toString(),
                        "--prepare-launch",
                        Long.toString(launcherPid))
                .redirectErrorStream(true)
                .start();
        final String output =
                new String(child.getInputStream().readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
        assertTrue(child.waitFor(60, TimeUnit.SECONDS), "child helper process must terminate");
        assertEquals(0, child.exitValue(), output);

        assertFalse(
                FrameworkUpdatePendingTask.read(work).isPresent(), "pending task must be consumed by child process");
        f.info = target.identity();
        assertEquals("1.1.0", f.loader().load().loaded().version());
        assertFalse(Files.exists(f.root.resolve("graal/lib/sdk-1.0.0.jar")), "old versioned library must be retired");
        assertTrue(Files.exists(work.resolve("journal.json")));

        // Confirm health on successful startup
        final var applier = new FrameworkUpdateApplier(f.root, work);
        assertTrue(applier.confirmHealthy("1.1.0", f.root.resolve("turboism-agent.jar")));
        assertFalse(Files.exists(work.resolve("journal.json")));
    }

    @Test
    void coldHelperCannotApplyWithoutSignedOldOwnershipEvenWhenTargetSignatureIsValid() throws Exception {
        final Fixture f = new Fixture();
        final var target = upgrade(f, "1.1.0", 50, 'c');
        final Path stage = helperStage(f, target);
        Files.delete(f.index);
        assertEquals(FrameworkUpdateHelper.EXIT_FAILED, runInstalledHelper(f, stage));
        assertEquals("old:turboism-agent.jar", Files.readString(f.root.resolve("turboism-agent.jar")));
        assertTrue(Files.exists(f.root.resolve("graal/lib/sdk-1.0.0.jar")));
        assertFalse(Files.exists(f.root.resolve("graal/lib/sdk-1.1.0.jar")));
    }

    @Test
    void localBuildUpgradesToNewerSignedReleaseAndEstablishesSignedReceipt() throws Exception {
        final Fixture f = new Fixture();
        Files.delete(f.index);
        // Replace the dummy agent with a real local agent JAR carrying buildKind=local.
        try (var jar = new java.util.jar.JarOutputStream(Files.newOutputStream(f.root.resolve("turboism-agent.jar")))) {
            jar.putNextEntry(new java.util.jar.JarEntry("META-INF/turboism/framework-version.properties"));
            jar.write(("version=1.0.0\n"
                            + "Implementation-Version=1.0.0\n"
                            + "apiVersion=1.0.0\n"
                            + "channel=stable\n"
                            + "buildNumber=\n"
                            + "sourceRevision=" + "a".repeat(40) + "\n"
                            + "buildKind=local\n"
                            + "dirty=true\n")
                    .getBytes(java.nio.charset.StandardCharsets.UTF_8));
            jar.closeEntry();
        }
        final var localInfo = new FrameworkBuildInfo(
                "1.0.0", FrameworkBuildInfo.Channel.STABLE, OptionalLong.empty(), "a".repeat(40), "local", true);
        final var localLoader = new FrameworkInstallationReceiptLoader(
                f.root, f.verifier, () -> localInfo, () -> f.root.resolve("turboism-agent.jar"));
        final var evidence = localLoader.load();
        assertFalse(evidence.receipted());
        assertTrue(evidence.hashes().isEmpty());

        final var target = upgrade(f, "1.1.0", 50, 'c');
        final Path stage = helperStage(f, target);
        final var targetContext = new UpdateVerificationContext(
                "1.1.0",
                "stable",
                50L,
                "c".repeat(40),
                "1.0.0",
                "windows-x64",
                InstalledBuild.from(localInfo),
                evidence.hashes(),
                evidence.binding(),
                () -> {},
                true,
                false);
        final TrustedUpdateManifest trusted = f.verifier.verify(
                Files.readAllBytes(stage.resolve("manifest.json")),
                Files.readAllBytes(stage.resolve("manifest.json.sig")),
                targetContext,
                Instant.now());
        final var plan = FrameworkDeltaPlanner.plan(f.root, trusted);
        assertTrue(plan.decisions().stream().allMatch(d -> d.action() == FrameworkDeltaPlanner.Action.DOWNLOAD));

        assertEquals(FrameworkUpdateHelper.EXIT_APPLIED, runInstalledHelper(f, stage));
        assertTrue(Files.exists(f.index), "Upgrading from local must establish a signed receipt index");
        assertTrue(Files.exists(f.root.resolve("graal/lib/sdk-1.1.0.jar")));
        f.info = target.identity();
        assertEquals("1.1.0", f.loader().load().loaded().version());
    }

    @Test
    void firstFullInstallCanInitializeReceiptOnlyFromMatchingSignedPayload() throws Exception {
        final Fixture f = new Fixture();
        final byte[] original = Files.readAllBytes(f.index);
        Files.delete(f.index);
        FrameworkUpdateReceipt.initialize(f.root, f.manifest, f.envelope, f.verifier);
        assertArrayEquals(original, Files.readAllBytes(f.index));
        assertEquals(f.old.entries().size(), f.loader().load().hashes().size());
        FrameworkUpdateReceipt.initialize(f.root, f.manifest, f.envelope, f.verifier);
        assertArrayEquals(original, Files.readAllBytes(f.index));
    }

    @Test
    void initializerCannotAdoptModifiedPayloadOrReplaceAnotherReceipt() throws Exception {
        final Fixture f = new Fixture();
        final byte[] index = Files.readAllBytes(f.index);
        final var other = new UpdateManifest(
                1, "fixture", "1.0.0", "stable", 50, "c".repeat(40), "0.1.0", "windows-x64", f.old.entries());
        final byte[] document = other.toCanonicalBytes();
        assertThrows(
                IOException.class,
                () -> FrameworkUpdateReceipt.initialize(f.root, document, f.sign(document), f.verifier));
        assertArrayEquals(index, Files.readAllBytes(f.index));
        Files.delete(f.index);
        Files.writeString(f.root.resolve("turboism-agent.jar"), "user bytes");
        assertThrows(
                IOException.class, () -> FrameworkUpdateReceipt.initialize(f.root, f.manifest, f.envelope, f.verifier));
        assertFalse(Files.exists(f.index));
        assertEquals("user bytes", Files.readString(f.root.resolve("turboism-agent.jar")));
    }

    @Test
    void helperReceiptInitializationDoesNotClaimPayloadWasInstalled() throws Exception {
        final Fixture f = new Fixture();
        Files.delete(f.index);
        final Path stage = Files.createTempDirectory(temporary, "bootstrap-documents-");
        Files.write(stage.resolve("manifest.json"), f.manifest);
        Files.write(stage.resolve("manifest.json.sig"), f.envelope);
        final int status = FrameworkUpdateHelper.runInstalled(
                new String[] {
                    "--initialize-receipt",
                    "--root",
                    f.root.toString(),
                    "--stage",
                    stage.toString(),
                    "--work",
                    FrameworkUpdateHealth.workDirectory(f.root).toString()
                },
                System.out,
                System.err,
                Map.of("fixture", f.keys.getPublic()),
                ProcessHandle::of,
                java.time.Instant::now);
        assertEquals(FrameworkUpdateHelper.EXIT_NOTHING, status);
        assertEquals("1.0.0", f.loader().load().loaded().version());
        assertFalse(Files.exists(f.root.resolve("installed-build.json")));
    }

    @Test
    void helperReceiptRefreshReplacesPriorReceiptOnlyWhenNewDiskPayloadMatches() throws Exception {
        final Fixture f = new Fixture();
        final var target = upgrade(f, "1.1.0", 50, 'c');
        final Path stage = Files.createTempDirectory(temporary, "refresh-documents-");
        Files.write(stage.resolve("manifest.json"), target.receipt().document());
        Files.write(stage.resolve("manifest.json.sig"), target.receipt().envelope());
        final String[] args = {
            "--refresh-receipt",
            "--root",
            f.root.toString(),
            "--stage",
            stage.toString(),
            "--work",
            FrameworkUpdateHealth.workDirectory(f.root).toString()
        };

        // Refuses refresh while disk payload still belongs to 1.0.0; leaves 1.0.0 receipt intact.
        assertEquals(
                FrameworkUpdateHelper.EXIT_FAILED,
                FrameworkUpdateHelper.runInstalled(
                        args,
                        System.out,
                        System.err,
                        Map.of("fixture", f.keys.getPublic()),
                        ProcessHandle::of,
                        java.time.Instant::now));
        assertEquals("1.0.0", f.loader().load().loaded().version());

        // After the full installer lays 1.1.0 files on disk, --refresh-receipt updates the receipt.
        for (final UpdateManifestEntry entry : target.receipt().manifest().entries()) {
            final Path source = target.staged().resolve(entry.relativePath());
            if (Files.exists(source)) {
                final Path path = f.root.resolve(entry.relativePath());
                Files.createDirectories(path.getParent());
                Files.copy(source, path, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            }
        }
        assertEquals(
                FrameworkUpdateHelper.EXIT_NOTHING,
                FrameworkUpdateHelper.runInstalled(
                        args,
                        System.out,
                        System.err,
                        Map.of("fixture", f.keys.getPublic()),
                        ProcessHandle::of,
                        java.time.Instant::now));
        f.info = target.identity();
        assertEquals("1.1.0", f.loader().load().loaded().version());
    }

    @Test
    void productionHelperRefusesAnotherLiveProcessReferencingTheSameAgent() throws Exception {
        final Fixture f = new Fixture();
        final var target = upgrade(f, "1.1.0", 50, 'c');
        final Path stage = helperStage(f, target);
        final Process live = new ProcessBuilder(
                        Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                        "-cp",
                        f.root.resolve("turboism-agent.jar")
                                + java.io.File.pathSeparator
                                + System.getProperty("java.class.path"),
                        FrameworkUpdateHelperTest.Sleep.class.getName())
                .redirectErrorStream(true)
                .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                .start();
        try {
            assertTrue(live.isAlive());
            assertEquals(FrameworkUpdateHelper.EXIT_BUSY, runInstalledHelper(f, stage));
            assertEquals("old:turboism-agent.jar", Files.readString(f.root.resolve("turboism-agent.jar")));
            assertEquals("1.0.0", f.loader().load().loaded().version());
        } finally {
            live.destroyForcibly();
            assertTrue(live.waitFor(10, TimeUnit.SECONDS));
        }
    }

    @Test
    void installedHelperRequiresChannelOptInAndAppliesForwardCrossChannelUpdate() throws Exception {
        final Fixture f = new Fixture();
        final var betaTarget = upgrade(f, "1.1.0-beta.1", "beta", 50, 'c');
        final Path betaStage = helperStage(f, betaTarget);

        // Without channel preference, stable installation rejects beta update.
        assertEquals(FrameworkUpdateHelper.EXIT_REJECTED, runInstalledHelper(f, betaStage));
        assertEquals("1.0.0", f.loader().load().loaded().version());

        // Persisting beta update channel admits forward cross-channel apply and advances receipt.
        assertTrue(new UpdatePreferencesStore(f.root)
                .save(new dev.turboism.internal.core.CoreUpdateService.Preferences(true, "beta"))
                .saved());
        assertEquals(FrameworkUpdateHelper.EXIT_APPLIED, runInstalledHelper(f, betaStage));
        f.info = betaTarget.identity();
        assertEquals(FrameworkBuildInfo.Channel.BETA, f.loader().load().loaded().channel());
        assertFalse(Files.exists(f.root.resolve("graal/lib/sdk-1.0.0.jar")));

        // Switching back to stable admits graduation at higher build, while older builds remain rejected.
        assertTrue(new UpdatePreferencesStore(f.root)
                .save(new dev.turboism.internal.core.CoreUpdateService.Preferences(true, "stable"))
                .saved());
        final var stableTarget = upgrade(f, "1.1.0", "stable", 51, 'd');
        final Path stableStage = helperStage(f, stableTarget);
        assertEquals(FrameworkUpdateHelper.EXIT_APPLIED, runInstalledHelper(f, stableStage));
        f.info = stableTarget.identity();
        assertEquals(
                FrameworkBuildInfo.Channel.STABLE, f.loader().load().loaded().channel());
    }

    private static final class Settings implements RuntimeSettingsService {
        @Override
        public DockCleanupResult cleanEmptyDocks() {
            return new DockCleanupResult("unused");
        }

        private RuntimeSettings value = new RuntimeSettings(false, "INFO", false, false, false);

        @Override
        public RuntimeSettings read() {
            return value;
        }

        @Override
        public RuntimeSettings save(final RuntimeSettings next) {
            value = next;
            return value;
        }
    }

    private final class Fixture {
        final Path root;
        final KeyPair keys = KeyPairGenerator.getInstance("Ed25519").generateKeyPair();
        final UpdateManifestVerifier verifier = new UpdateManifestVerifier(Map.of("fixture", keys.getPublic()));
        FrameworkBuildInfo info = new FrameworkBuildInfo(
                "1.0.0", FrameworkBuildInfo.Channel.STABLE, OptionalLong.of(49), "b".repeat(40), "ci", false);
        UpdateManifest old;
        byte[] manifest;
        byte[] envelope;
        Path documents;
        final Path index;

        Fixture() throws Exception {
            root = Files.createTempDirectory(temporary, "installation-");
            final List<UpdateManifestEntry> entries = new ArrayList<>();
            final List<String> paths = new ArrayList<>(UpdateManifestEntry.FRAMEWORK_ROOT_FILES);
            paths.add("graal/lib/sdk-1.0.0.jar");
            paths.add("graal/lib/graal-host-1.0.0-all.jar");
            paths.add("install-script-engine.ps1");
            paths.add("script-engine.json");
            for (final String path : paths) {
                final byte[] bytes = ("old:" + path).getBytes(java.nio.charset.StandardCharsets.UTF_8);
                final Path file = root.resolve(path);
                Files.createDirectories(file.getParent());
                Files.write(file, bytes);
                entries.add(entry(path, bytes));
            }
            Files.createDirectory(root.resolve("plugins"));
            Files.writeString(root.resolve("plugins/acp.jar"), "user");
            index = root.resolve(FrameworkInstallationReceiptLoader.STATE).resolve("installed-receipt.json");
            publish(entries);
        }

        void publish(final List<UpdateManifestEntry> entries) throws Exception {
            old = new UpdateManifest(
                    1, "fixture", "1.0.0", "stable", 49, "b".repeat(40), "1.0.0", "windows-x64", entries);
            manifest = old.toCanonicalBytes();
            envelope = sign(manifest);
            documents = index.getParent().resolve(FrameworkInstallationReceiptLoader.CURRENT_RECEIPT);
            Files.createDirectories(documents);
            for (Path p = documents; !p.equals(root); p = p.getParent()) Support.makePrivate(p);
            writePrivate(documents.resolve("manifest.json"), manifest);
            writePrivate(documents.resolve("manifest.json.sig"), envelope);
            final var record = UpdateFileSupport.JSON
                    .createObjectNode()
                    .put("format", FrameworkInstallationReceiptLoader.FORMAT)
                    .put("schemaVersion", 1)
                    .put("layout", FrameworkInstallationReceiptLoader.LAYOUT)
                    .put("rootIdentity", FrameworkInstallationFiles.system(root).rootIdentity());
            writePrivate(index, UpdateFileSupport.JSON.writeValueAsBytes(record));
        }

        byte[] sign(final byte[] bytes) throws Exception {
            final Signature signer = Signature.getInstance("Ed25519");
            signer.initSign(keys.getPrivate());
            signer.update(bytes);
            return UpdateFileSupport.JSON.writeValueAsBytes(UpdateFileSupport.JSON
                    .createObjectNode()
                    .put("format", UpdateManifestVerifier.SIGNATURE_FORMAT)
                    .put("schemaVersion", 1)
                    .put("algorithm", "Ed25519")
                    .put("keyId", "fixture")
                    .put("manifestSha256", FrameworkUpdateTaskStore.hash(bytes))
                    .put("signature", Base64.getEncoder().encodeToString(signer.sign())));
        }

        FrameworkInstallationReceiptLoader loader() {
            return new FrameworkInstallationReceiptLoader(root, verifier, () -> info);
        }

        static UpdateManifestEntry entry(final String path, final byte[] bytes) {
            final String hash = FrameworkUpdateTaskStore.hash(bytes);
            return new UpdateManifestEntry(path, bytes.length, hash);
        }

        private void writePrivate(final Path path, final byte[] bytes) throws IOException {
            Files.write(path, bytes);
            Support.makePrivate(path);
        }
    }

    /** Platform-neutral permission helpers: POSIX mode bits where available, otherwise ACLs. */
    private static final class Support {
        static boolean posix(final Path path) throws IOException {
            return Files.getFileStore(path).supportsFileAttributeView("posix");
        }

        static void makePrivate(final Path path) throws IOException {
            if (posix(path)) {
                final boolean directory = Files.isDirectory(path);
                Files.setPosixFilePermissions(
                        path, PosixFilePermissions.fromString(directory ? "rwx------" : "rw-------"));
                return;
            }
            final var view = Files.getFileAttributeView(path, java.nio.file.attribute.AclFileAttributeView.class);
            final var owner = Files.getOwner(path);
            view.setAcl(java.util.List.of(
                    allow(owner, java.util.EnumSet.allOf(java.nio.file.attribute.AclEntryPermission.class))));
        }

        static void worldReadable(final Path path) throws IOException {
            if (posix(path)) {
                final boolean directory = Files.isDirectory(path);
                Files.setPosixFilePermissions(
                        path, PosixFilePermissions.fromString(directory ? "rwxr-xr-x" : "rw-r--r--"));
                return;
            }
            addEveryone(path, java.nio.file.attribute.AclEntryPermission.READ_DATA);
        }

        static void groupWritable(final Path path) throws IOException {
            if (posix(path)) {
                Files.setPosixFilePermissions(path, PosixFilePermissions.fromString("rw-rw-r--"));
                return;
            }
            addEveryone(path, java.nio.file.attribute.AclEntryPermission.WRITE_DATA);
        }

        static void denyRead(final Path path) throws IOException {
            if (posix(path)) {
                Files.setPosixFilePermissions(path, PosixFilePermissions.fromString("-w-------"));
                return;
            }
            final var view = Files.getFileAttributeView(path, java.nio.file.attribute.AclFileAttributeView.class);
            final var acl = new java.util.ArrayList<>(view.getAcl());
            acl.add(
                    0,
                    java.nio.file.attribute.AclEntry.newBuilder()
                            .setType(java.nio.file.attribute.AclEntryType.DENY)
                            .setPrincipal(Files.getOwner(path))
                            .setPermissions(java.nio.file.attribute.AclEntryPermission.READ_DATA)
                            .build());
            view.setAcl(acl);
        }

        /** Adds an untrusted, inheritable ALLOW ACE so newly created children inherit a non-private DACL,
         * deterministically reproducing a host whose %TEMP% propagates extra principals to new files. */
        static void wideInheritableAcl(final Path directory) throws IOException {
            if (posix(directory)) return;
            final var view = Files.getFileAttributeView(directory, java.nio.file.attribute.AclFileAttributeView.class);
            final var everyone =
                    directory.getFileSystem().getUserPrincipalLookupService().lookupPrincipalByName("Everyone");
            final var acl = new java.util.ArrayList<>(view.getAcl());
            acl.add(java.nio.file.attribute.AclEntry.newBuilder()
                    .setType(java.nio.file.attribute.AclEntryType.ALLOW)
                    .setPrincipal(everyone)
                    .setPermissions(java.util.EnumSet.allOf(java.nio.file.attribute.AclEntryPermission.class))
                    .setFlags(java.util.EnumSet.of(
                            java.nio.file.attribute.AclEntryFlag.FILE_INHERIT,
                            java.nio.file.attribute.AclEntryFlag.DIRECTORY_INHERIT))
                    .build());
            view.setAcl(acl);
        }

        /**
         * Returns true when the path is private on this platform under POSIX owner-only bits or
         * the production trusted-principal ACL rule.
         */
        static boolean aclPrivate(final Path path) throws IOException {
            if (posix(path)) {
                return Files.getPosixFilePermissions(path, java.nio.file.LinkOption.NOFOLLOW_LINKS)
                        .equals(PosixFilePermissions.fromString(Files.isDirectory(path) ? "rwx------" : "rw-------"));
            }
            final var view = Files.getFileAttributeView(
                    path, java.nio.file.attribute.AclFileAttributeView.class, java.nio.file.LinkOption.NOFOLLOW_LINKS);
            final var owner = Files.getOwner(path, java.nio.file.LinkOption.NOFOLLOW_LINKS);
            final var activeUser =
                    dev.turboism.core.io.PrivateAclSupport.currentUserIfOwnerIsAdministrators(path, owner);
            for (final var entry : view.getAcl()) {
                if (entry.type() == java.nio.file.attribute.AclEntryType.ALLOW
                        && !dev.turboism.core.io.PrivateAclSupport.isTrustedPrivatePrincipal(
                                entry.principal(), owner, activeUser)) {
                    return false;
                }
            }
            return true;
        }

        private static void addEveryone(final Path path, final java.nio.file.attribute.AclEntryPermission permission)
                throws IOException {
            final var view = Files.getFileAttributeView(path, java.nio.file.attribute.AclFileAttributeView.class);
            final var everyone =
                    path.getFileSystem().getUserPrincipalLookupService().lookupPrincipalByName("Everyone");
            final var acl = new java.util.ArrayList<>(view.getAcl());
            acl.add(allow(everyone, java.util.EnumSet.of(permission)));
            view.setAcl(acl);
        }

        private static java.nio.file.attribute.AclEntry allow(
                final java.nio.file.attribute.UserPrincipal principal,
                final java.util.Set<java.nio.file.attribute.AclEntryPermission> permissions) {
            return java.nio.file.attribute.AclEntry.newBuilder()
                    .setType(java.nio.file.attribute.AclEntryType.ALLOW)
                    .setPrincipal(principal)
                    .setPermissions(permissions)
                    .build();
        }
    }
}
