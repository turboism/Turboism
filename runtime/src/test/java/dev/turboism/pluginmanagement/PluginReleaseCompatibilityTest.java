package dev.turboism.pluginmanagement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.core.FrameworkBuildInfo;
import dev.turboism.core.version.PluginVersion;
import dev.turboism.pluginmanagement.PluginCatalog.CatalogArtifact;
import dev.turboism.pluginmanagement.PluginCatalog.CatalogDependency;
import dev.turboism.pluginmanagement.PluginCatalog.CatalogPermission;
import dev.turboism.pluginmanagement.PluginCatalog.CatalogRelease;
import dev.turboism.pluginmanagement.PluginCatalogVerifier.TrustedKey;
import dev.turboism.pluginmanagement.PluginReleaseCompatibility.Rejection;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.MessageDigest;
import java.security.Signature;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Regression coverage for the single compatibility gate shared by the market and the updater. */
class PluginReleaseCompatibilityTest {

    private static final PluginVersion RUNTIME_API = PluginVersion.parse("0.68.0");

    private static CatalogRelease release(final String apiRange, final String channel, final List<String> platforms) {
        return new CatalogRelease(
                "1.0.0",
                channel,
                CatalogRelease.STATUS_ACTIVE,
                Instant.parse("2026-10-13T10:00:00Z"),
                "workflow",
                List.of("test"),
                apiRange,
                false,
                List.of(),
                platforms,
                List.of(),
                List.of(new CatalogPermission("turboism.file.read", "application", "Reads files")),
                "https://github.com/turboism/test/releases/tag/v1.0.0",
                Optional.empty(),
                new CatalogArtifact(
                        "application/java-archive",
                        "test-1.0.0.jar",
                        "https://github.com/turboism/test/releases/download/v1.0.0/test-1.0.0.jar",
                        "0".repeat(64),
                        "1".repeat(64),
                        1024L));
    }

    private static CatalogRelease withDependency(final CatalogDependency dependency) {
        final CatalogRelease base = release("[0.68.0,1.0.0)", CatalogRelease.CHANNEL_STABLE, List.of("windows-x64"));
        return new CatalogRelease(
                base.version(),
                base.channel(),
                base.status(),
                base.publishedAt(),
                base.category(),
                base.tags(),
                base.turboismApi(),
                base.requiresCubism(),
                base.cubismVersions(),
                base.platforms(),
                List.of(dependency),
                base.permissions(),
                base.releaseUrl(),
                base.sourceRevision(),
                base.artifact());
    }

    @Test
    void stableInstallationRejectsPreviewRelease() {
        final var verdict = PluginReleaseCompatibility.evaluate(
                release("[0.68.0,1.0.0)", CatalogRelease.CHANNEL_PREVIEW, List.of("windows-x64")),
                RUNTIME_API,
                FrameworkBuildInfo.Channel.STABLE,
                Optional.empty());

        assertFalse(verdict.compatible());
        assertEquals(Optional.of(Rejection.CHANNEL), verdict.rejection());
    }

    @Test
    void betaInstallationAcceptsPreviewRelease() {
        final var verdict = PluginReleaseCompatibility.evaluate(
                release("[0.68.0,1.0.0)", CatalogRelease.CHANNEL_PREVIEW, List.of("windows-x64")),
                RUNTIME_API,
                FrameworkBuildInfo.Channel.BETA,
                Optional.empty());

        assertTrue(verdict.compatible(), verdict.detail().orElse(""));
    }

    @Test
    void releaseWithoutCurrentPlatformIsRejected() {
        final var verdict = PluginReleaseCompatibility.evaluate(
                release("[0.68.0,1.0.0)", CatalogRelease.CHANNEL_STABLE, List.of("linux-x64")),
                RUNTIME_API,
                FrameworkBuildInfo.Channel.STABLE,
                Optional.empty());

        assertFalse(verdict.compatible());
        assertEquals(Optional.of(Rejection.PLATFORM), verdict.rejection());
    }

