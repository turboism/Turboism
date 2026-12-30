package dev.turboism.gradle.internal.boundary;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import org.gradle.api.GradleException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Unit tests for {@link StrictJsonParser} and {@link BoundaryConfigLoader}. */
class BoundaryConfigLoaderTest {

    @Test
    void loadsActualRepositoryBoundaryConfigurationsWithZeroWaivers() {
        Path repoRoot = Path.of("..").toAbsolutePath().normalize();
        Path boundariesDir = repoRoot.resolve("gradle/boundaries");

        BoundaryConfigLoader.RatchetsConfig ratchets =
                BoundaryConfigLoader.loadRatchets(boundariesDir.resolve("ratchets.json"), Set.of());
        assertEquals(1, ratchets.schemaVersion());
        assertEquals(1000, ratchets.defaultMaxFileLines());
        assertEquals(36, ratchets.runtimeTopPackages().size());
        assertEquals(6, ratchets.moduleRatchets().size());
        assertEquals(50, ratchets.deployablePlugins().size());
        assertEquals(4, ratchets.sharedPluginLibraries().size());
        long totalRuntimeLegacy = ratchets.runtimeTopPackages().values().stream()
                .mapToLong(r -> r.legacyFileLimits().size())
                .sum();
        assertTrue(totalRuntimeLegacy > 0);
        assertTrue(ratchets.moduleRatchets().containsKey(":sdk"));
        assertEquals(5, ratchets.moduleRatchets().get(":sdk").legacyFileLimits().size());
        assertTrue(ratchets.moduleRatchets().containsKey(":core-contract"));
        assertTrue(ratchets.moduleRatchets().containsKey(":persistence-core"));
        assertTrue(ratchets.moduleRatchets().containsKey(":compatibility-policy"));
        assertTrue(ratchets.moduleRatchets().containsKey(":event-processor"));
        assertEquals(1, ratchets.packageCycleBaselines().size());
        assertTrue(!ratchets.packageCycleBaselines().containsKey(":bootstrap"));
        assertEquals(1, ratchets.packageCycleBaselines().get(":sdk").size());
        assertEquals(1, ratchets.packageEdgeRatchets().size());
        assertEquals(3, ratchets.packageEdgeRatchets().get(":sdk").size());
        assertEquals(
                Integer.valueOf(26),
                ratchets.packageEdgeRatchets()
                        .get(":sdk")
                        .get("dev.turboism.sdk.cubism")
                        .maxOutgoing());
        assertEquals(
                Integer.valueOf(12),
                ratchets.packageEdgeRatchets()
                        .get(":sdk")
                        .get("dev.turboism.sdk.cubism")
                        .maxIncoming());
        assertEquals(
                Integer.valueOf(15),
                ratchets.packageEdgeRatchets()
                        .get(":sdk")
                        .get("dev.turboism.sdk.cubism.model")
                        .maxOutgoing());
        assertEquals(
                Integer.valueOf(23),
                ratchets.packageEdgeRatchets()
                        .get(":sdk")
                        .get("dev.turboism.sdk.cubism.model")
                        .maxIncoming());
        assertEquals(
                Integer.valueOf(51),
                ratchets.packageEdgeRatchets()
                        .get(":sdk")
                        .get("dev.turboism.sdk.plugin")
                        .maxOutgoing());
        assertEquals(
                Integer.valueOf(37),
                ratchets.packageEdgeRatchets()
                        .get(":sdk")
                        .get("dev.turboism.sdk.plugin")
                        .maxIncoming());
        assertEquals(1000, ratchets.deployablePlugins().get(":plugins:acp").maxFileLines());
        assertTrue(ratchets.deployablePlugins()
                .get(":plugins:acp")
                .legacyFileLimits()
                .isEmpty());
        assertTrue(!ratchets.deployablePlugins()
                .get(":plugins:mcp")
                .legacyFileLimits()
                .isEmpty());
        assertTrue(ratchets.sharedPluginLibraries()
                .get(":plugins:shared:declarative-mesh")
                .legacyFileLimits()
                .isEmpty());
        assertTrue(ratchets.directoryRatchets().stream()
                .anyMatch(r -> "mcpDomainRoot".equals(r.id())
                        && Integer.valueOf(3).equals(r.maxFiles())
                        && Integer.valueOf(1500).equals(r.maxFileLines())));
        assertTrue(ratchets.directoryRatchets().stream()
                .anyMatch(r -> "pluginHighDensityAcpUi".equals(r.id())
                        && Integer.valueOf(40).equals(r.maxFiles())));
        assertTrue(ratchets.directoryRatchets().stream().noneMatch(r -> "cubismSubPackages".equals(r.id())));
        assertTrue(ratchets.directoryRatchets().stream()
                .anyMatch(r -> "runtimeHighDensityCubismEditorTimeline".equals(r.id())
                        && Integer.valueOf(41).equals(r.maxFiles())));
        assertTrue(ratchets.directoryRatchets().stream()
                .anyMatch(r -> "sdkHighDensityCubismModel".equals(r.id())
                        && Integer.valueOf(262).equals(r.maxFiles())));
        assertTrue(ratchets.directoryRatchets().stream()
                .anyMatch(r -> "cubismHighDensityMesh".equals(r.id())
                        && Integer.valueOf(59).equals(r.maxFiles())));
        assertTrue(ratchets.directoryRatchets().stream()
                .anyMatch(r -> "bootstrapInstaller".equals(r.id())
                        && Integer.valueOf(71).equals(r.maxFiles())));
        assertTrue(ratchets.directoryRatchets().stream()
                .anyMatch(r -> "bootstrapContributor".equals(r.id())
                        && Integer.valueOf(47).equals(r.maxFiles())));

        BoundaryConfigLoader.RuntimeRulesConfig runtimeRules =
                BoundaryConfigLoader.loadRuntimeRules(boundariesDir.resolve("runtime-rules.json"), Set.of());
        assertEquals(1, runtimeRules.schemaVersion());
        assertEquals(36, runtimeRules.classifiedTopPackages().size());
        assertTrue(runtimeRules.packageWaivers().isEmpty());
        assertTrue(runtimeRules.subPackageWaivers().isEmpty());
        assertEquals(2, runtimeRules.kernelModules().size());

        BoundaryConfigLoader.PluginRulesConfig pluginRules =
                BoundaryConfigLoader.loadPluginRules(boundariesDir.resolve("plugin-rules.json"), Set.of());
        assertEquals(1, pluginRules.schemaVersion());
        assertEquals(30, pluginRules.subPackageSpecs().size());
        assertTrue(pluginRules
                .subPackageSpecs()
                .get(":plugins:mcp")
                .nestedPackages()
                .containsKey("domain"));
        assertTrue(pluginRules
                .subPackageSpecs()
                .get(":plugins:acp")
                .nestedPackages()
                .containsKey("ui"));
        assertTrue(pluginRules.subPackageWaivers().isEmpty());
        assertTrue(pluginRules.permissionAuditWaivers().isEmpty());
    }

