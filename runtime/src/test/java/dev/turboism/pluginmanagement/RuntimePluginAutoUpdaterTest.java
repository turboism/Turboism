package dev.turboism.pluginmanagement;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.host.HostSession;
import dev.turboism.config.RuntimeConfigRepository;
import dev.turboism.core.FrameworkBuildInfo;
import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.runtime.DefaultWorkBudgetPolicy;
import dev.turboism.core.runtime.RuntimeScheduler;
import dev.turboism.core.runtime.work.PluginWorkExecutorRegistry;
import dev.turboism.core.version.PluginVersion;
import dev.turboism.internal.core.CorePluginManagement;
import dev.turboism.kernel.KernelLog;
import dev.turboism.kernel.LocalPluginRuntime;
import dev.turboism.pluginmanagement.PluginCatalogClient.CatalogFetchResult;
import dev.turboism.pluginmanagement.PluginCatalogVerifier.PluginCatalogVerificationException;
import dev.turboism.pluginmanagement.PluginCatalogVerifier.TrustedKey;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.runtime.RuntimeSettings;
import dev.turboism.sdk.runtime.RuntimeSettingsService;
import dev.turboism.test.Stubs;
import dev.turboism.testkit.RuntimeTestKit;
import dev.turboism.update.UpdatePreferencesStore;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.net.HttpURLConnection;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.PrivateKey;
import java.security.Signature;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;
import java.util.jar.JarEntry;
import java.util.jar.JarInputStream;
import java.util.jar.JarOutputStream;
import java.util.zip.ZipEntry;
import javax.tools.JavaCompiler;
import javax.tools.ToolProvider;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

final class RuntimePluginAutoUpdaterTest {
    private static final Instant NOW = Instant.parse("2026-10-01T00:00:00Z");
    private static final String TEST_KEY_ID = "test-official-v1";

    @TempDir
    Path home;

    @Test
    void closeClearsEventBrokerAndInternalOwnerAndShutsDownExecutors() throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler(Clock.fixed(NOW, ZoneOffset.UTC), 1, 2);
        final RuntimePluginAutoUpdater updater = new RuntimePluginAutoUpdater(
                home,
                scheduler,
                settings(false),
                stubClient(new byte[0], new byte[0], Map.of()),
                new PluginCatalogVerifier(),
                Clock.fixed(NOW, ZoneOffset.UTC),
                FrameworkBuildInfo.Channel.STABLE,
                Optional::empty,
                PluginAutoUpdatePlanner.DEFAULT_TURBOISM_API_VERSION,
                Duration.ofMinutes(5),
                Duration.ofHours(6),
                ignored -> {});
        try {
            final RuntimeEventBroker broker = RuntimeEventBroker.synchronousOnly();
            updater.attachEventBroker(broker);
            updater.subscribePluginUpdates(ignored -> {});
            updater.startPluginAutoUpdater();

            final Object scheduleSupport = fieldValue(updater, "scheduleSupport");
            final Object broadcaster = fieldValue(scheduleSupport, "broadcaster");
            final Object periodicScheduler = fieldValue(scheduleSupport, "periodicScheduler");

            assertNotNull(fieldValue(broadcaster, "eventBroker"));
            assertNotNull(fieldValue(broadcaster, "internalOwner"));
            assertNotNull(fieldValue(periodicScheduler, "activeTimer"));
            assertFalse(((List<?>) fieldValue(broadcaster, "listenerBindings")).isEmpty());

            updater.close();

            assertNull(fieldValue(broadcaster, "eventBroker"), "eventBroker must be nulled out on close");
            assertNull(fieldValue(broadcaster, "internalOwner"), "internalOwner must be nulled out on close");
            assertNull(fieldValue(periodicScheduler, "activeTimer"), "activeTimer must be cleared on close");
            assertTrue(((List<?>) fieldValue(broadcaster, "listenerBindings")).isEmpty());
            assertTrue(((ExecutorService) fieldValue(updater, "executor")).isShutdown());
            assertTrue(((ExecutorService) fieldValue(updater, "downloadExecutor")).isShutdown());

            // Repeated close is idempotent.
            updater.close();
            assertNull(fieldValue(broadcaster, "eventBroker"));
            assertNull(fieldValue(broadcaster, "internalOwner"));
        } finally {
            updater.close();
            scheduler.shutdown();
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    void closeStillShutsDownExecutorsWhenRegistrationCloseThrows() throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler(Clock.fixed(NOW, ZoneOffset.UTC), 1, 2);
        final RuntimePluginAutoUpdater updater = new RuntimePluginAutoUpdater(
                home,
                scheduler,
                settings(false),
                stubClient(new byte[0], new byte[0], Map.of()),
                new PluginCatalogVerifier(),
                Clock.fixed(NOW, ZoneOffset.UTC),
                FrameworkBuildInfo.Channel.STABLE,
                Optional::empty,
                PluginAutoUpdatePlanner.DEFAULT_TURBOISM_API_VERSION,
                Duration.ofMinutes(5),
                Duration.ofHours(6),
                ignored -> {});
        try {
            final Object scheduleSupport = fieldValue(updater, "scheduleSupport");
            final Object broadcaster = fieldValue(scheduleSupport, "broadcaster");
            final Class<?> bindingType =
                    Class.forName("dev.turboism.delivery.schedule.SnapshotEventBroadcaster$ListenerBinding");
            final Constructor<?> ctor = bindingType.getDeclaredConstructor(Consumer.class, Registration.class);
            ctor.setAccessible(true);
            final Consumer<RuntimePluginAutoUpdater.Snapshot> listener = ignored -> {};
            final Registration failingRegistration = () -> {
                throw new IllegalStateException("injected registration close failure");
            };
            ((List<Object>) fieldValue(broadcaster, "listenerBindings"))
                    .add(ctor.newInstance(listener, failingRegistration));

            assertThrows(IllegalStateException.class, updater::close);

            assertNull(fieldValue(broadcaster, "eventBroker"));
            assertNull(fieldValue(broadcaster, "internalOwner"));
            assertTrue(
                    ((ExecutorService) fieldValue(updater, "executor")).isShutdown(),
                    "executor must shut down even when registration.close() throws");
            assertTrue(
                    ((ExecutorService) fieldValue(updater, "downloadExecutor")).isShutdown(),
                    "downloadExecutor must shut down even when registration.close() throws");
        } finally {
            updater.close();
            scheduler.shutdown();
        }
    }

    private static Object fieldValue(final Object target, final String fieldName) throws Exception {
        final Field field = target.getClass().getDeclaredField(fieldName);
        field.setAccessible(true);
        return field.get(target);
    }

    @Test
    void bundledProductionKeyVerifiesSignedProductionCatalogAndTamperedSignatureIsRejected() throws Exception {
        final PluginCatalogVerifier productionVerifier = new PluginCatalogVerifier();
        assertTrue(productionVerifier.trustedKeys().containsKey(PluginCatalogVerifier.PRODUCTION_KEY_ID));
        assertTrue(productionVerifier.trustedKeys().containsKey(PluginCatalogVerifier.PRODUCTION_KEY_ID_V2));

        final byte[] prodCatalog =
                "{\"format\":\"turboism.plugin.catalog\",\"schemaVersion\":2,\"catalogVersion\":1,\"publishedAt\":\"2026-08-16T08:48:40Z\",\"plugins\":[]}"
                        .getBytes(StandardCharsets.UTF_8);
        final byte[] prodSig =
                ("{\"format\":\"turboism.plugin.catalog.signature\",\"schemaVersion\":2,\"algorithm\":\"Ed25519\","
                                + "\"keyId\":\"turboism-official-v1\","
                                + "\"catalogSha256\":\"f4e35eb41c2e7299b9e196ee4ffe3a45fded5d841b3306cb35547a09490721e3\","
                                + "\"signature\":\"x12ZrCISS8mUOcPWzyPgJos4rtmS4fd48LN/ZsVle6U08YSg0RUKn5TR8ulQWLlRjHAxCk41TuTfaBeB1BL9DQ==\"}")
                        .getBytes(StandardCharsets.UTF_8);

        final PluginCatalog verified = productionVerifier.verify(prodCatalog, prodSig);
        assertEquals(1L, verified.catalogVersion());
        assertTrue(verified.plugins().isEmpty());

        // Normative step 1: unknown key ID rejected before hashing or parsing catalog bytes.
        final byte[] unparseableCatalog = "not-json".getBytes(StandardCharsets.UTF_8);
        final byte[] unknownKeySig = envelopeBytes(
                "unknown-key-v1",
                sha256Hex(unparseableCatalog),
                Base64.getEncoder().encodeToString(new byte[64]));
        final PluginCatalogVerificationException unknownKey = assertThrows(
                PluginCatalogVerificationException.class,
                () -> productionVerifier.verify(unparseableCatalog, unknownKeySig));
        assertEquals("PLUGIN_CATALOG_UNKNOWN_KEY_ID", unknownKey.code());

        // Normative step 3: catalogSha256 mismatch rejected in constant time before Ed25519 or JSON parsing.
        final byte[] wrongHashSig = envelopeBytes(
                PluginCatalogVerifier.PRODUCTION_KEY_ID,
                "0".repeat(64),
                Base64.getEncoder().encodeToString(new byte[64]));
        final PluginCatalogVerificationException hashMismatch = assertThrows(
                PluginCatalogVerificationException.class,
                () -> productionVerifier.verify(unparseableCatalog, wrongHashSig));
        assertEquals("PLUGIN_CATALOG_HASH_MISMATCH", hashMismatch.code());

        // Normative step 4: tampered Ed25519 signature rejected before JSON parsing.
        final KeyPair otherKey = generateEd25519KeyPair();
        final byte[] forgedSig =
                signEnvelope(unparseableCatalog, otherKey.getPrivate(), PluginCatalogVerifier.PRODUCTION_KEY_ID);
        final PluginCatalogVerificationException badSig = assertThrows(
                PluginCatalogVerificationException.class,
                () -> productionVerifier.verify(unparseableCatalog, forgedSig));
        assertEquals("PLUGIN_CATALOG_SIGNATURE_INVALID", badSig.code());
    }

