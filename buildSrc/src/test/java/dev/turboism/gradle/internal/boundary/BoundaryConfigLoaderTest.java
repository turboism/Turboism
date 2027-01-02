package dev.turboism.gradle.internal.boundary;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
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
        assertEquals(BoundaryConfigLoader.SUPPORTED_SCHEMA_VERSION, ratchets.schemaVersion());
        assertEquals(1000, ratchets.defaultMaxFileLines());
        assertFalse(ratchets.runtimeTopPackages().isEmpty());
        assertFalse(ratchets.moduleRatchets().isEmpty());
        assertFalse(ratchets.deployablePlugins().isEmpty());
        assertFalse(ratchets.sharedPluginLibraries().isEmpty());
        assertFalse(ratchets.directoryRatchets().isEmpty());
        assertTrue(ratchets.moduleRatchets().containsKey(":sdk"));
        assertTrue(ratchets.moduleRatchets().containsKey(":core-contract"));
        assertTrue(ratchets.moduleRatchets().containsKey(":persistence-core"));
        assertTrue(ratchets.moduleRatchets().containsKey(":compatibility-policy"));
        assertTrue(ratchets.moduleRatchets().containsKey(":event-processor"));
        assertTrue(ratchets.deployablePlugins().containsKey(":plugins:acp"));
        assertTrue(ratchets.sharedPluginLibraries().containsKey(":plugins:shared:declarative-mesh"));
        assertFalse(ratchets.packageCycleBaselines().containsKey(":bootstrap"));
        ratchets.packageCycleBaselines()
                .values()
                .forEach(cycles -> cycles.forEach(cycle -> assertTrue(cycle.size() >= 2)));
        assertFalse(ratchets.packageEdgeRatchets().isEmpty());
        ratchets.packageEdgeRatchets().values().forEach(packages -> {
            assertFalse(packages.isEmpty());
            packages.values().forEach(limit -> assertTrue(limit.maxOutgoing() != null || limit.maxIncoming() != null));
        });

        BoundaryConfigLoader.RuntimeRulesConfig runtimeRules =
                BoundaryConfigLoader.loadRuntimeRules(boundariesDir.resolve("runtime-rules.json"), Set.of());
        assertEquals(BoundaryConfigLoader.SUPPORTED_SCHEMA_VERSION, runtimeRules.schemaVersion());
        assertEquals(
                runtimeRules.classifiedTopPackages(),
                ratchets.runtimeTopPackages().keySet(),
                "ratchets.runtimeTopPackages must stay aligned with runtime-rules classifiedTopPackages");
        assertTrue(runtimeRules.packageWaivers().isEmpty());
        assertTrue(runtimeRules.subPackageWaivers().isEmpty());
        assertFalse(runtimeRules.bootstrapSubPackageRules().isEmpty());
        assertFalse(runtimeRules.kernelModules().isEmpty());

        BoundaryConfigLoader.PluginRulesConfig pluginRules =
                BoundaryConfigLoader.loadPluginRules(boundariesDir.resolve("plugin-rules.json"), Set.of());
        assertEquals(BoundaryConfigLoader.SUPPORTED_SCHEMA_VERSION, pluginRules.schemaVersion());
        assertFalse(pluginRules.subPackageSpecs().isEmpty());
        Set<String> allPlugins =
                new java.util.LinkedHashSet<>(ratchets.deployablePlugins().keySet());
        allPlugins.addAll(ratchets.sharedPluginLibraries().keySet());
        assertTrue(
                allPlugins.containsAll(pluginRules.subPackageSpecs().keySet()),
                "every plugin with subPackageSpecs must be declared in ratchets.deployablePlugins or sharedPluginLibraries");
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
    void parsesSyntheticRatchetsRuntimeAndPluginRulesWithDetailedFields(@TempDir Path tempDir) throws IOException {
        Path ratchetsFile = tempDir.resolve("ratchets.json");
        Files.writeString(ratchetsFile, """
                {
                  "schemaVersion": 1,
                  "defaultMaxFileLines": 1000,
                  "directoryRatchets": [
                    {
                      "id": "demoDomainRoot",
                      "label": "demo domain root",
                      "directory": "plugins/demo/src/main/java/dev/turboism/plugin/demo/domain",
                      "scope": "directOnly",
                      "maxFiles": 3,
                      "maxFileLines": 1500,
                      "fileCountGuidance": "keep root files minimal",
                      "lineCountGuidance": "split oversized files"
                    }
                  ],
                  "runtimeTopPackages": {
                    "core": 1000,
                    "ui": {
                      "maxFileLines": 1000,
                      "legacyFileLimits": { "LegacyView.java": 1250 }
                    }
                  },
                  "moduleRatchets": {
                    ":sdk": {
                      "maxFileLines": 1000,
                      "legacyFileLimits": { "LargeApi.java": 1400 }
                    }
                  },
                  "packageCycleBaselines": {
                    ":sdk": [ [ "dev.turboism.sdk.a", "dev.turboism.sdk.b" ] ]
                  },
                  "packageEdgeRatchets": {
                    ":sdk": {
                      "dev.turboism.sdk.a": { "maxOutgoing": 12, "maxIncoming": 7 }
                    }
                  },
                  "deployablePlugins": {
                    ":plugins:demo": {
                      "maxFileLines": 1000,
                      "legacyFileLimits": { "DemoMain.java": 1150 }
                    }
                  },
                  "sharedPluginLibraries": {
                    ":plugins:shared:io-utils": 1000
                  }
                }
                """, StandardCharsets.UTF_8);

        Set<String> knownProjects = Set.of(":sdk", ":plugins:demo", ":plugins:shared:io-utils", ":persistence-core");
        BoundaryConfigLoader.RatchetsConfig ratchets = BoundaryConfigLoader.loadRatchets(ratchetsFile, knownProjects);
        assertEquals(1, ratchets.schemaVersion());
        assertEquals(1000, ratchets.defaultMaxFileLines());
        assertEquals(Set.of("core", "ui"), ratchets.runtimeTopPackages().keySet());
        assertEquals(
                1250, ratchets.runtimeTopPackages().get("ui").legacyFileLimits().get("LegacyView.java"));
        assertEquals(
                1400, ratchets.moduleRatchets().get(":sdk").legacyFileLimits().get("LargeApi.java"));
        assertEquals(
                List.of(List.of("dev.turboism.sdk.a", "dev.turboism.sdk.b")),
                ratchets.packageCycleBaselines().get(":sdk"));
        assertEquals(
                Integer.valueOf(12),
                ratchets.packageEdgeRatchets()
                        .get(":sdk")
                        .get("dev.turboism.sdk.a")
                        .maxOutgoing());
        assertEquals(
                Integer.valueOf(7),
                ratchets.packageEdgeRatchets()
                        .get(":sdk")
                        .get("dev.turboism.sdk.a")
                        .maxIncoming());
        assertEquals(
                1150,
                ratchets.deployablePlugins()
                        .get(":plugins:demo")
                        .legacyFileLimits()
                        .get("DemoMain.java"));
        assertTrue(ratchets.sharedPluginLibraries()
                .get(":plugins:shared:io-utils")
                .legacyFileLimits()
                .isEmpty());
        assertEquals(1, ratchets.directoryRatchets().size());
        assertEquals("demoDomainRoot", ratchets.directoryRatchets().get(0).id());
        assertEquals(3, ratchets.directoryRatchets().get(0).maxFiles());
        assertEquals(1500, ratchets.directoryRatchets().get(0).maxFileLines());

        Path runtimeRulesFile = tempDir.resolve("runtime-rules.json");
        Files.writeString(runtimeRulesFile, """
                {
                  "schemaVersion": 1,
                  "compositionLayers": [ "shell" ],
                  "corePackages": [ "core" ],
                  "featureImpls": [ "config" ],
                  "infraPackages": [ "i18n" ],
                  "leafPackages": [ "runtime" ],
                  "classifiedRuntimeSubPackages": [ "json" ],
                  "leafSubPackages": [ "json" ],
                  "admittedBytecodePackages": [ "core" ],
                  "packageRules": [
                    {
                      "sourceTopPackages": [ "core" ],
                      "forbiddenTopPackages": [ "shell" ],
                      "message": "core must not depend on shell"
                    }
                  ],
                  "packageWaivers": { },
                  "classifiedOptimizationSubPackages": [ "mesh" ],
                  "cubismSubPackageAllowedTargets": {
                    "model": [ ]
                  },
                  "subPackageRules": [ ],
                  "subPackageWaivers": { },
                  "bootstrapClassifiedSubPackages": [ "startup" ],
                  "bootstrapSubPackageRules": [ ],
                  "kernelModules": [
                    {
                      "projectPath": ":persistence-core",
                      "ownerLabel": "Persistence-core",
                      "sourceDir": "core/persistence/src/main/java",
                      "importRejectionDescription": "the pure kernel",
                      "allowedImportPrefixes": [ "dev.turboism.persistence.", "java.util." ],
                      "forbiddenBinaryPrefixes": [ "javax/swing/" ],
                      "allowedDevTurboismRoots": [ "persistence" ],
                      "allowedBinaryPrefixMembers": { }
                    }
                  ]
                }
                """, StandardCharsets.UTF_8);

        BoundaryConfigLoader.RuntimeRulesConfig runtimeRules =
                BoundaryConfigLoader.loadRuntimeRules(runtimeRulesFile, knownProjects);
        assertEquals(1, runtimeRules.schemaVersion());
        assertEquals(Set.of("shell", "core", "config", "i18n", "runtime"), runtimeRules.classifiedTopPackages());
        assertTrue(runtimeRules.packageWaivers().isEmpty());
        assertTrue(runtimeRules.subPackageWaivers().isEmpty());
        assertEquals(1, runtimeRules.kernelModules().size());

        Path pluginRulesFile = tempDir.resolve("plugin-rules.json");
        Files.writeString(pluginRulesFile, """
                {
                  "schemaVersion": 1,
                  "allowedBinaryRoots": [ "sdk", "plugin" ],
                  "forbiddenDottedExtras": [ "internal" ],
                  "dependencyScopes": {
                    "compileOnly": [ ":sdk" ]
                  },
                  "externalComponents": { },
                  "boundaryExtras": { },
                  "subPackageSpecs": {
                    ":plugins:demo": {
                      "rootPackage": "dev.turboism.plugin.demo",
                      "allowedRootFiles": [ "DemoPlugin.java" ],
                      "classifiedSubPackages": [ "support", "domain" ],
                      "nestedPackages": {
                        "domain": {
                          "allowedRootFiles": [ "DemoEntry.java" ],
                          "classifiedSubPackages": [ "common" ]
                        }
                      },
                      "rules": [
                        {
                          "sourcePrefix": "support/",
                          "forbiddenPrefixes": [ "domain/" ],
                          "message": "support must stay a leaf"
                        }
                      ]
                    }
                  },
                  "subPackageWaivers": { },
                  "permissionAuditWaivers": { }
                }
                """, StandardCharsets.UTF_8);

        BoundaryConfigLoader.PluginRulesConfig pluginRules =
                BoundaryConfigLoader.loadPluginRules(pluginRulesFile, knownProjects);
        assertEquals(1, pluginRules.schemaVersion());
        assertEquals(Set.of(":plugins:demo"), pluginRules.subPackageSpecs().keySet());
        assertEquals(
                Set.of("common"),
                pluginRules
                        .subPackageSpecs()
                        .get(":plugins:demo")
                        .nestedPackages()
                        .get("domain")
                        .classifiedSubPackages());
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

    @Test
    void loadsRuntimeAndBootstrapPackageEdgeRatchets(@TempDir Path tempDir) throws IOException {
        Path file = tempDir.resolve("ratchets.json");
        Files.writeString(
                file,
                "{"
                        + "\"schemaVersion\": 1,"
                        + "\"defaultMaxFileLines\": 1000,"
                        + "\"directoryRatchets\": [],"
                        + "\"runtimeTopPackages\": {\"core\": 1000},"
                        + "\"packageEdgeRatchets\": {"
                        + "\":bootstrap\": {\"dev.turboism.bootstrap.installer\": {\"maxOutgoing\": 3, \"maxIncoming\": 2}},"
                        + "\":runtime\": {\"dev.turboism.adapter.cubism.editor\": {\"maxOutgoing\": 33, \"maxIncoming\": 6}}"
                        + "},"
                        + "\"deployablePlugins\": {\":plugins:demo\": 1000},"
                        + "\"sharedPluginLibraries\": {\":plugins:shared:io-utils\": 1000}"
                        + "}",
                StandardCharsets.UTF_8);
        BoundaryConfigLoader.RatchetsConfig config = BoundaryConfigLoader.loadRatchets(
                file, Set.of(":bootstrap", ":runtime", ":plugins:demo", ":plugins:shared:io-utils"));
        assertEquals(
                3,
                config.packageEdgeRatchets()
                        .get(":bootstrap")
                        .get("dev.turboism.bootstrap.installer")
                        .maxOutgoing());
        assertEquals(
                2,
                config.packageEdgeRatchets()
                        .get(":bootstrap")
                        .get("dev.turboism.bootstrap.installer")
                        .maxIncoming());
        assertEquals(
                33,
                config.packageEdgeRatchets()
                        .get(":runtime")
                        .get("dev.turboism.adapter.cubism.editor")
                        .maxOutgoing());
        assertEquals(
                6,
                config.packageEdgeRatchets()
                        .get(":runtime")
                        .get("dev.turboism.adapter.cubism.editor")
                        .maxIncoming());
    }
}