    @Test
    void rejectsDuplicateJsonKeys(@TempDir Path tempDir) throws IOException {
        Path file = tempDir.resolve("ratchets.json");
        Files.writeString(file, "{\"schemaVersion\": 1, \"schemaVersion\": 1}", StandardCharsets.UTF_8);
        GradleException ex =
                assertThrows(GradleException.class, () -> BoundaryConfigLoader.loadRatchets(file, Set.of()));
        assertTrue(ex.getMessage().contains("duplicate JSON object key 'schemaVersion'"));
    }

    @Test
    void rejectsMissingRequiredFieldAndUnknownField(@TempDir Path tempDir) throws IOException {
        Path missing = tempDir.resolve("missing.json");
        Files.writeString(missing, "{\"schemaVersion\": 1}", StandardCharsets.UTF_8);
        GradleException missingEx =
                assertThrows(GradleException.class, () -> BoundaryConfigLoader.loadRatchets(missing, Set.of()));
        assertTrue(missingEx.getMessage().contains("missing required field"));

        Path unknown = tempDir.resolve("unknown.json");
        Files.writeString(
                unknown,
                "{"
                        + "\"schemaVersion\": 1,"
                        + "\"defaultMaxFileLines\": 1000,"
                        + "\"directoryRatchets\": [],"
                        + "\"runtimeTopPackages\": {\"core\": 1000},"
                        + "\"deployablePlugins\": {\":plugins:demo\": 1000},"
                        + "\"sharedPluginLibraries\": {\":plugins:shared:io-utils\": 1000},"
                        + "\"unexpected\": true"
                        + "}",
                StandardCharsets.UTF_8);
        GradleException unknownEx =
                assertThrows(GradleException.class, () -> BoundaryConfigLoader.loadRatchets(unknown, Set.of()));
        assertTrue(unknownEx.getMessage().contains("unknown field 'unexpected'"));
    }