    @Test
    void downgradeAndReplayAreRejectedViaPersistedCatalogVersion() throws Exception {
        final KeyPair keyPair = generateEd25519KeyPair();
        final PluginCatalogVerifier verifier = testVerifier(keyPair);
        final PluginCatalogStateStore stateStore = new PluginCatalogStateStore(home);

        final byte[] catalogV2 = emptyCatalogBytes(2L, "2026-10-01T00:00:00Z");
        final byte[] sigV2 = signEnvelope(catalogV2, keyPair.getPrivate(), TEST_KEY_ID);
        final PluginCatalog verifiedV2 = verifier.verifyAndAdvance(catalogV2, sigV2, stateStore, Optional.of("\"v2\""));
        assertEquals(2L, verifiedV2.catalogVersion());
        assertEquals(2L, stateStore.read().catalogVersion().orElseThrow());

        // Downgrade (v2 -> v1) must be rejected.
        final byte[] catalogV1 = emptyCatalogBytes(1L, "2026-09-01T00:00:00Z");
        final byte[] sigV1 = signEnvelope(catalogV1, keyPair.getPrivate(), TEST_KEY_ID);
        final PluginCatalogVerificationException downgrade = assertThrows(
                PluginCatalogVerificationException.class,
                () -> verifier.verifyAndAdvance(catalogV1, sigV1, stateStore, Optional.of("\"v1\"")));
        assertEquals("PLUGIN_CATALOG_ROLLBACK_REJECTED", downgrade.code());
        assertEquals(2L, stateStore.read().catalogVersion().orElseThrow());

        // Mutated replay with the same catalogVersion=2 must be rejected.
        final byte[] mutatedV2 = emptyCatalogBytes(2L, "2026-10-01T01:00:00Z");
        final byte[] mutatedSigV2 = signEnvelope(mutatedV2, keyPair.getPrivate(), TEST_KEY_ID);
        final PluginCatalogVerificationException mutatedReplay = assertThrows(
                PluginCatalogVerificationException.class,
                () -> verifier.verifyAndAdvance(mutatedV2, mutatedSigV2, stateStore, Optional.empty()));
        assertEquals("PLUGIN_CATALOG_REPLAY_REJECTED", mutatedReplay.code());

        // Exact replay when a strictly newer catalogVersion is required must be rejected.
        final PluginCatalogVerificationException exactReplay = assertThrows(
                PluginCatalogVerificationException.class,
                () -> verifier.verifyStrictlyNewer(catalogV2, sigV2, stateStore, Optional.empty()));
        assertEquals("PLUGIN_CATALOG_REPLAY_REJECTED", exactReplay.code());
    }

    @Test
    void catalogVerifierAcceptsUpTo256CubismVersionsAndRejects257() throws Exception {
        assertEquals(256, PluginCatalogVerifier.MAX_CUBISM_VERSIONS);
        final KeyPair keyPair = generateEd25519KeyPair();
        final PluginCatalogVerifier verifier = testVerifier(keyPair);
        final List<String> all257 = new ArrayList<>(257);
        for (int i = 0; i < 257; i++) {
            all257.add("5." + (i / 100) + "." + String.format(java.util.Locale.ROOT, "%02d", i % 100));
        }
        final List<String> versions101 = all257.subList(0, 101);
        final List<String> versions256 = all257.subList(0, 256);

        final BuiltArtifact artifact101 =
                buildArtifact("dev.turboism.cubism101", "cubism101", "1.0.0", "[0.70.0,1.0.0)", true, versions101);
        final byte[] catalog101 = catalogWithReleases(
                1L,
                "dev.turboism.cubism101",
                "cubism101",
                "official",
                List.of(releaseJson(
                        "1.0.0", "stable", "active", "[0.70.0,1.0.0)", true, versions101, List.of(), artifact101)));
        final PluginCatalog verified101 =
                verifier.verify(catalog101, signEnvelope(catalog101, keyPair.getPrivate(), TEST_KEY_ID));
        assertEquals(
                101,
                verified101.plugins().get(0).releases().get(0).cubismVersions().size());

        final BuiltArtifact artifact256 =
                buildArtifact("dev.turboism.cubism256", "cubism256", "1.0.0", "[0.70.0,1.0.0)", true, versions256);
        final byte[] catalog256 = catalogWithReleases(
                2L,
                "dev.turboism.cubism256",
                "cubism256",
                "official",
                List.of(releaseJson(
                        "1.0.0", "stable", "active", "[0.70.0,1.0.0)", true, versions256, List.of(), artifact256)));
        final PluginCatalog verified256 =
                verifier.verify(catalog256, signEnvelope(catalog256, keyPair.getPrivate(), TEST_KEY_ID));
        assertEquals(
                256,
                verified256.plugins().get(0).releases().get(0).cubismVersions().size());

        final byte[] catalog257 = catalogWithReleases(
                3L,
                "dev.turboism.cubism257",
                "cubism257",
                "official",
                List.of(releaseJson(
                        "1.0.0", "stable", "active", "[0.70.0,1.0.0)", true, all257, List.of(), artifact256)));
        final PluginCatalogVerificationException tooMany = assertThrows(
                PluginCatalogVerificationException.class,
                () -> verifier.verify(catalog257, signEnvelope(catalog257, keyPair.getPrivate(), TEST_KEY_ID)));
        assertEquals("PLUGIN_CATALOG_SCHEMA_INVALID", tooMany.code());
    }

    @Test
    void catalogClientEnforcesHttpsIdentityEncodingSizeCapsAndEtagRevalidation() throws Exception {
        assertThrows(
                IllegalArgumentException.class,
                () -> new PluginCatalogClient(
                        URI.create("http://plugin.turboism.dev/api/v2/catalog.json"),
                        PluginCatalogClient.SIGNATURE_URI,
                        Duration.ofSeconds(5),
                        uri -> {
                            throw new IOException("unreachable");
                        }));

        final Map<URI, StubHttpConnection> connections = new LinkedHashMap<>();
        final StubHttpConnection catalog304 = new StubHttpConnection(PluginCatalogClient.CATALOG_URI, 304, new byte[0]);
        catalog304.responseHeaders.put("ETag", "\"etag-1\"");
        connections.put(PluginCatalogClient.CATALOG_URI, catalog304);

        final PluginCatalogClient client = new PluginCatalogClient(
                PluginCatalogClient.CATALOG_URI,
                PluginCatalogClient.SIGNATURE_URI,
                Duration.ofSeconds(5),
                connections::get);
        final CatalogFetchResult result = client.fetchCatalog(Optional.of("\"etag-1\""));
        assertTrue(result instanceof CatalogFetchResult.NotModified);
        assertEquals("identity", catalog304.requestHeaders.get("Accept-Encoding"));
        assertEquals("\"etag-1\"", catalog304.requestHeaders.get("If-None-Match"));

        // Oversized catalog response is rejected.
        final StubHttpConnection oversized = new StubHttpConnection(PluginCatalogClient.CATALOG_URI, 200, new byte[10]);
        oversized.contentLength = PluginCatalogVerifier.MAX_CATALOG_BYTES + 1L;
        connections.put(PluginCatalogClient.CATALOG_URI, oversized);
        assertThrows(IOException.class, () -> client.fetchCatalog(Optional.empty()));

        // Compressed Content-Encoding response is rejected even when Accept-Encoding: identity was sent.
        final StubHttpConnection gzipped =
                new StubHttpConnection(PluginCatalogClient.CATALOG_URI, 200, "{}".getBytes(StandardCharsets.UTF_8));
        gzipped.responseHeaders.put("Content-Encoding", "gzip");
        connections.put(PluginCatalogClient.CATALOG_URI, gzipped);
        assertThrows(IOException.class, () -> client.fetchCatalog(Optional.empty()));
    }

    @Test
    void cubismIncompatibleVersionIsSkippedWithFallbackToHighestCompatibleVersion() throws Exception {
        final String pluginId = "dev.turboism.plugin.mcp";
        installJarAt(home.resolve("plugins/mcp.jar"), pluginId, "0.1.0", true, List.of("5.3.02", "5.3.03"));

        final BuiltArtifact v020 =
                buildArtifact(pluginId, "mcp", "0.2.0", "[0.67.0,1.0.0)", true, List.of("5.3.02", "5.3.03"));
        final BuiltArtifact v030 = buildArtifact(pluginId, "mcp", "0.3.0", "[0.67.0,1.0.0)", true, List.of("5.3.04"));

        final KeyPair keyPair = generateEd25519KeyPair();
        final byte[] catalogBytes = catalogWithReleases(
                1L,
                pluginId,
                "mcp",
                "official",
                List.of(
                        releaseJson(
                                "0.2.0",
                                "stable",
                                "active",
                                "[0.67.0,1.0.0)",
                                true,
                                List.of("5.3.02", "5.3.03"),
                                List.of(),
                                v020),
                        releaseJson(
                                "0.3.0",
                                "stable",
                                "active",
                                "[0.67.0,1.0.0)",
                                true,
                                List.of("5.3.04"),
                                List.of(),
                                v030)));
        final byte[] sigBytes = signEnvelope(catalogBytes, keyPair.getPrivate(), TEST_KEY_ID);

        final PluginCatalog verified = testVerifier(keyPair).verify(catalogBytes, sigBytes);

        // When host Cubism version is unknown and requiresCubism == true, planner fails closed.
        final PluginAutoUpdatePlanner unknownHostPlanner =
                new PluginAutoUpdatePlanner(FrameworkBuildInfo.Channel.STABLE, Optional.empty());
        assertTrue(unknownHostPlanner
                .plan(verified, Map.of(pluginId, PluginVersion.parse("0.1.0")))
                .isEmpty());

        // When host Cubism version is 5.3.03, 0.3.0 (5.3.04-only) is skipped and planner falls back to 0.2.0.
        final PluginAutoUpdatePlanner host5303Planner =
                new PluginAutoUpdatePlanner(FrameworkBuildInfo.Channel.STABLE, Optional.of("5.3.03"));
        final List<PluginAutoUpdatePlanner.PlannedUpdate> planned =
                host5303Planner.plan(verified, Map.of(pluginId, PluginVersion.parse("0.1.0")));
        assertEquals(1, planned.size());
        assertEquals("0.2.0", planned.get(0).release().version());

        // Also test fallback when catalog claims 5.3.03 support on 0.3.0, but the downloaded 0.3.0 JAR's
        // embedded cubism-versions.json sidecar only lists 5.3.04!
        final byte[] sidecarMismatchCatalog = catalogWithReleases(
                2L,
                pluginId,
                "mcp",
                "official",
                List.of(
                        releaseJson(
                                "0.2.0",
                                "stable",
                                "active",
                                "[0.67.0,1.0.0)",
                                true,
                                List.of("5.3.02", "5.3.03"),
                                List.of(),
                                v020),
                        releaseJson(
                                "0.3.0",
                                "stable",
                                "active",
                                "[0.67.0,1.0.0)",
                                true,
                                List.of("5.3.03", "5.3.04"),
                                List.of(),
                                v030)));
        final byte[] sidecarMismatchSig = signEnvelope(sidecarMismatchCatalog, keyPair.getPrivate(), TEST_KEY_ID);

        final PluginCatalogClient client = stubClient(
                sidecarMismatchCatalog,
                sidecarMismatchSig,
                Map.of(URI.create(v020.url()), v020.bytes(), URI.create(v030.url()), v030.bytes()));
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler(Clock.systemUTC(), 1, 8);
        final List<String> diagnostics = new ArrayList<>();
        final RuntimePluginAutoUpdater updater = new RuntimePluginAutoUpdater(
                home,
                scheduler,
                settings(false),
                client,
                testVerifier(keyPair),
                Clock.fixed(NOW, ZoneOffset.UTC),
                FrameworkBuildInfo.Channel.STABLE,
                () -> Optional.of("5.3.03"),
                dev.turboism.core.FrameworkBuildInfo.current().apiVersion(),
                Duration.ofDays(1),
                Duration.ofDays(1),
                diagnostics::add);
        try {
            final PluginAutoUpdateControl.Snapshot snapshot =
                    updater.checkForPluginUpdates().toCompletableFuture().get(5, TimeUnit.SECONDS);
            assertEquals(PluginAutoUpdateControl.Status.UPDATES_STAGED, snapshot.status());
            assertEquals(Map.of(pluginId, "0.2.0"), snapshot.stagedUpdates());
            assertTrue(diagnostics.contains("PLUGIN_UPDATE_CUBISM_SIDECAR_INCOMPATIBLE"));
        } finally {
            updater.close();
            scheduler.shutdown();
        }
    }