    @Test
    void requiredDependencyOutsideRangeIsRejected() {
        final CatalogDependency dependency = new CatalogDependency(
                "dev.turboism.plugin.mcp", "[0.2.0,1.0.0)", CatalogDependency.TYPE_REQUIRED, "after", Optional.empty());
        final var verdict = PluginReleaseCompatibility.evaluateDependencies(
                withDependency(dependency), Map.of("dev.turboism.plugin.mcp", PluginVersion.parse("0.1.0")));

        assertFalse(verdict.compatible());
        assertEquals(Optional.of(Rejection.DEPENDENCY), verdict.rejection());
    }

    @Test
    void missingRequiredDependencyIsRejected() {
        final CatalogDependency dependency = new CatalogDependency(
                "dev.turboism.plugin.mcp", "[0.1.0,1.0.0)", CatalogDependency.TYPE_REQUIRED, "after", Optional.empty());
        final var verdict = PluginReleaseCompatibility.evaluateDependencies(withDependency(dependency), Map.of());

        assertFalse(verdict.compatible());
        assertEquals(Optional.of(Rejection.DEPENDENCY), verdict.rejection());
    }

    @Test
    void optionalDependencyIsNotRequired() {
        final CatalogDependency dependency = new CatalogDependency(
                "dev.turboism.plugin.mcp", "[0.1.0,1.0.0)", CatalogDependency.TYPE_OPTIONAL, "after", Optional.empty());
        final var verdict = PluginReleaseCompatibility.evaluateDependencies(withDependency(dependency), Map.of());

        assertTrue(verdict.compatible(), verdict.detail().orElse(""));
    }

    @Test
    void incompatibleRequiresPythonIsRejectedWhenHomeProvided(@TempDir final Path home) {
        final CatalogRelease base = release(
                "[0.68.0,1.0.0)", CatalogRelease.CHANNEL_STABLE, List.of("windows-x64", "macos-arm64", "linux-x64"));
        final CatalogRelease incompatible = new CatalogRelease(
                base.version(),
                base.channel(),
                base.status(),
                base.publishedAt(),
                base.category(),
                base.tags(),
                base.turboismApi(),
                base.requiresCubism(),
                base.cubismVersions(),
                base.platforms(),
                base.dependencies(),
                base.permissions(),
                base.releaseUrl(),
                base.sourceRevision(),
                base.artifact(),
                false,
                CatalogRelease.RUNTIME_PYTHON,
                Optional.of(">=99.0"));

        final var verdict = PluginReleaseCompatibility.evaluate(
                incompatible, RUNTIME_API, FrameworkBuildInfo.Channel.STABLE, Optional.empty(), home);
        assertFalse(verdict.compatible());
        assertEquals(Optional.of(Rejection.PYTHON_VERSION), verdict.rejection());

        final CatalogRelease compatible = new CatalogRelease(
                base.version(),
                base.channel(),
                base.status(),
                base.publishedAt(),
                base.category(),
                base.tags(),
                base.turboismApi(),
                base.requiresCubism(),
                base.cubismVersions(),
                base.platforms(),
                base.dependencies(),
                base.permissions(),
                base.releaseUrl(),
                base.sourceRevision(),
                base.artifact(),
                false,
                CatalogRelease.RUNTIME_PYTHON,
                Optional.of(">=3.10"));
        final var okVerdict = PluginReleaseCompatibility.evaluate(
                compatible, RUNTIME_API, FrameworkBuildInfo.Channel.STABLE, Optional.empty(), home);
        assertTrue(okVerdict.compatible(), okVerdict.detail().orElse(""));
    }