    @Test
    void rejectsNonPositiveRatchetLimitsAndUnknownProjectPaths(@TempDir Path tempDir) throws IOException {
        Path zeroLimit = tempDir.resolve("zero.json");
        Files.writeString(
                zeroLimit,
                "{"
                        + "\"schemaVersion\": 1,"
                        + "\"defaultMaxFileLines\": 1000,"
                        + "\"directoryRatchets\": [],"
                        + "\"runtimeTopPackages\": {\"core\": 0},"
                        + "\"deployablePlugins\": {\":plugins:demo\": 1000},"
                        + "\"sharedPluginLibraries\": {\":plugins:shared:io-utils\": 1000}"
                        + "}",
                StandardCharsets.UTF_8);
        GradleException zeroEx =
                assertThrows(GradleException.class, () -> BoundaryConfigLoader.loadRatchets(zeroLimit, Set.of()));
        assertTrue(zeroEx.getMessage().contains("expected positive integer"));

        Path unknownProject = tempDir.resolve("unknown-project.json");
        Files.writeString(
                unknownProject,
                "{"
                        + "\"schemaVersion\": 1,"
                        + "\"defaultMaxFileLines\": 1000,"
                        + "\"directoryRatchets\": [],"
                        + "\"runtimeTopPackages\": {\"core\": 1000},"
                        + "\"deployablePlugins\": {\":plugins:ghost\": 1000},"
                        + "\"sharedPluginLibraries\": {\":plugins:shared:io-utils\": 1000}"
                        + "}",
                StandardCharsets.UTF_8);
        GradleException projEx = assertThrows(
                GradleException.class,
                () -> BoundaryConfigLoader.loadRatchets(unknownProject, Set.of(":plugins:demo")));
        assertTrue(projEx.getMessage().contains("unknown Gradle project ':plugins:ghost'"));
    }

    @Test
    void rejectsUnsupportedSchemaVersionAndTrailingGarbage(@TempDir Path tempDir) throws IOException {
        Path badVersion = tempDir.resolve("bad-version.json");
        Files.writeString(
                badVersion,
                "{"
                        + "\"schemaVersion\": 99,"
                        + "\"defaultMaxFileLines\": 1000,"
                        + "\"directoryRatchets\": [],"
                        + "\"runtimeTopPackages\": {\"core\": 1000},"
                        + "\"deployablePlugins\": {\":plugins:demo\": 1000},"
                        + "\"sharedPluginLibraries\": {\":plugins:shared:io-utils\": 1000}"
                        + "}",
                StandardCharsets.UTF_8);
        GradleException versionEx =
                assertThrows(GradleException.class, () -> BoundaryConfigLoader.loadRatchets(badVersion, Set.of()));
        assertTrue(versionEx.getMessage().contains("unsupported schemaVersion 99"));

        GradleException trailingEx = assertThrows(
                GradleException.class, () -> StrictJsonParser.parseObject("{\"a\":1} trailing", "fixture.json"));
        assertTrue(trailingEx.getMessage().contains("unexpected trailing content"));
    }

    @Test
    void rejectsLegacyFileLimitNotExceedingDefaultMaxFileLines(@TempDir Path tempDir) throws IOException {
        Path lowLegacy = tempDir.resolve("low-legacy.json");
        Files.writeString(
                lowLegacy,
                "{"
                        + "\"schemaVersion\": 1,"
                        + "\"defaultMaxFileLines\": 1000,"
                        + "\"directoryRatchets\": [],"
                        + "\"runtimeTopPackages\": {\"ui\": {\"legacyFileLimits\": {\"Small.java\": 1000}}},"
                        + "\"deployablePlugins\": {\":plugins:demo\": 1000},"
                        + "\"sharedPluginLibraries\": {\":plugins:shared:io-utils\": 1000}"
                        + "}",
                StandardCharsets.UTF_8);
        GradleException ex =
                assertThrows(GradleException.class, () -> BoundaryConfigLoader.loadRatchets(lowLegacy, Set.of()));
        assertTrue(ex.getMessage().contains("must exceed maxFileLines (1000)"));
    }