    @Test
    void turboismApiIncompatibleYankedAndUnsatisfiedDependencyReleasesAreSkipped() throws Exception {
        final String pluginId = "dev.turboism.plugin.mcp";
        final BuiltArtifact v020 = buildArtifact(pluginId, "mcp", "0.2.0", "[0.67.0,1.0.0)", false, List.of());
        final BuiltArtifact v030 = buildArtifact(pluginId, "mcp", "0.3.0", "[0.1.0,0.2.0)", false, List.of());
        final BuiltArtifact v040 = buildArtifact(pluginId, "mcp", "0.4.0", "[0.67.0,1.0.0)", false, List.of());

        final KeyPair keyPair = generateEd25519KeyPair();
        final byte[] catalogBytes = catalogWithReleases(
                1L,
                pluginId,
                "mcp",
                "official",
                List.of(
                        releaseJson("0.2.0", "stable", "active", "[0.67.0,1.0.0)", false, List.of(), List.of(), v020),
                        // A legacy API range is rejected by the current runtime.
                        releaseJson("0.3.0", "stable", "active", "[0.1.0,0.2.0)", false, List.of(), List.of(), v030),
                        // 0.4.0 is yanked
                        releaseJson("0.4.0", "stable", "yanked", "[0.67.0,1.0.0)", false, List.of(), List.of(), v040)));
        final byte[] sigBytes = signEnvelope(catalogBytes, keyPair.getPrivate(), TEST_KEY_ID);
        final PluginCatalog verified = testVerifier(keyPair).verify(catalogBytes, sigBytes);

        final PluginAutoUpdatePlanner planner = new PluginAutoUpdatePlanner(
                FrameworkBuildInfo.Channel.STABLE,
                Optional.empty(),
                dev.turboism.core.FrameworkBuildInfo.current().apiVersion());
        final List<PluginAutoUpdatePlanner.PlannedUpdate> planned =
                planner.plan(verified, Map.of(pluginId, PluginVersion.parse("0.1.0")));
        assertEquals(1, planned.size());
        assertEquals("0.2.0", planned.get(0).release().version());

        // Required dependency check: if 0.2.0 requires missing dependency dev.turboism.plugin.acp [0.2.0,0.3.0), skip
        // it.
        final byte[] depCatalogBytes = catalogWithReleases(
                2L,
                pluginId,
                "mcp",
                "official",
                List.of(releaseJson(
                        "0.2.0",
                        "stable",
                        "active",
                        "[0.67.0,1.0.0)",
                        false,
                        List.of(),
                        List.of(
                                "{\"id\":\"dev.turboism.plugin.acp\",\"version\":\"[0.2.0,0.3.0)\",\"type\":\"required\",\"ordering\":\"before\"}"),
                        v020)));
        final byte[] depSigBytes = signEnvelope(depCatalogBytes, keyPair.getPrivate(), TEST_KEY_ID);
        final PluginCatalog depVerified = testVerifier(keyPair).verify(depCatalogBytes, depSigBytes);
        assertTrue(planner.plan(depVerified, Map.of(pluginId, PluginVersion.parse("0.1.0")))
                .isEmpty());
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void disabledPluginIsUpdatedAndMigratedFromInstallerFilenameWhileStayingDisabled(final boolean duplicate)
            throws Exception {
        final String pluginId = "dev.turboism.plugin.uitheme";
        // Simulate installer-released filename: plugins/ui-theme.jar (not plugins/dev.turboism.plugin.uitheme.jar)
        final Path installerJar = home.resolve("plugins/ui-theme.jar");
        installJarAt(installerJar, pluginId, "0.1.0", false, List.of());
        if (duplicate) {
            installJarAt(home.resolve("plugins/" + pluginId + ".jar"), pluginId, "0.1.0", false, List.of());
        }

        final RuntimeConfigRepository config = new RuntimeConfigRepository(home, ignored -> {});
        config.setPluginEnabled(pluginId, false);
        assertTrue(config.disabledPlugins().contains(pluginId));

        final BuiltArtifact v020 = buildArtifact(pluginId, "ui-theme", "0.2.0", "[0.67.0,1.0.0)", false, List.of());
        final KeyPair keyPair = generateEd25519KeyPair();
        final byte[] catalogBytes = catalogWithReleases(
                1L,
                pluginId,
                "ui-theme",
                "official",
                List.of(releaseJson("0.2.0", "stable", "active", "[0.67.0,1.0.0)", false, List.of(), List.of(), v020)));
        final byte[] sigBytes = signEnvelope(catalogBytes, keyPair.getPrivate(), TEST_KEY_ID);

        final PluginCatalogClient client =
                stubClient(catalogBytes, sigBytes, Map.of(URI.create(v020.url()), v020.bytes()));
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler(Clock.systemUTC(), 1, 8);
        final RuntimePluginManagementService management =
                new RuntimePluginManagementService(home, Optional::empty, List::of);
        final RuntimePluginAutoUpdater updater = new RuntimePluginAutoUpdater(
                home,
                scheduler,
                settings(false),
                client,
                testVerifier(keyPair),
                Clock.fixed(NOW, ZoneOffset.UTC),
                FrameworkBuildInfo.Channel.STABLE,
                Optional::empty,
                dev.turboism.core.FrameworkBuildInfo.current().apiVersion(),
                Duration.ofDays(1),
                Duration.ofDays(1),
                ignored -> {});
        management.bindAutoUpdater(updater);
        try {
            final PluginAutoUpdateControl.Snapshot snapshot =
                    management.checkForPluginUpdates().toCompletableFuture().get(5, TimeUnit.SECONDS);
            assertEquals(PluginAutoUpdateControl.Status.UPDATES_STAGED, snapshot.status());
            assertTrue(snapshot.reminder());

            // Before restart: Pending column shows UPDATE (0.2.0) and desiredState remains DISABLED.
            final CorePluginManagement.PluginInfo beforeApply = management.plugins().stream()
                    .filter(p -> p.id().equals(pluginId))
                    .findFirst()
                    .orElseThrow();
            assertEquals("0.1.0", beforeApply.version());
            assertEquals("DISABLED", beforeApply.desiredState());
            assertEquals(Optional.of("UPDATE (0.2.0)"), beforeApply.pendingOperation());
            assertTrue(config.disabledPlugins().contains(pluginId));

            // Apply at next startup: migrates plugins/ui-theme.jar -> plugins/dev.turboism.plugin.uitheme.jar with no
            // duplicates!
            final PendingPluginOperations.ApplyResult applied = RuntimePluginManagementService.applyPending(home);
            assertTrue(applied.applied(), applied.code());
            assertFalse(Files.exists(installerJar), "old installer filename must be removed");
            final Path canonicalJar = home.resolve("plugins/" + pluginId + ".jar");
            assertTrue(Files.isRegularFile(canonicalJar), "canonical pluginId.jar must exist");
            assertArrayEquals(v020.bytes(), Files.readAllBytes(canonicalJar));

            // Verify disabledPlugins was never modified and plugin stays DISABLED with version 0.2.0.
            assertTrue(config.disabledPlugins().contains(pluginId));
            final CorePluginManagement.PluginInfo afterApply = management.plugins().stream()
                    .filter(p -> p.id().equals(pluginId))
                    .findFirst()
                    .orElseThrow();
            assertEquals("0.2.0", afterApply.version());
            assertEquals("DISABLED", afterApply.desiredState());
            assertEquals(Optional.empty(), afterApply.pendingOperation());
        } finally {
            management.close();
            scheduler.shutdown();
        }
    }

    @Test
    void sizeAndHashMismatchAndStartupRollbackPreserveExistingPluginDirectory() throws Exception {
        final String pluginId = "dev.turboism.plugin.mcp";
        final Path existingJar = home.resolve("plugins/" + pluginId + ".jar");
        final byte[] originalBytes = installJarAt(existingJar, pluginId, "0.1.0", false, List.of());

        final BuiltArtifact v020 = buildArtifact(pluginId, "mcp", "0.2.0", "[0.67.0,1.0.0)", false, List.of());
        final KeyPair keyPair = generateEd25519KeyPair();
        final byte[] catalogBytes = catalogWithReleases(
                1L,
                pluginId,
                "mcp",
                "official",
                List.of(releaseJson("0.2.0", "stable", "active", "[0.67.0,1.0.0)", false, List.of(), List.of(), v020)));
        final byte[] sigBytes = signEnvelope(catalogBytes, keyPair.getPrivate(), TEST_KEY_ID);

        // 1. Tampered artifact bytes (same size, wrong SHA-256) must be rejected and not staged.
        final byte[] tamperedJar = v020.bytes().clone();
        tamperedJar[tamperedJar.length - 1] ^= 0x01;
        final PluginCatalogClient badHashClient =
                stubClient(catalogBytes, sigBytes, Map.of(URI.create(v020.url()), tamperedJar));
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler(Clock.systemUTC(), 1, 8);
        final RuntimePluginAutoUpdater badHashUpdater = new RuntimePluginAutoUpdater(
                home,
                scheduler,
                settings(false),
                badHashClient,
                testVerifier(keyPair),
                Clock.fixed(NOW, ZoneOffset.UTC),
                FrameworkBuildInfo.Channel.STABLE,
                Optional::empty,
                dev.turboism.core.FrameworkBuildInfo.current().apiVersion(),
                Duration.ofDays(1),
                Duration.ofDays(1),
                ignored -> {});
        try {
            final PluginAutoUpdateControl.Snapshot res =
                    badHashUpdater.checkForPluginUpdates().toCompletableFuture().get(5, TimeUnit.SECONDS);
            assertEquals(PluginAutoUpdateControl.Status.UP_TO_DATE, res.status());
            assertFalse(Files.exists(home.resolve("state/runtime/plugin-management/pending.json")));
        } finally {
            badHashUpdater.close();
        }

        // 2. Truncated artifact bytes (size mismatch) must be rejected and not staged.
        final byte[] truncatedJar = new byte[(int) v020.size() - 5];
        System.arraycopy(v020.bytes(), 0, truncatedJar, 0, truncatedJar.length);
        final PluginCatalogClient badSizeClient =
                stubClient(catalogBytes, sigBytes, Map.of(URI.create(v020.url()), truncatedJar));
        final RuntimePluginAutoUpdater badSizeUpdater = new RuntimePluginAutoUpdater(
                home,
                scheduler,
                settings(false),
                badSizeClient,
                testVerifier(keyPair),
                Clock.fixed(NOW, ZoneOffset.UTC),
                FrameworkBuildInfo.Channel.STABLE,
                Optional::empty,
                dev.turboism.core.FrameworkBuildInfo.current().apiVersion(),
                Duration.ofDays(1),
                Duration.ofDays(1),
                ignored -> {});
        try {
            final PluginAutoUpdateControl.Snapshot res =
                    badSizeUpdater.checkForPluginUpdates().toCompletableFuture().get(5, TimeUnit.SECONDS);
            assertEquals(PluginAutoUpdateControl.Status.UP_TO_DATE, res.status());
            assertFalse(Files.exists(home.resolve("state/runtime/plugin-management/pending.json")));
        } finally {
            badSizeUpdater.close();
        }

        // 3. Valid staging followed by corrupted staged package on disk before startup triggers whole-directory
        // rollback.
        final byte[] catalogV2 = catalogWithReleases(
                2L,
                pluginId,
                "mcp",
                "official",
                List.of(releaseJson("0.2.0", "stable", "active", "[0.67.0,1.0.0)", false, List.of(), List.of(), v020)));
        final byte[] sigV2 = signEnvelope(catalogV2, keyPair.getPrivate(), TEST_KEY_ID);
        final PluginCatalogClient validClient =
                stubClient(catalogV2, sigV2, Map.of(URI.create(v020.url()), v020.bytes()));
        final RuntimePluginAutoUpdater validUpdater = new RuntimePluginAutoUpdater(
                home,
                scheduler,
                settings(false),
                validClient,
                testVerifier(keyPair),
                Clock.fixed(NOW, ZoneOffset.UTC),
                FrameworkBuildInfo.Channel.STABLE,
                Optional::empty,
                dev.turboism.core.FrameworkBuildInfo.current().apiVersion(),
                Duration.ofDays(1),
                Duration.ofDays(1),
                ignored -> {});
        try {
            final PluginAutoUpdateControl.Snapshot staged =
                    validUpdater.checkForPluginUpdates().toCompletableFuture().get(5, TimeUnit.SECONDS);
            assertEquals(PluginAutoUpdateControl.Status.UPDATES_STAGED, staged.status());
            // Tamper with the staged package file in state/runtime/plugin-management/packages/ before apply()
            try (var packages = Files.list(home.resolve("state/runtime/plugin-management/packages"))) {
                for (Path pkg : packages.toList()) {
                    Files.writeString(pkg, "corrupted-before-startup");
                }
            }
            final PendingPluginOperations.ApplyResult rolledBack = RuntimePluginManagementService.applyPending(home);
            assertEquals(PendingPluginOperations.Status.ROLLED_BACK, rolledBack.status());
            assertArrayEquals(originalBytes, Files.readAllBytes(existingJar));
        } finally {
            validUpdater.close();
            scheduler.shutdown();
        }
    }

    @Test
    void optOutAndSafeModePreventAutomaticPluginUpdatesAndChannelPolicyAcceptsPreviewOnBetaAndNightly()
            throws Exception {
        final String pluginId = "dev.turboism.plugin.mcp";
        installJarAt(home.resolve("plugins/" + pluginId + ".jar"), pluginId, "0.1.0", false, List.of());

        final BuiltArtifact preview020 = buildArtifact(pluginId, "mcp", "0.2.0", "[0.67.0,1.0.0)", false, List.of());
        final KeyPair keyPair = generateEd25519KeyPair();
        final byte[] catalogBytes = catalogWithReleases(
                1L,
                pluginId,
                "mcp",
                "official",
                List.of(releaseJson(
                        "0.2.0", "preview", "active", "[0.67.0,1.0.0)", false, List.of(), List.of(), preview020)));
        final byte[] sigBytes = signEnvelope(catalogBytes, keyPair.getPrivate(), TEST_KEY_ID);
        final PluginCatalog verified = testVerifier(keyPair).verify(catalogBytes, sigBytes);

        // Channel policy: stable skips preview; beta and nightly accept preview.
        assertTrue(new PluginAutoUpdatePlanner(FrameworkBuildInfo.Channel.STABLE, Optional.empty())
                .plan(verified, Map.of(pluginId, PluginVersion.parse("0.1.0")))
                .isEmpty());
        assertEquals(
                1,
                new PluginAutoUpdatePlanner(FrameworkBuildInfo.Channel.BETA, Optional.empty())
                        .plan(verified, Map.of(pluginId, PluginVersion.parse("0.1.0")))
                        .size());
        assertEquals(
                1,
                new PluginAutoUpdatePlanner(FrameworkBuildInfo.Channel.NIGHTLY, Optional.empty())
                        .plan(verified, Map.of(pluginId, PluginVersion.parse("0.1.0")))
                        .size());

        // Safe mode disables automatic and manual updates completely without network traffic.
        final int[] networkCalls = {0};
        final PluginCatalogClient countingClient = new PluginCatalogClient(
                PluginCatalogClient.CATALOG_URI, PluginCatalogClient.SIGNATURE_URI, Duration.ofSeconds(5), uri -> {
                    networkCalls[0]++;
                    throw new IOException("unexpected network call");
                });
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler(Clock.systemUTC(), 1, 8);
        final RuntimePluginAutoUpdater safeModeUpdater = new RuntimePluginAutoUpdater(
                home,
                scheduler,
                settings(true),
                countingClient,
                testVerifier(keyPair),
                Clock.fixed(NOW, ZoneOffset.UTC),
                FrameworkBuildInfo.Channel.BETA,
                Optional::empty,
                dev.turboism.core.FrameworkBuildInfo.current().apiVersion(),
                Duration.ZERO,
                Duration.ofDays(1),
                ignored -> {});
        try {
            safeModeUpdater.startPluginAutoUpdater();
            assertEquals(
                    PluginAutoUpdateControl.Status.UNAVAILABLE,
                    safeModeUpdater.pluginUpdateSnapshot().status());
            assertEquals(
                    PluginAutoUpdateControl.Status.UNAVAILABLE,
                    safeModeUpdater
                            .checkForPluginUpdates()
                            .toCompletableFuture()
                            .get(2, TimeUnit.SECONDS)
                            .status());
            assertEquals(0, networkCalls[0]);
        } finally {
            safeModeUpdater.close();
        }

        // Opt-out switch disables automatic background checks and persists in update-preferences.json.
        final RuntimePluginAutoUpdater optOutUpdater = new RuntimePluginAutoUpdater(
                home,
                scheduler,
                settings(false),
                countingClient,
                testVerifier(keyPair),
                Clock.fixed(NOW, ZoneOffset.UTC),
                FrameworkBuildInfo.Channel.BETA,
                Optional::empty,
                dev.turboism.core.FrameworkBuildInfo.current().apiVersion(),
                Duration.ofDays(1),
                Duration.ofDays(1),
                ignored -> {});
        try {
            assertTrue(optOutUpdater.automaticPluginUpdatesEnabled());
            assertTrue(optOutUpdater.saveAutomaticPluginUpdatesEnabled(false).saved());
            assertFalse(optOutUpdater.automaticPluginUpdatesEnabled());
            assertFalse(new UpdatePreferencesStore(home).automaticPluginUpdatesEnabled());
            optOutUpdater.startPluginAutoUpdater();
            assertEquals(
                    PluginAutoUpdateControl.Status.DISABLED,
                    optOutUpdater.pluginUpdateSnapshot().status());
            assertEquals(0, networkCalls[0]);
        } finally {
            optOutUpdater.close();
            scheduler.shutdown();
        }
    }

    @Test
    void hotAppliedUpdateCompletesThePendingJournalAndKeepsNoStagedArtifact() throws Exception {
        final String pluginId = "dev.turboism.plugin.hotcycle";
        final Path installedJar = home.resolve("plugins/" + pluginId + ".jar");
        final byte[] original = compiledPlugin(pluginId, "0.1.0", false);
        Files.createDirectories(installedJar.getParent());
        Files.write(installedJar, original);

        final byte[] replacement = compiledPlugin(pluginId, "0.2.0", false);
        final BuiltArtifact artifact = artifactFor(pluginId, "hotcycle", "0.2.0", replacement);

        final List<String> diagnostics = new ArrayList<>();
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler(Clock.systemUTC(), 1, 8);
        final RuntimePluginAutoUpdater updater = updaterFor(artifact, "0.2.0", true, diagnostics, scheduler);
        try (LocalPluginRuntime runtime = previewRuntime(home)) {
            runtime.loadAll();
            assertTrue(runtime.hotReloadCoordinator().isLoaded(pluginId));
            assertEquals("0.1.0", runtime.loadedPlugins().get(0).version());
            updater.bindHotReloadCoordinator(runtime.hotReloadCoordinator());
            final PluginAutoUpdateControl.Snapshot snapshot =
                    updater.checkForPluginUpdates().toCompletableFuture().get(5, TimeUnit.SECONDS);

            assertEquals(PluginAutoUpdateControl.Status.UP_TO_DATE, snapshot.status());
            assertArrayEquals(replacement, Files.readAllBytes(installedJar), "hot apply must install the new bytes");
            assertTrue(
                    new PendingPluginOperations(home).operations().isEmpty(),
                    "a successful hot apply must complete its own pending journal entry");
            assertTrue(stagedPackages(home).isEmpty(), "hot apply must release the staged artifact");
            assertFalse(
                    diagnostics.contains("PLUGIN_UPDATE_HOT_ROLLED_BACK"),
                    "a successful hot apply must not report a rollback: " + diagnostics);
            assertEquals(
                    "0.2.0",
                    runtime.loadedPlugins().stream()
                            .filter(plugin -> pluginId.equals(plugin.id()))
                            .findFirst()
                            .orElseThrow()
                            .version(),
                    "the coordinator must have loaded the replacement generation");
        } finally {
            updater.close();
            scheduler.shutdown();
        }
    }

    @Test
    void hotApplyRollbackRestoresInstalledBytesAndConsumesTheStagedIntent() throws Exception {
        final String pluginId = "dev.turboism.plugin.hotcycle";
        final Path installedJar = home.resolve("plugins/" + pluginId + ".jar");
        final byte[] original = compiledPlugin(pluginId, "0.1.0", false);
        Files.createDirectories(installedJar.getParent());
        Files.write(installedJar, original);

        // The replacement loads but its entrypoint fails, so the coordinator restores the old generation.
        final byte[] broken = compiledPlugin(pluginId, "0.2.0", true);
        final BuiltArtifact artifact = artifactFor(pluginId, "hotcycle", "0.2.0", broken);

        final List<String> diagnostics = new ArrayList<>();
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler(Clock.systemUTC(), 1, 8);
        final RuntimePluginAutoUpdater updater = updaterFor(artifact, "0.2.0", true, diagnostics, scheduler);
        try (LocalPluginRuntime runtime = previewRuntime(home)) {
            runtime.loadAll();
            assertTrue(runtime.hotReloadCoordinator().isLoaded(pluginId));
            assertEquals("0.1.0", runtime.loadedPlugins().get(0).version());
            updater.bindHotReloadCoordinator(runtime.hotReloadCoordinator());
            final PluginAutoUpdateControl.Snapshot snapshot =
                    updater.checkForPluginUpdates().toCompletableFuture().get(5, TimeUnit.SECONDS);

            assertEquals(PluginAutoUpdateControl.Status.UP_TO_DATE, snapshot.status());
            assertTrue(
                    diagnostics.contains("PLUGIN_UPDATE_HOT_ROLLED_BACK"),
                    "a coordinator rollback must be reported: " + diagnostics);
            assertArrayEquals(original, Files.readAllBytes(installedJar), "rollback must restore installed bytes");
            assertTrue(
                    new PendingPluginOperations(home).operations().isEmpty(),
                    "a confirmed rollback must consume the staged intent instead of retrying it forever");
            assertTrue(stagedPackages(home).isEmpty(), "rollback must release the staged artifact");
            assertTrue(
                    runtime.loadedPlugins().stream()
                            .noneMatch(plugin -> pluginId.equals(plugin.id()) && "0.2.0".equals(plugin.version())),
                    "the rolled back generation must not stay loaded");
        } finally {
            updater.close();
            scheduler.shutdown();
        }
    }

    @Test
    void disabledPluginUpdateStagesWithoutHotStartingTheDisabledPlugin() throws Exception {
        final String pluginId = "dev.turboism.plugin.hotcycle";
        final Path installedJar = home.resolve("plugins/" + pluginId + ".jar");
        final byte[] original = compiledPlugin(pluginId, "0.1.0", false);
        Files.createDirectories(installedJar.getParent());
        Files.write(installedJar, original);
        new RuntimeConfigRepository(home, ignored -> {}).setPluginEnabled(pluginId, false);

        final byte[] replacement = compiledPlugin(pluginId, "0.2.0", false);
        final BuiltArtifact artifact = artifactFor(pluginId, "hotcycle", "0.2.0", replacement);
        final List<String> diagnostics = new ArrayList<>();
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler(Clock.systemUTC(), 1, 8);
        final RuntimePluginAutoUpdater updater = updaterFor(artifact, "0.2.0", true, diagnostics, scheduler);
        try (LocalPluginRuntime runtime = previewRuntime(home)) {
            runtime.loadAll();
            assertFalse(runtime.hotReloadCoordinator().isLoaded(pluginId));
            updater.bindHotReloadCoordinator(runtime.hotReloadCoordinator());
            final PluginAutoUpdateControl.Snapshot snapshot =
                    updater.checkForPluginUpdates().toCompletableFuture().get(5, TimeUnit.SECONDS);

            assertEquals(PluginAutoUpdateControl.Status.UPDATES_STAGED, snapshot.status());
            assertEquals(Map.of(pluginId, "0.2.0"), snapshot.stagedUpdates());
            assertFalse(runtime.hotReloadCoordinator().isLoaded(pluginId));
            assertArrayEquals(original, Files.readAllBytes(installedJar));
            final var operations = new PendingPluginOperations(home).operations();
            assertEquals(1, operations.size());
            assertEquals("INSTALL", operations.get(0).type());
            assertEquals("0.2.0", operations.get(0).version());

            assertTrue(RuntimePluginManagementService.applyPending(home).applied());
            assertArrayEquals(replacement, Files.readAllBytes(installedJar));
            assertTrue(new RuntimeConfigRepository(home, ignored -> {})
                    .disabledPlugins()
                    .contains(pluginId));
        } finally {
            updater.close();
            scheduler.shutdown();
        }
    }

    @Test
    void hotAppliedUpdateScansPluginsDirectoryOnceInsideRootLockWithoutClassLoaderOrReadmeReads() throws Exception {
        final String pluginId = "dev.turboism.plugin.hotcycle";
        final Path pluginsDir = Files.createDirectories(home.resolve("plugins"));
        final Path installedJar = pluginsDir.resolve(pluginId + ".jar");
        Files.write(installedJar, compiledPlugin(pluginId, "0.1.0", false));
        Files.write(
                pluginsDir.resolve("bystander-a.jar"),
                PluginManagementPackageFixture.pluginJarBytesWithReadme(
                        "dev.turboism.plugin.bystander-a", "1.0.0", "# Bystander A"));
        Files.write(
                pluginsDir.resolve("bystander-b.jar"),
                PluginManagementPackageFixture.pluginJarBytesWithReadme(
                        "dev.turboism.plugin.bystander-b", "1.0.0", "# Bystander B"));

        final byte[] replacement = compiledPlugin(pluginId, "0.2.0", false);
        final BuiltArtifact artifact = artifactFor(pluginId, "hotcycle", "0.2.0", replacement);

        final List<String> diagnostics = new ArrayList<>();
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler(Clock.systemUTC(), 1, 8);
        final RuntimePluginAutoUpdater updater = updaterFor(artifact, "0.2.0", true, diagnostics, scheduler);
        final AtomicLong scansBeforeLock = new AtomicLong();
        final AtomicLong jarOpensBeforeLock = new AtomicLong();
        RuntimePluginAutoUpdater.testBeforeStageHook = () -> {
            scansBeforeLock.set(RuntimePluginAutoUpdater.installedDirectoryScanCount());
            jarOpensBeforeLock.set(PluginArchiveMetadata.jarOpenCount());
        };
        try (LocalPluginRuntime runtime = previewRuntime(home)) {
            runtime.loadAll();
            updater.bindHotReloadCoordinator(runtime.hotReloadCoordinator());

            final long classLoadersBefore = PluginArchiveMetadata.classLoaderCreateCount();
            final long readmeReadsBefore = PluginArchiveMetadata.readmeReadCount();

            final PluginAutoUpdateControl.Snapshot snapshot =
                    updater.checkForPluginUpdates().toCompletableFuture().get(5, TimeUnit.SECONDS);

            assertEquals(PluginAutoUpdateControl.Status.UP_TO_DATE, snapshot.status());
            assertEquals(
                    0L,
                    PluginArchiveMetadata.classLoaderCreateCount() - classLoadersBefore,
                    "auto-updater scanning must not create URLClassLoader");
            assertEquals(
                    0L,
                    PluginArchiveMetadata.readmeReadCount() - readmeReadsBefore,
                    "auto-updater scanning must not decompress README");
            assertEquals(
                    1L,
                    RuntimePluginAutoUpdater.installedDirectoryScanCount() - scansBeforeLock.get(),
                    "single hot-reload update must scan plugins/ at most once inside rootLock");
            assertEquals(
                    3L,
                    PluginArchiveMetadata.jarOpenCount() - jarOpensBeforeLock.get(),
                    "each installed JAR must be opened only once inside rootLock");
        } finally {
            RuntimePluginAutoUpdater.testBeforeStageHook = null;
            updater.close();
            scheduler.shutdown();
        }
    }

    @Test
    void independentPluginsDownloadConcurrentlyWithBoundedConcurrencyAndDependencyWaves() throws Exception {
        final List<String> independentIds = List.of(
                "dev.turboism.plugin.wave-p1",
                "dev.turboism.plugin.wave-p2",
                "dev.turboism.plugin.wave-p3",
                "dev.turboism.plugin.wave-p4",
                "dev.turboism.plugin.wave-p5",
                "dev.turboism.plugin.wave-p6");
        final String dependentId = "dev.turboism.plugin.wave-child";

        final Map<URI, byte[]> artifacts = new LinkedHashMap<>();
        final List<String> pluginsJson = new ArrayList<>();
        for (int i = 0; i < independentIds.size(); i++) {
            final String id = independentIds.get(i);
            final String slug = "wave-p" + (i + 1);
            installJarAt(home.resolve("plugins/" + id + ".jar"), id, "1.0.0", false, List.of());
            final BuiltArtifact art = buildArtifact(id, slug, "2.0.0", "[0.67.0,1.0.0)", false, List.of());
            artifacts.put(URI.create(art.url()), art.bytes());
            pluginsJson.add(pluginEntryJson(
                    id,
                    slug,
                    "official",
                    List.of(releaseJson(
                            "2.0.0", "stable", "active", "[0.67.0,1.0.0)", false, List.of(), List.of(), art))));
        }

        installJarAt(home.resolve("plugins/" + dependentId + ".jar"), dependentId, "1.0.0", false, List.of());
        final BuiltArtifact childArt =
                buildArtifact(dependentId, "wave-child", "2.0.0", "[0.67.0,1.0.0)", false, List.of());
        final URI childUri = URI.create(childArt.url());
        artifacts.put(childUri, childArt.bytes());
        final String depDecl = "{\"id\":\"" + independentIds.get(0)
                + "\",\"version\":\"[2.0.0,3.0.0)\",\"type\":\"required\",\"ordering\":\"after\"}";
        pluginsJson.add(pluginEntryJson(
                dependentId,
                "wave-child",
                "official",
                List.of(releaseJson(
                        "2.0.0", "stable", "active", "[0.67.0,1.0.0)", false, List.of(), List.of(depDecl), childArt))));

        final KeyPair keyPair = generateEd25519KeyPair();
        final byte[] catalogBytes = catalogWithPlugins(1L, pluginsJson);
        final byte[] sigBytes = signEnvelope(catalogBytes, keyPair.getPrivate(), TEST_KEY_ID);

        final AtomicInteger inFlight = new AtomicInteger();
        final AtomicInteger maxConcurrent = new AtomicInteger();
        final CountDownLatch overlapLatch = new CountDownLatch(2);
        final AtomicBoolean parentStagedBeforeChildDownload = new AtomicBoolean();
        final PendingPluginOperations pendingCheck = new PendingPluginOperations(home);

        final PluginCatalogClient concurrentClient = new PluginCatalogClient(
                PluginCatalogClient.CATALOG_URI, PluginCatalogClient.SIGNATURE_URI, Duration.ofSeconds(10), uri -> {
                    if (PluginCatalogClient.CATALOG_URI.equals(uri)) {
                        return new StubHttpConnection(uri, 200, catalogBytes);
                    }
                    if (PluginCatalogClient.SIGNATURE_URI.equals(uri)) {
                        return new StubHttpConnection(uri, 200, sigBytes);
                    }
                    final byte[] body = artifacts.get(uri);
                    if (body == null) {
                        return new StubHttpConnection(uri, 404, new byte[0]);
                    }
                    if (childUri.equals(uri)) {
                        parentStagedBeforeChildDownload.set(pendingCheck.operations().stream()
                                .anyMatch(op ->
                                        independentIds.get(0).equals(op.pluginId()) && "2.0.0".equals(op.version())));
                        return new StubHttpConnection(uri, 200, body);
                    }
                    return new StubHttpConnection(uri, 200, body) {
                        @Override
                        public InputStream getInputStream() {
                            final int active = inFlight.incrementAndGet();
                            maxConcurrent.accumulateAndGet(active, Math::max);
                            overlapLatch.countDown();
                            try {
                                assertTrue(
                                        overlapLatch.await(5, TimeUnit.SECONDS),
                                        "independent plugins must download concurrently");
                            } catch (InterruptedException interrupted) {
                                Thread.currentThread().interrupt();
                            }
                            return new ByteArrayInputStream(body) {
                                @Override
                                public void close() throws IOException {
                                    inFlight.decrementAndGet();
                                    super.close();
                                }
                            };
                        }
                    };
                });

        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler(Clock.systemUTC(), 1, 8);
        final RuntimePluginAutoUpdater updater = new RuntimePluginAutoUpdater(
                home,
                scheduler,
                settings(false),
                concurrentClient,
                testVerifier(keyPair),
                Clock.fixed(NOW, ZoneOffset.UTC),
                FrameworkBuildInfo.Channel.STABLE,
                Optional::empty,
                dev.turboism.core.FrameworkBuildInfo.current().apiVersion(),
                Duration.ofDays(1),
                Duration.ofDays(1),
                ignored -> {});
        try {
            final PluginAutoUpdateControl.Snapshot snapshot =
                    updater.checkForPluginUpdates().toCompletableFuture().get(10, TimeUnit.SECONDS);
            assertEquals(PluginAutoUpdateControl.Status.UPDATES_STAGED, snapshot.status());
            assertEquals(7, snapshot.stagedUpdates().size());
            assertTrue(
                    maxConcurrent.get() >= 2,
                    "expected concurrent downloads across independent plugins, got peak " + maxConcurrent.get());
            assertTrue(
                    maxConcurrent.get() <= RuntimePluginAutoUpdater.MAX_CONCURRENT_DOWNLOADS,
                    "peak download concurrency must stay bounded by "
                            + RuntimePluginAutoUpdater.MAX_CONCURRENT_DOWNLOADS
                            + ", got "
                            + maxConcurrent.get());
            assertTrue(
                    parentStagedBeforeChildDownload.get(),
                    "dependent plugin must wait for its dependency to stage in an earlier wave");
        } finally {
            updater.close();
            scheduler.shutdown();
        }
    }

    @Test
    void mixedWaveSidecarIncompatibleFallbackRetriesCompatibleReleaseInNextWave() throws Exception {
        final String alphaId = "dev.turboism.plugin.alpha";
        final String betaId = "dev.turboism.plugin.beta";
        installJarAt(home.resolve("plugins/" + alphaId + ".jar"), alphaId, "0.1.0", true, List.of("5.3.03"));
        installJarAt(home.resolve("plugins/" + betaId + ".jar"), betaId, "0.1.0", false, List.of());

        final BuiltArtifact alpha020 =
                buildArtifact(alphaId, "alpha", "0.2.0", "[0.67.0,1.0.0)", true, List.of("5.3.03"));
        final BuiltArtifact alpha030 =
                buildArtifact(alphaId, "alpha", "0.3.0", "[0.67.0,1.0.0)", true, List.of("5.3.04"));
        final BuiltArtifact beta020 = buildArtifact(betaId, "beta", "0.2.0", "[0.67.0,1.0.0)", false, List.of());

        final KeyPair keyPair = generateEd25519KeyPair();
        final byte[] catalogBytes = catalogWithPlugins(
                1L,
                List.of(
                        pluginEntryJson(
                                alphaId,
                                "alpha",
                                "official",
                                List.of(
                                        releaseJson(
                                                "0.2.0",
                                                "stable",
                                                "active",
                                                "[0.67.0,1.0.0)",
                                                true,
                                                List.of("5.3.03"),
                                                List.of(),
                                                alpha020),
                                        releaseJson(
                                                "0.3.0",
                                                "stable",
                                                "active",
                                                "[0.67.0,1.0.0)",
                                                true,
                                                List.of("5.3.03", "5.3.04"),
                                                List.of(),
                                                alpha030))),
                        pluginEntryJson(
                                betaId,
                                "beta",
                                "official",
                                List.of(releaseJson(
                                        "0.2.0",
                                        "stable",
                                        "active",
                                        "[0.67.0,1.0.0)",
                                        false,
                                        List.of(),
                                        List.of(),
                                        beta020)))));
        final byte[] sigBytes = signEnvelope(catalogBytes, keyPair.getPrivate(), TEST_KEY_ID);

        final PluginCatalogClient client = stubClient(
                catalogBytes,
                sigBytes,
                Map.of(
                        URI.create(alpha020.url()),
                        alpha020.bytes(),
                        URI.create(alpha030.url()),
                        alpha030.bytes(),
                        URI.create(beta020.url()),
                        beta020.bytes()));
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler(Clock.systemUTC(), 1, 8);
        final List<String> diagnostics = new ArrayList<>();
        final RuntimePluginAutoUpdater updater = new RuntimePluginAutoUpdater(
                home,
                scheduler,
                settings(false),
                client,
                testVerifier(keyPair),
                Clock.fixed(NOW, ZoneOffset.UTC),
                FrameworkBuildInfo.Channel.STABLE,
                () -> Optional.of("5.3.03"),
                dev.turboism.core.FrameworkBuildInfo.current().apiVersion(),
                Duration.ofDays(1),
                Duration.ofDays(1),
                diagnostics::add);
        try {
            final PluginAutoUpdateControl.Snapshot snapshot =
                    updater.checkForPluginUpdates().toCompletableFuture().get(5, TimeUnit.SECONDS);
            assertEquals(PluginAutoUpdateControl.Status.UPDATES_STAGED, snapshot.status());
            assertEquals(Map.of(alphaId, "0.2.0", betaId, "0.2.0"), snapshot.stagedUpdates());
            assertTrue(diagnostics.contains("PLUGIN_UPDATE_CUBISM_SIDECAR_INCOMPATIBLE"));
        } finally {
            updater.close();
            scheduler.shutdown();
        }
    }

    @Test
    void disablingAutomaticUpdatesCancelsInFlightConcurrentWaveDownloadsWithoutStaging() throws Exception {
        final String p1 = "dev.turboism.plugin.cancel-one";
        final String p2 = "dev.turboism.plugin.cancel-two";
        installJarAt(home.resolve("plugins/" + p1 + ".jar"), p1, "1.0.0", false, List.of());
        installJarAt(home.resolve("plugins/" + p2 + ".jar"), p2, "1.0.0", false, List.of());

        final BuiltArtifact art1 = buildArtifact(p1, "cancel-one", "2.0.0", "[0.67.0,1.0.0)", false, List.of());
        final BuiltArtifact art2 = buildArtifact(p2, "cancel-two", "2.0.0", "[0.67.0,1.0.0)", false, List.of());
        final Map<URI, byte[]> artifacts =
                Map.of(URI.create(art1.url()), art1.bytes(), URI.create(art2.url()), art2.bytes());

        final KeyPair keyPair = generateEd25519KeyPair();
        final byte[] catalogBytes = catalogWithPlugins(
                1L,
                List.of(
                        pluginEntryJson(
                                p1,
                                "cancel-one",
                                "official",
                                List.of(releaseJson(
                                        "2.0.0",
                                        "stable",
                                        "active",
                                        "[0.67.0,1.0.0)",
                                        false,
                                        List.of(),
                                        List.of(),
                                        art1))),
                        pluginEntryJson(
                                p2,
                                "cancel-two",
                                "official",
                                List.of(releaseJson(
                                        "2.0.0",
                                        "stable",
                                        "active",
                                        "[0.67.0,1.0.0)",
                                        false,
                                        List.of(),
                                        List.of(),
                                        art2)))));
        final byte[] sigBytes = signEnvelope(catalogBytes, keyPair.getPrivate(), TEST_KEY_ID);

        final CountDownLatch bothStarted = new CountDownLatch(2);
        final CountDownLatch bothDisconnected = new CountDownLatch(2);
        final AtomicBoolean stageReached = new AtomicBoolean();
        RuntimePluginAutoUpdater.testBeforeStageHook = () -> stageReached.set(true);

        final PluginCatalogClient blockingClient = new PluginCatalogClient(
                PluginCatalogClient.CATALOG_URI, PluginCatalogClient.SIGNATURE_URI, Duration.ofSeconds(10), uri -> {
                    if (PluginCatalogClient.CATALOG_URI.equals(uri)) {
                        return new StubHttpConnection(uri, 200, catalogBytes);
                    }
                    if (PluginCatalogClient.SIGNATURE_URI.equals(uri)) {
                        return new StubHttpConnection(uri, 200, sigBytes);
                    }
                    final byte[] body = artifacts.get(uri);
                    if (body == null) {
                        return new StubHttpConnection(uri, 404, new byte[0]);
                    }
                    final CountDownLatch unblock = new CountDownLatch(1);
                    final AtomicBoolean disconnected = new AtomicBoolean();
                    return new StubHttpConnection(uri, 200, body) {
                        @Override
                        public void disconnect() {
                            if (disconnected.compareAndSet(false, true)) {
                                bothDisconnected.countDown();
                                unblock.countDown();
                            }
                        }

                        @Override
                        public InputStream getInputStream() {
                            bothStarted.countDown();
                            return new InputStream() {
                                @Override
                                public int read() throws IOException {
                                    try {
                                        unblock.await(5, TimeUnit.SECONDS);
                                    } catch (InterruptedException interrupted) {
                                        Thread.currentThread().interrupt();
                                    }
                                    throw new IOException("connection disconnected");
                                }
                            };
                        }
                    };
                });

        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler(Clock.systemUTC(), 1, 8);
        final RuntimePluginAutoUpdater updater = new RuntimePluginAutoUpdater(
                home,
                scheduler,
                settings(false),
                blockingClient,
                testVerifier(keyPair),
                Clock.fixed(NOW, ZoneOffset.UTC),
                FrameworkBuildInfo.Channel.STABLE,
                Optional::empty,
                dev.turboism.core.FrameworkBuildInfo.current().apiVersion(),
                Duration.ZERO,
                Duration.ofDays(1),
                ignored -> {});
        try {
            updater.startPluginAutoUpdater();
            assertTrue(bothStarted.await(5, TimeUnit.SECONDS), "both concurrent downloads must start");

            assertTrue(updater.saveAutomaticPluginUpdatesEnabled(false).saved());
            assertEquals(
                    PluginAutoUpdateControl.Status.DISABLED,
                    updater.pluginUpdateSnapshot().status());
            assertTrue(
                    bothDisconnected.await(5, TimeUnit.SECONDS),
                    "cancelling automatic updates must disconnect active wave downloads");
            assertFalse(stageReached.get(), "cancelled wave must never enter staging");
            assertTrue(
                    new PendingPluginOperations(home).operations().isEmpty(),
                    "cancelled wave must leave pending journal empty");
        } finally {
            RuntimePluginAutoUpdater.testBeforeStageHook = null;
            updater.close();
            scheduler.shutdown();
        }
    }

    private RuntimePluginAutoUpdater updaterFor(
            final BuiltArtifact artifact,
            final String targetVersion,
            final boolean hotReload,
            final List<String> diagnostics,
            final RuntimeScheduler scheduler)
            throws Exception {
        final String pluginId = "dev.turboism.plugin.hotcycle";
        final KeyPair keyPair = generateEd25519KeyPair();
        final byte[] catalogBytes = catalogWithReleases(
                1L,
                pluginId,
                "hotcycle",
                "official",
                List.of(releaseJson(
                        targetVersion,
                        "stable",
                        "active",
                        "[0.67.0,1.0.0)",
                        false,
                        List.of(),
                        List.of(),
                        artifact,
                        hotReload)));
        final byte[] sigBytes = signEnvelope(catalogBytes, keyPair.getPrivate(), TEST_KEY_ID);
        return new RuntimePluginAutoUpdater(
                home,
                scheduler,
                settings(false),
                stubClient(catalogBytes, sigBytes, Map.of(URI.create(artifact.url()), artifact.bytes())),
                testVerifier(keyPair),
                Clock.fixed(NOW, ZoneOffset.UTC),
                FrameworkBuildInfo.Channel.STABLE,
                Optional::empty,
                dev.turboism.core.FrameworkBuildInfo.current().apiVersion(),
                Duration.ofDays(1),
                Duration.ofDays(1),
                diagnostics::add);
    }

    private static LocalPluginRuntime previewRuntime(final Path home) throws IOException {
        final RuntimeScheduler scheduler = new RuntimeScheduler(
                new DefaultWorkBudgetPolicy(),
                new PluginWorkExecutorRegistry(1, 16, ignored -> {}, Clock.systemUTC()),
                ignored -> {});
        final HostSession host = new HostSession(Optional::empty);
        return new LocalPluginRuntime(
                home,
                scheduler,
                host.adapterAccess(),
                new KernelLog(home.resolve("logs/turboism.log")),
                (dev.turboism.internal.core.ShellAdmission) null);
    }

    private static List<Path> stagedPackages(final Path home) throws IOException {
        final Path packages = home.resolve("state/runtime/plugin-management/packages");
        if (!Files.isDirectory(packages)) {
            return List.of();
        }
        try (var files = Files.list(packages)) {
            return files.filter(Files::isRegularFile).toList();
        }
    }

    private byte[] compiledPlugin(final String pluginId, final String version, final boolean failOnInit)
            throws Exception {
        final String packageName = "dev/example/" + pluginId.substring(pluginId.lastIndexOf('.') + 1);
        final String entrypoint =
                "dev.example." + pluginId.substring(pluginId.lastIndexOf('.') + 1) + ".TestEntrypoint";
        final String body = failOnInit
                ? "public void init(PluginContext context) { throw new IllegalStateException(\"broken update\"); }"
                : "public void init(PluginContext context) { }";
        final String source = """
                package dev.example.%s;
                import dev.turboism.sdk.plugin.*;
                public final class TestEntrypoint implements TurboismPlugin {
                    %s
                }
                """.formatted(pluginId.substring(pluginId.lastIndexOf('.') + 1), body);

        final Path sourceFile = home.resolve("compile/" + version + "/" + packageName + "/TestEntrypoint.java");
        final Path classesDir = home.resolve("compile/" + version + "/classes");
        Files.createDirectories(sourceFile.getParent());
        Files.writeString(sourceFile, source, StandardCharsets.UTF_8);
        Files.createDirectories(classesDir);
        final JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        final ByteArrayOutputStream errors = new ByteArrayOutputStream();
        assertEquals(
                0,
                compiler.run(
                        null,
                        null,
                        errors,
                        "-classpath",
                        System.getProperty("java.class.path"),
                        "-d",
                        classesDir.toString(),
                        sourceFile.toString()),
                "compilation failed: " + errors.toString(StandardCharsets.UTF_8));

        final String descriptor = """
                {"format":"turboism.plugin.meta","schemaVersion":3,"id":"%s","name":"Example","version":"%s",
                "description":"Example","entrypoints":["%s"],"turboismApi":"[0.67.0,1.0.0)",
                "authors":[{"name":"Turboism"}],"license":"Project License","website":"https://turboism.dev",
                "resources":[],"i18n":{"baseName":"META-INF/turboism/i18n/messages","locales":[]},
                "dependencies":[],"permissions":[],"capabilities":[],
                "environment":{"requiresCubism":false,"ui":"none"},
                "lifecycle":{"hotReload":true},"category":"integration","tags":["official"]}
                """.formatted(pluginId, version, entrypoint);

        final ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (JarOutputStream jar = new JarOutputStream(out)) {
            putEntry(jar, "META-INF/turboism/plugin.json", descriptor.getBytes(StandardCharsets.UTF_8));
            putEntry(
                    jar,
                    "META-INF/turboism/i18n/messages.properties",
                    "plugin.name=Example\nplugin.description=Example\n".getBytes(StandardCharsets.UTF_8));
            try (var compiled = Files.walk(classesDir)) {
                for (Path file : compiled.filter(Files::isRegularFile).sorted().toList()) {
                    putEntry(jar, classesDir.relativize(file).toString().replace('\\', '/'), Files.readAllBytes(file));
                }
            }
        }
        return out.toByteArray();
    }

    private static BuiltArtifact artifactFor(
            final String pluginId, final String slug, final String version, final byte[] jarBytes) throws Exception {
        final byte[] descriptorBytes;
        try (JarInputStream jar = new JarInputStream(new ByteArrayInputStream(jarBytes))) {
            JarEntry entry = jar.getNextJarEntry();
            byte[] descriptor = null;
            while (entry != null) {
                if ("META-INF/turboism/plugin.json".equals(entry.getName())) {
                    descriptor = jar.readAllBytes();
                    break;
                }
                entry = jar.getNextJarEntry();
            }
            if (descriptor == null) {
                throw new IllegalStateException("compiled plugin jar has no descriptor");
            }
            descriptorBytes = descriptor;
        }
        final String fileName = slug + "-" + version + ".jar";
        final String url = "https://github.com/turboism/turboism-plugin-directory/releases/download/plugin-" + slug
                + "-v" + version + "/" + fileName;
        return new BuiltArtifact(
                fileName, url, jarBytes, sha256Hex(jarBytes), sha256Hex(descriptorBytes), jarBytes.length);
    }

    private static KeyPair generateEd25519KeyPair() throws Exception {
        return KeyPairGenerator.getInstance("Ed25519").generateKeyPair();
    }

    private static PluginCatalogVerifier testVerifier(final KeyPair keyPair) {
        final String pem = "-----BEGIN PUBLIC KEY-----\n"
                + Base64.getEncoder().encodeToString(keyPair.getPublic().getEncoded())
                + "\n-----END PUBLIC KEY-----\n";
        return new PluginCatalogVerifier(
                Map.of(TEST_KEY_ID, new TrustedKey(TEST_KEY_ID, pem, "test", keyPair.getPublic())), false);
    }

    private static byte[] emptyCatalogBytes(final long catalogVersion, final String publishedAt) {
        return ("{\"format\":\"turboism.plugin.catalog\",\"schemaVersion\":2,\"catalogVersion\":"
                        + catalogVersion
                        + ",\"publishedAt\":\""
                        + publishedAt
                        + "\",\"plugins\":[]}")
                .getBytes(StandardCharsets.UTF_8);
    }

    private static byte[] catalogWithReleases(
            final long catalogVersion,
            final String pluginId,
            final String slug,
            final String trust,
            final List<String> releasesJson) {
        return catalogWithPlugins(catalogVersion, List.of(pluginEntryJson(pluginId, slug, trust, releasesJson)));
    }

    private static byte[] catalogWithPlugins(final long catalogVersion, final List<String> pluginsJson) {
        return ("{\"format\":\"turboism.plugin.catalog\",\"schemaVersion\":2,\"catalogVersion\":"
                        + catalogVersion
                        + ",\"publishedAt\":\"2026-10-01T00:00:00Z\",\"plugins\":["
                        + String.join(",", pluginsJson)
                        + "]}")
                .getBytes(StandardCharsets.UTF_8);
    }

    private static String pluginEntryJson(
            final String pluginId, final String slug, final String trust, final List<String> releasesJson) {
        return "{"
                + "\"id\":\"" + pluginId + "\","
                + "\"slug\":\"" + slug + "\","
                + "\"name\":\"Example Official Plugin\","
                + "\"summary\":\"Official summary\","
                + "\"trust\":\"" + trust + "\","
                + "\"author\":\"Turboism Contributors\","
                + "\"license\":\"Project License\","
                + "\"repository\":\"https://github.com/turboism/Turboism\","
                + "\"support\":\"https://github.com/turboism/Turboism/issues\","
                + "\"localizations\":{\"zh-Hans\":{\"name\":\"示例\",\"summary\":\"摘要\"},\"ko\":{\"name\":\"예시\",\"summary\":\"요약\"}},"
                + "\"releases\":[" + String.join(",", releasesJson) + "]"
                + "}";
    }

    private static String releaseJson(
            final String version,
            final String channel,
            final String status,
            final String turboismApi,
            final boolean requiresCubism,
            final List<String> cubismVersions,
            final List<String> dependenciesJson,
            final BuiltArtifact artifact) {
        return releaseJson(
                version,
                channel,
                status,
                turboismApi,
                requiresCubism,
                cubismVersions,
                dependenciesJson,
                artifact,
                false);
    }

    private static String releaseJson(
            final String version,
            final String channel,
            final String status,
            final String turboismApi,
            final boolean requiresCubism,
            final List<String> cubismVersions,
            final List<String> dependenciesJson,
            final BuiltArtifact artifact,
            final boolean hotReload) {
        final String cubismList = cubismVersions.stream()
                .map(v -> "\"" + v + "\"")
                .reduce((a, b) -> a + "," + b)
                .orElse("");
        return "{"
                + "\"version\":\"" + version + "\","
                + "\"channel\":\"" + channel + "\","
                + "\"status\":\"" + status + "\","
                + "\"publishedAt\":\"2026-10-01T00:00:00Z\","
                + "\"category\":\"integration\","
                + "\"tags\":[\"official\"],"
                + "\"turboismApi\":\"" + turboismApi + "\","
                + "\"requiresCubism\":" + requiresCubism + ","
                + "\"hotReload\":" + hotReload + ","
                + "\"cubismVersions\":[" + cubismList + "],"
                + "\"platforms\":[\"windows-x64\"],"
                + "\"dependencies\":[" + String.join(",", dependenciesJson) + "],"
                + "\"permissions\":[],"
                + "\"releaseUrl\":\"https://github.com/turboism/turboism-plugin-directory/releases/tag/plugin-"
                + version + "\","
                + "\"artifact\":{"
                + "\"mediaType\":\"application/java-archive\","
                + "\"fileName\":\"" + artifact.fileName() + "\","
                + "\"url\":\"" + artifact.url() + "\","
                + "\"sha256\":\"" + artifact.sha256() + "\","
                + "\"descriptorSha256\":\"" + artifact.descriptorSha256() + "\","
                + "\"size\":" + artifact.size()
                + "}}";
    }

    private static byte[] signEnvelope(final byte[] catalogBytes, final PrivateKey privateKey, final String keyId)
            throws Exception {
        final Signature signer = Signature.getInstance("Ed25519");
        signer.initSign(privateKey);
        signer.update(catalogBytes);
        final String signatureBase64 = Base64.getEncoder().encodeToString(signer.sign());
        return envelopeBytes(keyId, sha256Hex(catalogBytes), signatureBase64);
    }

    private static byte[] envelopeBytes(final String keyId, final String catalogSha256, final String signatureBase64) {
        return ("{\"format\":\"turboism.plugin.catalog.signature\",\"schemaVersion\":2,\"algorithm\":\"Ed25519\","
                        + "\"keyId\":\"" + keyId + "\","
                        + "\"catalogSha256\":\"" + catalogSha256 + "\","
                        + "\"signature\":\"" + signatureBase64 + "\"}")
                .getBytes(StandardCharsets.UTF_8);
    }

    private static byte[] installJarAt(
            final Path target,
            final String id,
            final String version,
            final boolean requiresCubism,
            final List<String> supportedCubism)
            throws Exception {
        Files.createDirectories(target.getParent());
        final BuiltArtifact built =
                buildArtifact(id, "mod", version, "[0.67.0,1.0.0)", requiresCubism, supportedCubism);
        Files.write(target, built.bytes());
        return built.bytes();
    }

    private static BuiltArtifact buildArtifact(
            final String id,
            final String slug,
            final String version,
            final String turboismApi,
            final boolean requiresCubism,
            final List<String> supportedCubism)
            throws Exception {
        final String entrypoint = "example.Plugin";
        final String descriptor = "{\"format\":\"turboism.plugin.meta\",\"schemaVersion\":3,\"id\":\"" + id
                + "\",\"name\":\"Example\",\"version\":\"" + version + "\",\"description\":\"Example\","
                + "\"entrypoints\":[\"" + entrypoint + "\"],\"turboismApi\":\"" + turboismApi + "\","
                + "\"authors\":[{\"name\":\"Turboism\"}],\"license\":\"Project License\","
                + "\"website\":\"https://turboism.dev\",\"resources\":[],"
                + "\"i18n\":{\"baseName\":\"META-INF/turboism/i18n/messages\",\"locales\":[]},"
                + "\"dependencies\":[],\"permissions\":[],\"capabilities\":[],"
                + "\"environment\":{\"requiresCubism\":" + requiresCubism + ",\"ui\":\"none\"},"
                + "\"category\":\"integration\",\"tags\":[\"official\"]}";
        final byte[] descriptorBytes = descriptor.getBytes(StandardCharsets.UTF_8);
        final ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (JarOutputStream jar = new JarOutputStream(out)) {
            putEntry(jar, "META-INF/turboism/plugin.json", descriptorBytes);
            putEntry(
                    jar,
                    "META-INF/turboism/i18n/messages.properties",
                    "plugin.name=Example\nplugin.description=Example\n".getBytes(StandardCharsets.UTF_8));
            putEntry(jar, entrypoint.replace('.', '/') + ".class", new byte[] {0});
            if (requiresCubism) {
                final String versionsJson = supportedCubism.stream()
                        .map(v -> "\"" + v + "\"")
                        .reduce((a, b) -> a + "," + b)
                        .orElse("");
                final String sidecar = "{\"format\":\"turboism.plugin-cubism-versions/v1\",\"plugin\":\"" + id
                        + "\",\"supportedVersions\":[" + versionsJson + "],\"fullFeatureVersions\":["
                        + versionsJson + "]}";
                putEntry(jar, "META-INF/turboism/cubism-versions.json", sidecar.getBytes(StandardCharsets.UTF_8));
            }
        }
        final byte[] jarBytes = out.toByteArray();
        final String fileName = slug + "-" + version + ".jar";
        final String url = "https://github.com/turboism/turboism-plugin-directory/releases/download/plugin-" + slug
                + "-v" + version + "/" + fileName;
        return new BuiltArtifact(
                fileName, url, jarBytes, sha256Hex(jarBytes), sha256Hex(descriptorBytes), jarBytes.length);
    }

    private static void putEntry(final JarOutputStream jar, final String name, final byte[] bytes) throws IOException {
        jar.putNextEntry(new ZipEntry(name));
        jar.write(bytes);
        jar.closeEntry();
    }

    private static PluginCatalogClient stubClient(
            final byte[] catalogBytes, final byte[] sigBytes, final Map<URI, byte[]> artifacts) {
        return new PluginCatalogClient(
                PluginCatalogClient.CATALOG_URI, PluginCatalogClient.SIGNATURE_URI, Duration.ofSeconds(5), uri -> {
                    if (PluginCatalogClient.CATALOG_URI.equals(uri)) {
                        return new StubHttpConnection(uri, 200, catalogBytes);
                    }
                    if (PluginCatalogClient.SIGNATURE_URI.equals(uri)) {
                        return new StubHttpConnection(uri, 200, sigBytes);
                    }
                    final byte[] artifact = artifacts.get(uri);
                    if (artifact != null) {
                        return new StubHttpConnection(uri, 200, artifact);
                    }
                    return new StubHttpConnection(uri, 404, new byte[0]);
                });
    }

    private static RuntimeSettingsService settings(final boolean safeMode) {
        return new RuntimeSettingsService() {
            private RuntimeSettings value = new RuntimeSettings(safeMode, "INFO", false, false, false);

            @Override
            public RuntimeSettings read() {
                return value;
            }

            @Override
            public RuntimeSettings save(final RuntimeSettings next) {
                value = next;
                return value;
            }

            @Override
            public DockCleanupResult cleanEmptyDocks() {
                return new DockCleanupResult("done");
            }
        };
    }

    private static String sha256Hex(final byte[] bytes) throws Exception {
        return Stubs.sha256Hex(bytes);
    }

    private record BuiltArtifact(
            String fileName, String url, byte[] bytes, String sha256, String descriptorSha256, long size) {}

    private static class StubHttpConnection extends HttpURLConnection {
        private final int status;
        private final byte[] body;
        private final Map<String, String> requestHeaders = new LinkedHashMap<>();
        private final Map<String, String> responseHeaders = new LinkedHashMap<>();
        private long contentLength;

        private StubHttpConnection(final URI uri, final int status, final byte[] body) throws IOException {
            super(uri.toURL());
            this.status = status;
            this.body = body;
            this.contentLength = body.length;
        }

        @Override
        public void setRequestProperty(final String key, final String value) {
            requestHeaders.put(key, value);
        }

        @Override
        public String getHeaderField(final String name) {
            for (Map.Entry<String, String> entry : responseHeaders.entrySet()) {
                if (entry.getKey().equalsIgnoreCase(name)) {
                    return entry.getValue();
                }
            }
            return null;
        }

        @Override
        public long getContentLengthLong() {
            return contentLength;
        }

        @Override
        public int getResponseCode() {
            return status;
        }

        @Override
        public InputStream getInputStream() {
            return new ByteArrayInputStream(body);
        }

        @Override
        public InputStream getErrorStream() {
            return new ByteArrayInputStream(body);
        }

        @Override
        public void disconnect() {}

        @Override
        public boolean usingProxy() {
            return false;
        }

        @Override
        public void connect() {}
    }
}