    @Test
    void catalogVerifierAcceptsValidRequiresPythonAllowsOmittedAndRejectsInvalid() throws Exception {
        final KeyPair kp = KeyPairGenerator.getInstance("Ed25519").generateKeyPair();
        final String keyId = "test-key-v1";
        final String pem = "-----BEGIN PUBLIC KEY-----\n"
                + Base64.getEncoder().encodeToString(kp.getPublic().getEncoded())
                + "\n-----END PUBLIC KEY-----\n";
        final PluginCatalogVerifier verifier =
                new PluginCatalogVerifier(Map.of(keyId, new TrustedKey(keyId, pem, "test", kp.getPublic())), false);

        // 1. Valid requiresPython
        final byte[] withValid = signedCatalogJson(">=3.10,<3.14");
        final PluginCatalog parsedValid = verifier.verify(withValid, signCatalog(withValid, kp, keyId));
        assertEquals(
                Optional.of(">=3.10,<3.14"),
                parsedValid.plugins().get(0).releases().get(0).requiresPython());

        // 2. Omitted requiresPython (backward compatible)
        final byte[] withoutField = signedCatalogJson(null);
        final PluginCatalog parsedOmitted = verifier.verify(withoutField, signCatalog(withoutField, kp, keyId));
        assertEquals(
                Optional.empty(),
                parsedOmitted.plugins().get(0).releases().get(0).requiresPython());

        // 3. Invalid PEP 440 requiresPython -> rejected
        final byte[] withInvalid = signedCatalogJson("not-a-valid-spec");
        assertThrows(
                PluginCatalogVerifier.PluginCatalogVerificationException.class,
                () -> verifier.verify(withInvalid, signCatalog(withInvalid, kp, keyId)));
    }

    private static byte[] signedCatalogJson(final String requiresPython) {
        final String field =
                requiresPython == null ? "" : "\n          \"requiresPython\": \"%s\",".formatted(requiresPython);
        final String json = """
                {
                  "format": "turboism.plugin.catalog",
                  "schemaVersion": 2,
                  "catalogVersion": 2,
                  "publishedAt": "2026-10-01T00:00:00Z",
                  "plugins": [
                    {
                      "id": "dev.turboism.plugin.pydemo",
                      "slug": "pydemo",
                      "name": "Py Demo",
                      "summary": "Python demo plugin",
                      "trust": "official",
                      "author": "Turboism",
                      "license": "MIT",
                      "repository": "https://github.com/turboism/pydemo",
                      "support": "https://github.com/turboism/pydemo/issues",
                      "localizations": {},
                      "releases": [
                        {
                          "version": "1.0.0",
                          "channel": "stable",
                          "status": "active",
                          "publishedAt": "2026-10-01T00:00:00Z",
                          "category": "workflow",
                          "tags": ["python"],
                          "turboismApi": "[0.68.0,1.0.0)",%s
                          "requiresCubism": false,
                          "cubismVersions": [],
                          "platforms": ["windows-x64"],
                          "dependencies": [],
                          "permissions": [],
                          "releaseUrl": "https://github.com/turboism/pydemo/releases/tag/v1.0.0",
                          "artifact": {
                            "mediaType": "application/zip",
                            "fileName": "pydemo-1.0.0.zip",
                            "url": "https://github.com/turboism/pydemo/releases/download/v1.0.0/pydemo-1.0.0.zip",
                            "sha256": "%s",
                            "descriptorSha256": "%s",
                            "size": 1024
                          }
                        }
                      ]
                    }
                  ]
                }
                """.formatted(field, "a".repeat(64), "b".repeat(64));
        return json.getBytes(StandardCharsets.UTF_8);
    }

    private static byte[] signCatalog(final byte[] catalogBytes, final KeyPair kp, final String keyId)
            throws Exception {
        final String sha =
                HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(catalogBytes));
        final Signature sig = Signature.getInstance("Ed25519");
        sig.initSign(kp.getPrivate());
        sig.update(catalogBytes);
        final String sigB64 = Base64.getEncoder().encodeToString(sig.sign());
        final String env = """
                {
                  "format": "turboism.plugin.catalog.signature",
                  "schemaVersion": 2,
                  "algorithm": "Ed25519",
                  "keyId": "%s",
                  "catalogSha256": "%s",
                  "signature": "%s"
                }
                """.formatted(keyId, sha, sigB64);
        return env.getBytes(StandardCharsets.UTF_8);
    }
}