    @Test
    void rejectsInvalidPluginLegacyLimitAndInvalidSharedLibraryPath(@TempDir Path tempDir) throws IOException {
        Path badLegacy = tempDir.resolve("bad-legacy.json");
        Files.writeString(
                badLegacy,
                "{"
                        + "\"schemaVersion\": 1,"
                        + "\"defaultMaxFileLines\": 1000,"
                        + "\"directoryRatchets\": [],"
                        + "\"runtimeTopPackages\": {\"core\": 1000},"
                        + "\"deployablePlugins\": {\":plugins:demo\": {\"maxFileLines\": 1000, \"legacyFileLimits\": {\"A.java\": 999}}},"
                        + "\"sharedPluginLibraries\": {\":plugins:shared:io-utils\": 1000}"
                        + "}",
                StandardCharsets.UTF_8);
        GradleException legacyEx =
                assertThrows(GradleException.class, () -> BoundaryConfigLoader.loadRatchets(badLegacy, Set.of()));
        assertTrue(legacyEx.getMessage().contains("must exceed maxFileLines (1000)"));

        Path badShared = tempDir.resolve("bad-shared.json");
        Files.writeString(
                badShared,
                "{"
                        + "\"schemaVersion\": 1,"
                        + "\"defaultMaxFileLines\": 1000,"
                        + "\"directoryRatchets\": [],"
                        + "\"runtimeTopPackages\": {\"core\": 1000},"
                        + "\"deployablePlugins\": {\":plugins:demo\": 1000},"
                        + "\"sharedPluginLibraries\": {\":plugins:not-shared\": 1000}"
                        + "}",
                StandardCharsets.UTF_8);
        GradleException sharedEx =
                assertThrows(GradleException.class, () -> BoundaryConfigLoader.loadRatchets(badShared, Set.of()));
        assertTrue(sharedEx.getMessage().contains("invalid shared plugin library path ':plugins:not-shared'"));
    }

    @Test
    void rejectsMalformedPackageCycleBaselines(@TempDir Path tempDir) throws IOException {
        Path tooSmall = tempDir.resolve("small-cycle.json");
        Files.writeString(
                tooSmall,
                "{"
                        + "\"schemaVersion\": 1,"
                        + "\"defaultMaxFileLines\": 1000,"
                        + "\"directoryRatchets\": [],"
                        + "\"runtimeTopPackages\": {\"core\": 1000},"
                        + "\"packageCycleBaselines\": {\":bootstrap\": [[\"dev.turboism.bootstrap\"]]},"
                        + "\"deployablePlugins\": {\":plugins:demo\": 1000},"
                        + "\"sharedPluginLibraries\": {\":plugins:shared:io-utils\": 1000}"
                        + "}",
                StandardCharsets.UTF_8);
        GradleException smallEx =
                assertThrows(GradleException.class, () -> BoundaryConfigLoader.loadRatchets(tooSmall, Set.of()));
        assertTrue(smallEx.getMessage().contains("must contain at least 2 packages"));

        Path overlapping = tempDir.resolve("overlapping-cycle.json");
        Files.writeString(
                overlapping,
                "{"
                        + "\"schemaVersion\": 1,"
                        + "\"defaultMaxFileLines\": 1000,"
                        + "\"directoryRatchets\": [],"
                        + "\"runtimeTopPackages\": {\"core\": 1000},"
                        + "\"packageCycleBaselines\": {\":bootstrap\": ["
                        + "[\"dev.turboism.a\", \"dev.turboism.b\"],"
                        + "[\"dev.turboism.b\", \"dev.turboism.c\"]"
                        + "]},"
                        + "\"deployablePlugins\": {\":plugins:demo\": 1000},"
                        + "\"sharedPluginLibraries\": {\":plugins:shared:io-utils\": 1000}"
                        + "}",
                StandardCharsets.UTF_8);
        GradleException overlapEx =
                assertThrows(GradleException.class, () -> BoundaryConfigLoader.loadRatchets(overlapping, Set.of()));
        assertTrue(overlapEx.getMessage().contains("appears in multiple baseline cycles"));
    }

    @Test
    void parsesAndValidatesDirectoryRatchetFileExtensions(@TempDir Path tempDir) throws IOException {
        Path valid = tempDir.resolve("valid-extensions.json");
        Files.writeString(
                valid,
                "{"
                        + "\"schemaVersion\": 1,"
                        + "\"defaultMaxFileLines\": 1000,"
                        + "\"directoryRatchets\": [{"
                        + "\"id\": \"gradleScripts\","
                        + "\"label\": \"Gradle build script\","
                        + "\"directory\": \"gradle\","
                        + "\"scope\": \"recursive\","
                        + "\"maxFileLines\": 1000,"
                        + "\"lineCountGuidance\": \"extract to buildSrc\","
                        + "\"fileExtensions\": [\".gradle.kts\"]"
                        + "}],"
                        + "\"runtimeTopPackages\": {\"core\": 1000},"
                        + "\"deployablePlugins\": {\":plugins:demo\": 1000},"
                        + "\"sharedPluginLibraries\": {\":plugins:shared:io-utils\": 1000}"
                        + "}",
                StandardCharsets.UTF_8);
        BoundaryConfigLoader.RatchetsConfig parsed = BoundaryConfigLoader.loadRatchets(valid, Set.of());
        assertEquals(Set.of(".gradle.kts"), parsed.directoryRatchets().get(0).fileExtensions());

        Path invalid = tempDir.resolve("invalid-extensions.json");
        Files.writeString(
                invalid,
                "{"
                        + "\"schemaVersion\": 1,"
                        + "\"defaultMaxFileLines\": 1000,"
                        + "\"directoryRatchets\": [{"
                        + "\"id\": \"gradleScripts\","
                        + "\"label\": \"Gradle build script\","
                        + "\"directory\": \"gradle\","
                        + "\"scope\": \"recursive\","
                        + "\"maxFileLines\": 1000,"
                        + "\"lineCountGuidance\": \"extract to buildSrc\","
                        + "\"fileExtensions\": [\"kts\"]"
                        + "}],"
                        + "\"runtimeTopPackages\": {\"core\": 1000},"
                        + "\"deployablePlugins\": {\":plugins:demo\": 1000},"
                        + "\"sharedPluginLibraries\": {\":plugins:shared:io-utils\": 1000}"
                        + "}",
                StandardCharsets.UTF_8);
        GradleException invalidEx =
                assertThrows(GradleException.class, () -> BoundaryConfigLoader.loadRatchets(invalid, Set.of()));
        assertTrue(invalidEx.getMessage().contains("invalid file extension 'kts'"));
    }

    @Test
    void rejectsMalformedPackageEdgeRatchets(@TempDir Path tempDir) throws IOException {
        Path emptyLimit = tempDir.resolve("empty-edge-limit.json");
        Files.writeString(
                emptyLimit,
                "{"
                        + "\"schemaVersion\": 1,"
                        + "\"defaultMaxFileLines\": 1000,"
                        + "\"directoryRatchets\": [],"
                        + "\"runtimeTopPackages\": {\"core\": 1000},"
                        + "\"packageEdgeRatchets\": {\":sdk\": {\"dev.turboism.sdk.plugin\": {}}},"
                        + "\"deployablePlugins\": {\":plugins:demo\": 1000},"
                        + "\"sharedPluginLibraries\": {\":plugins:shared:io-utils\": 1000}"
                        + "}",
                StandardCharsets.UTF_8);
        GradleException emptyEx =
                assertThrows(GradleException.class, () -> BoundaryConfigLoader.loadRatchets(emptyLimit, Set.of()));
        assertTrue(emptyEx.getMessage().contains("must specify at least one of 'maxOutgoing' or 'maxIncoming'"));

        Path negativeLimit = tempDir.resolve("negative-edge-limit.json");
        Files.writeString(
                negativeLimit,
                "{"
                        + "\"schemaVersion\": 1,"
                        + "\"defaultMaxFileLines\": 1000,"
                        + "\"directoryRatchets\": [],"
                        + "\"runtimeTopPackages\": {\"core\": 1000},"
                        + "\"packageEdgeRatchets\": {\":sdk\": {\"dev.turboism.sdk.plugin\": {\"maxOutgoing\": -1}}},"
                        + "\"deployablePlugins\": {\":plugins:demo\": 1000},"
                        + "\"sharedPluginLibraries\": {\":plugins:shared:io-utils\": 1000}"
                        + "}",
                StandardCharsets.UTF_8);
        GradleException negEx =
                assertThrows(GradleException.class, () -> BoundaryConfigLoader.loadRatchets(negativeLimit, Set.of()));
        assertTrue(negEx.getMessage().contains("expected non-negative integer"));
    }
}
