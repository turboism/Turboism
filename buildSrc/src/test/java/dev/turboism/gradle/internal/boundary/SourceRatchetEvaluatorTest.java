package dev.turboism.gradle.internal.boundary;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Unit tests for {@link SourceRatchetEvaluator}. */
class SourceRatchetEvaluatorTest {

    @Test
    void enforcesDirectoryDirectOnlyFileCountAndLineCount(@TempDir Path tempDir) throws IOException {
        Path editorDir = tempDir.resolve("runtime/src/main/java/dev/turboism/adapter/cubism/editor");
        Files.createDirectories(editorDir.resolve("sub"));
        writeLines(editorDir.resolve("A.java"), 5);
        writeLines(editorDir.resolve("B.java"), 12);
        // Sub-package file must not count toward DIRECT_ONLY ratchet.
        writeLines(editorDir.resolve("sub/C.java"), 100);

        SourceRatchetEvaluator.DirectoryRatchet spec = new SourceRatchetEvaluator.DirectoryRatchet(
                "editorRoot",
                "Editor root package",
                "runtime/src/main/java/dev/turboism/adapter/cubism/editor",
                SourceRatchetEvaluator.Scope.DIRECT_ONLY,
                1,
                10,
                "move to sub-package",
                "decompose collaborators");

        List<String> violations = SourceRatchetEvaluator.evaluateDirectoryRatchet(tempDir, spec);
        assertEquals(
                List.of(
                        "Editor root package file-count ratchet exceeded: "
                                + "runtime/src/main/java/dev/turboism/adapter/cubism/editor contains 2 direct .java files (limit: 1); move to sub-package",
                        "Editor root package line-count ratchet exceeded: "
                                + "runtime/src/main/java/dev/turboism/adapter/cubism/editor/B.java has 12 lines (limit: 10); decompose collaborators"),
                violations);
    }

    @Test
    void enforcesSubpackagesOnlyScopeIgnoringDirectRootFiles(@TempDir Path tempDir) throws IOException {
        Path cubismDir = tempDir.resolve("runtime/src/main/java/dev/turboism/adapter/cubism");
        Files.createDirectories(cubismDir.resolve("command"));
        writeLines(cubismDir.resolve("Root.java"), 200);
        writeLines(cubismDir.resolve("command/LongCommand.java"), 55);

        SourceRatchetEvaluator.DirectoryRatchet spec = new SourceRatchetEvaluator.DirectoryRatchet(
                "cubismSubPackages",
                "Cubism sub-package",
                "runtime/src/main/java/dev/turboism/adapter/cubism",
                SourceRatchetEvaluator.Scope.SUBPACKAGES_ONLY,
                null,
                50,
                "",
                "decompose domain monoliths");

        List<String> violations = SourceRatchetEvaluator.evaluateDirectoryRatchet(tempDir, spec);
        assertEquals(
                List.of(
                        "Cubism sub-package line-count ratchet exceeded: "
                                + "runtime/src/main/java/dev/turboism/adapter/cubism/command/LongCommand.java has 55 lines (limit: 50); decompose domain monoliths"),
                violations);
    }

    @Test
    void enforcesDirectoryLegacyFileLimitsAndRejectsStaleOrMissingEntries(@TempDir Path tempDir) throws IOException {
        Path cubismDir = tempDir.resolve("runtime/src/main/java/dev/turboism/adapter/cubism");
        Files.createDirectories(cubismDir.resolve("legacy"));
        writeLines(cubismDir.resolve("legacy/WithinLimit.java"), 60);
        writeLines(cubismDir.resolve("legacy/Exceeded.java"), 66);
        writeLines(cubismDir.resolve("legacy/Shrunk.java"), 45);

        SourceRatchetEvaluator.DirectoryRatchet spec = new SourceRatchetEvaluator.DirectoryRatchet(
                "cubismSubPackages",
                "Cubism sub-package",
                "runtime/src/main/java/dev/turboism/adapter/cubism",
                SourceRatchetEvaluator.Scope.SUBPACKAGES_ONLY,
                null,
                50,
                "",
                "decompose domain monoliths",
                Map.of(
                        "legacy/WithinLimit.java", 60,
                        "legacy/Exceeded.java", 65,
                        "legacy/Shrunk.java", 70,
                        "legacy/Deleted.java", 80));

        List<String> violations = SourceRatchetEvaluator.evaluateDirectoryRatchet(tempDir, spec, true);
        assertEquals(3, violations.size());
        assertTrue(violations.get(0).contains("legacy/Exceeded.java has 66 lines (limit: 65)"));
        assertTrue(violations.get(1).contains("allowlist entry is stale")
                && violations.get(1).contains("legacy/Shrunk.java now has 45 lines (<= default ceiling 50)"));
        assertTrue(violations.get(2).contains("allowlist entry is stale")
                && violations.get(2).contains("legacy/Deleted.java no longer exists"));

        List<String> fixtureViolations = SourceRatchetEvaluator.evaluateDirectoryRatchet(tempDir, spec, false);
        assertEquals(2, fixtureViolations.size());
    }

    @Test
    void enforcesRuntimeTopPackageRatchetsAndExactCoverage(@TempDir Path tempDir) throws IOException {
        Path devRoot = tempDir.resolve("runtime/src/main/java/dev/turboism");
        Files.createDirectories(devRoot.resolve("shell"));
        Files.createDirectories(devRoot.resolve("unregistered"));
        writeLines(devRoot.resolve("shell/BigWindow.java"), 101);

        List<String> violations = SourceRatchetEvaluator.evaluateRuntimeTopPackageRatchets(
                devRoot, Map.of("shell", 100, "stale", 1000), true);
        assertEquals(3, violations.size());
        assertTrue(violations
                .get(0)
                .contains("runtime/src/main/java/dev/turboism/shell/BigWindow.java has 101 lines (limit: 100)"));
        assertTrue(violations
                .get(1)
                .contains("Missing :runtime top-level package line-count ratchet for dev.turboism.unregistered"));
        assertTrue(violations
                .get(2)
                .contains("Stale :runtime top-level package ratchet in gradle/boundaries/ratchets.json: stale"));
    }

    @Test
    void enforcesDeployablePluginCompletenessAndLineLimits(@TempDir Path tempDir) throws IOException {
        List<String> completenessViolations = SourceRatchetEvaluator.verifyDeployablePluginRatchetCompleteness(
                Set.of(":plugins:a", ":plugins:b"),
                Map.of(
                        ":plugins:a", new SourceRatchetEvaluator.PluginLineRatchet(1000),
                        ":plugins:removed", new SourceRatchetEvaluator.PluginLineRatchet(1000)));
        assertEquals(
                List.of(
                        "Missing deployable plugin line-count ratchet for :plugins:b: register it in gradle/boundaries/ratchets.json",
                        "Stale deployable plugin ratchet in gradle/boundaries/ratchets.json: :plugins:removed is not a deployable plugin in settings.gradle.kts"),
                completenessViolations);

        Path pluginSrc = tempDir.resolve("plugins/a/src/main/java/dev/turboism/plugin/a");
        Files.createDirectories(pluginSrc);
        writeLines(pluginSrc.resolve("BigPlugin.java"), 1005);
        List<String> lineViolations = SourceRatchetEvaluator.evaluatePluginLineRatchet(
                ":plugins:a",
                tempDir,
                tempDir.resolve("plugins/a/src/main/java"),
                new SourceRatchetEvaluator.PluginLineRatchet(1000));
        assertEquals(
                List.of("Plugin line-count ratchet exceeded in :plugins:a: "
                        + "plugins/a/src/main/java/dev/turboism/plugin/a/BigPlugin.java has 1005 lines (limit: 1000); "
                        + "decompose into package-private collaborators instead of exceeding the baseline ceiling"
                        + " in gradle/boundaries/ratchets.json"),
                lineViolations);
    }

    @Test
    void enforcesRuntimeTopPackageDefaultMaxFileLinesAndLegacyFileLimits(@TempDir Path tempDir) throws IOException {
        Path devRoot = tempDir.resolve("runtime/src/main/java/dev/turboism");
        Files.createDirectories(devRoot.resolve("ui/panel"));
        writeLines(devRoot.resolve("ui/NormalFile.java"), 1001);
        writeLines(devRoot.resolve("ui/panel/LegacyWithin.java"), 1200);
        writeLines(devRoot.resolve("ui/panel/LegacyExceeded.java"), 1205);
        writeLines(devRoot.resolve("ui/panel/LegacyShrunk.java"), 950);

        SourceRatchetEvaluator.LineRatchet uiRatchet = new SourceRatchetEvaluator.LineRatchet(
                null,
                Map.of(
                        "panel/LegacyWithin.java", 1200,
                        "panel/LegacyExceeded.java", 1204,
                        "panel/LegacyShrunk.java", 1150,
                        "panel/LegacyDeleted.java", 1300));

        List<String> violations =
                SourceRatchetEvaluator.evaluateRuntimeTopPackageRatchets(devRoot, 1000, Map.of("ui", uiRatchet), true);
        assertEquals(4, violations.size());
        assertTrue(violations.get(0).contains("ui/NormalFile.java has 1001 lines (limit: 1000)"));
        assertTrue(violations.get(1).contains("ui/panel/LegacyExceeded.java has 1205 lines (limit: 1204)"));
        assertTrue(violations.get(2).contains("allowlist entry is stale")
                && violations
                        .get(2)
                        .contains("ui/panel/LegacyShrunk.java now has 950 lines (<= default ceiling 1000)"));
        assertTrue(violations.get(3).contains("allowlist entry is stale")
                && violations.get(3).contains("ui/panel/LegacyDeleted.java no longer exists"));
    }

    @Test
    void enforcesModuleRatchetCompletenessAndLineLimits(@TempDir Path tempDir) throws IOException {
        List<String> completeness = SourceRatchetEvaluator.verifyModuleRatchetCompleteness(
                Set.of(":sdk", ":core-contract"),
                Map.of(
                        ":sdk", new SourceRatchetEvaluator.LineRatchet(null, Map.of()),
                        ":removed", new SourceRatchetEvaluator.LineRatchet(null, Map.of())));
        assertEquals(2, completeness.size());
        assertTrue(completeness.get(0).contains("Missing module line-count ratchet for :core-contract"));
        assertTrue(completeness.get(1).contains("Stale module ratchet in gradle/boundaries/ratchets.json: :removed"));

        Path sdkJava = tempDir.resolve("sdk/src/main/java/dev/turboism/sdk");
        Files.createDirectories(sdkJava);
        writeLines(sdkJava.resolve("Unexempted.java"), 1002);
        writeLines(sdkJava.resolve("Exempted.java"), 1500);
        List<String> lineViolations = SourceRatchetEvaluator.evaluateModuleLineRatchet(
                ":sdk",
                tempDir,
                tempDir.resolve("sdk/src/main/java"),
                1000,
                new SourceRatchetEvaluator.LineRatchet(null, Map.of("dev/turboism/sdk/Exempted.java", 1500)),
                true);
        assertEquals(1, lineViolations.size());
        assertTrue(lineViolations
                .get(0)
                .contains("sdk/src/main/java/dev/turboism/sdk/Unexempted.java has 1002 lines (limit: 1000)"));
    }

    @Test
    void enforcesDirectoryClassifiedSubPackagesAllowedRootFilesAndExclusions(@TempDir Path tempDir) throws IOException {
        Path mcpRoot = tempDir.resolve("plugins/mcp/src/main/java/dev/turboism/plugin/mcp");
        Files.createDirectories(mcpRoot.resolve("domain/animation"));
        Files.createDirectories(mcpRoot.resolve("domain/unclassified"));
        Files.createDirectories(mcpRoot.resolve("transport"));
        writeLines(mcpRoot.resolve("domain/McpServerLauncher.java"), 50);
        writeLines(mcpRoot.resolve("domain/Backflow.java"), 50);
        writeLines(mcpRoot.resolve("domain/animation/HugeDomain.java"), 2500);
        writeLines(mcpRoot.resolve("transport/HugeTransport.java"), 1900);

        SourceRatchetEvaluator.DirectoryRatchet domainRoot = new SourceRatchetEvaluator.DirectoryRatchet(
                "mcpDomainRoot",
                "MCP domain root package",
                "plugins/mcp/src/main/java/dev/turboism/plugin/mcp/domain",
                SourceRatchetEvaluator.Scope.DIRECT_ONLY,
                2,
                1500,
                "move into domain/<subpkg>",
                "decompose collaborators",
                Map.of(),
                Set.of("animation"),
                Set.of("McpServerLauncher.java"),
                Set.of());
        List<String> domainViolations = SourceRatchetEvaluator.evaluateDirectoryRatchet(tempDir, domainRoot, true);
        assertEquals(2, domainViolations.size());
        assertTrue(domainViolations.get(0).contains("Unclassified MCP domain root package sub-package"));
        assertTrue(domainViolations.get(1).contains("root package backflow violation"));

        SourceRatchetEvaluator.DirectoryRatchet otherSubPackages = new SourceRatchetEvaluator.DirectoryRatchet(
                "mcpOtherSubPackages",
                "MCP sub-package",
                "plugins/mcp/src/main/java/dev/turboism/plugin/mcp",
                SourceRatchetEvaluator.Scope.RECURSIVE,
                null,
                1850,
                "",
                "decompose monoliths",
                Map.of(),
                Set.of(),
                Set.of(),
                Set.of("domain", "geometry"));
        List<String> otherViolations = SourceRatchetEvaluator.evaluateDirectoryRatchet(tempDir, otherSubPackages, true);
        assertEquals(1, otherViolations.size());
        assertTrue(otherViolations.get(0).contains("transport/HugeTransport.java has 1900 lines (limit: 1850)"));
    }

    @Test
    void actualRepositoryPassesAllDeclarativeRatchets() {
        Path repoRoot = Path.of("..").toAbsolutePath().normalize();
        BoundaryConfigLoader.RatchetsConfig ratchets =
                BoundaryConfigLoader.loadRatchets(repoRoot.resolve("gradle/boundaries/ratchets.json"), Set.of());
        for (SourceRatchetEvaluator.DirectoryRatchet spec : ratchets.directoryRatchets()) {
            assertEquals(
                    List.of(),
                    SourceRatchetEvaluator.evaluateDirectoryRatchet(repoRoot, spec, true),
                    "Directory ratchet failed: " + spec.id());
        }
        assertEquals(
                List.of(),
                SourceRatchetEvaluator.evaluateRuntimeTopPackageRatchets(
                        repoRoot.resolve("runtime/src/main/java/dev/turboism"),
                        ratchets.defaultMaxFileLines(),
                        ratchets.runtimeTopPackages(),
                        true),
                "Runtime top-level package ratchets failed");
        Map<String, String> moduleDirs = Map.of(
                ":bootstrap", "bootstrap/src/main/java",
                ":compatibility-policy", "core/compatibility-policy/src/main/java",
                ":core-contract", "core/contract/src/main/java",
                ":event-processor", "core/event-processor/src/main/java",
                ":persistence-core", "core/persistence/src/main/java",
                ":sdk", "sdk/src/main/java",
                ":testing:test-support", "testing/test-support/src/main/java");
        assertEquals(
                List.of(),
                SourceRatchetEvaluator.verifyModuleRatchetCompleteness(moduleDirs.keySet(), ratchets.moduleRatchets()),
                "Module ratchet completeness failed");
        for (Map.Entry<String, String> entry : moduleDirs.entrySet()) {
            assertEquals(
                    List.of(),
                    SourceRatchetEvaluator.evaluateModuleLineRatchet(
                            entry.getKey(),
                            repoRoot,
                            repoRoot.resolve(entry.getValue()),
                            ratchets.defaultMaxFileLines(),
                            ratchets.moduleRatchets().get(entry.getKey()),
                            true),
                    "Module ratchet failed: " + entry.getKey());
        }
        Map<String, String> sharedLibDirs = Map.of(
                ":plugins:shared:declarative-mesh", "plugins/shared/declarative-mesh/src/main/java",
                ":plugins:shared:digest-utils", "plugins/shared/digest-utils/src/main/java",
                ":plugins:shared:io-utils", "plugins/shared/io-utils/src/main/java",
                ":plugins:shared:psd", "plugins/shared/psd/src/main/java",
                ":plugins:shared:settings-binding", "plugins/shared/settings-binding/src/main/java",
                ":plugins:shared:swing-utils", "plugins/shared/swing-utils/src/main/java");
        assertEquals(
                List.of(),
                SourceRatchetEvaluator.verifySharedPluginLibraryRatchetCompleteness(
                        sharedLibDirs.keySet(), ratchets.sharedPluginLibraries()),
                "Shared plugin library ratchet completeness failed");
        for (Map.Entry<String, String> entry : sharedLibDirs.entrySet()) {
            assertEquals(
                    List.of(),
                    SourceRatchetEvaluator.evaluatePluginLineRatchet(
                            entry.getKey(),
                            repoRoot,
                            repoRoot.resolve(entry.getValue()),
                            ratchets.sharedPluginLibraries().get(entry.getKey()),
                            true),
                    "Shared plugin library ratchet failed: " + entry.getKey());
        }
    }

    @Test
    void enforcesPerFilePluginLegacyLimitsAndRejectsNormalOverflowStaleTightenableAndDeletedEntries(
            @TempDir Path tempDir) throws IOException {
        Path pluginSrc = tempDir.resolve("plugins/big/src/main/java/dev/turboism/plugin/big");
        Files.createDirectories(pluginSrc);
        writeLines(pluginSrc.resolve("NormalOk.java"), 900);
        writeLines(pluginSrc.resolve("NormalOverflow.java"), 1001);
        writeLines(pluginSrc.resolve("LegacyExact.java"), 1500);
        writeLines(pluginSrc.resolve("LegacyExceeded.java"), 1502);
        writeLines(pluginSrc.resolve("LegacyTightenable.java"), 1200);
        writeLines(pluginSrc.resolve("LegacyShrunkBelowDefault.java"), 950);

        SourceRatchetEvaluator.PluginLineRatchet ratchet = new SourceRatchetEvaluator.PluginLineRatchet(
                1000,
                Map.of(
                        "dev/turboism/plugin/big/LegacyExact.java", 1500,
                        "dev/turboism/plugin/big/LegacyExceeded.java", 1501,
                        "dev/turboism/plugin/big/LegacyTightenable.java", 1300,
                        "dev/turboism/plugin/big/LegacyShrunkBelowDefault.java", 1100,
                        "dev/turboism/plugin/big/LegacyDeleted.java", 1250));

        List<String> violations = SourceRatchetEvaluator.evaluatePluginLineRatchet(
                ":plugins:big", tempDir, tempDir.resolve("plugins/big/src/main/java"), ratchet, true);
        assertEquals(5, violations.size());
        assertTrue(violations.stream().anyMatch(v -> v.contains("LegacyExceeded.java has 1502 lines (limit: 1501)")));
        assertTrue(violations.stream()
                .anyMatch(v -> v.contains("allowlist entry is stale")
                        && v.contains("LegacyShrunkBelowDefault.java now has 950 lines (<= default ceiling 1000)")));
        assertTrue(violations.stream()
                .anyMatch(v -> v.contains("allowlist entry can be tightened")
                        && v.contains("LegacyTightenable.java now has 1200 lines (< legacy limit 1300)")));
        assertTrue(violations.stream().anyMatch(v -> v.contains("NormalOverflow.java has 1001 lines (limit: 1000)")));
        assertTrue(violations.stream()
                .anyMatch(v ->
                        v.contains("allowlist entry is stale") && v.contains("LegacyDeleted.java no longer exists")));

        List<String> fixtureViolations = SourceRatchetEvaluator.evaluatePluginLineRatchet(
                ":plugins:big", tempDir, tempDir.resolve("plugins/big/src/main/java"), ratchet, false);
        assertEquals(4, fixtureViolations.size());
    }

    @Test
    void enforcesSharedPluginLibraryCompleteness() {
        List<String> violations = SourceRatchetEvaluator.verifySharedPluginLibraryRatchetCompleteness(
                Set.of(":plugins:shared:declarative-mesh", ":plugins:shared:io-utils"),
                Map.of(
                        ":plugins:shared:declarative-mesh", new SourceRatchetEvaluator.PluginLineRatchet(1000),
                        ":plugins:shared:removed", new SourceRatchetEvaluator.PluginLineRatchet(1000)));
        assertEquals(
                List.of(
                        "Missing shared plugin library line-count ratchet for :plugins:shared:io-utils: register it in gradle/boundaries/ratchets.json",
                        "Stale shared plugin library ratchet in gradle/boundaries/ratchets.json: :plugins:shared:removed is not a shared plugin library in settings.gradle.kts"),
                violations);
    }

    @Test
    void enforcesTighteningForDirectoryLineLimitsAndMaxFiles(@TempDir Path tempDir) throws IOException {
        Path editorDir = tempDir.resolve("runtime/src/main/java/dev/turboism/adapter/cubism/editor");
        Files.createDirectories(editorDir);
        writeLines(editorDir.resolve("Tightenable.java"), 60);
        writeLines(editorDir.resolve("Small.java"), 20);

        SourceRatchetEvaluator.DirectoryRatchet spec = new SourceRatchetEvaluator.DirectoryRatchet(
                "editorRoot",
                "Editor root package",
                "runtime/src/main/java/dev/turboism/adapter/cubism/editor",
                SourceRatchetEvaluator.Scope.DIRECT_ONLY,
                4,
                50,
                "move to sub-package",
                "decompose collaborators",
                Map.of("Tightenable.java", 75));

        List<String> strictViolations = SourceRatchetEvaluator.evaluateDirectoryRatchet(tempDir, spec, true);
        assertEquals(
                List.of(
                        "Editor root package file-count ratchet can be tightened: "
                                + "runtime/src/main/java/dev/turboism/adapter/cubism/editor now contains 2 direct .java files (< limit 4); "
                                + "tighten maxFiles in gradle/boundaries/ratchets.json to 2",
                        "Editor root package line-count allowlist entry can be tightened: "
                                + "runtime/src/main/java/dev/turboism/adapter/cubism/editor/Tightenable.java now has 60 lines (< legacy limit 75); "
                                + "tighten legacyFileLimits in gradle/boundaries/ratchets.json to 60"),
                strictViolations);

        List<String> fixtureViolations = SourceRatchetEvaluator.evaluateDirectoryRatchet(tempDir, spec, false);
        assertEquals(
                List.of("Editor root package line-count allowlist entry can be tightened: "
                        + "runtime/src/main/java/dev/turboism/adapter/cubism/editor/Tightenable.java now has 60 lines (< legacy limit 75); "
                        + "tighten legacyFileLimits in gradle/boundaries/ratchets.json to 60"),
                fixtureViolations);
    }

    @Test
    void enforcesTighteningForRuntimeTopPackagesAndModuleRatchets(@TempDir Path tempDir) throws IOException {
        Path devRoot = tempDir.resolve("runtime/src/main/java/dev/turboism");
        Files.createDirectories(devRoot.resolve("adapter/cubism"));
        writeLines(devRoot.resolve("adapter/cubism/TightenableAdapter.java"), 1200);

        List<String> runtimeViolations = SourceRatchetEvaluator.evaluateRuntimeTopPackageRatchets(
                devRoot,
                1000,
                Map.of(
                        "adapter",
                        new SourceRatchetEvaluator.LineRatchet(null, Map.of("cubism/TightenableAdapter.java", 1350))),
                true);
        assertEquals(
                List.of("Runtime package line-count allowlist entry can be tightened: "
                        + "runtime/src/main/java/dev/turboism/adapter/cubism/TightenableAdapter.java now has 1200 lines (< legacy limit 1350); "
                        + "tighten legacyFileLimits in gradle/boundaries/ratchets.json to 1200"),
                runtimeViolations);

        Path sdkJava = tempDir.resolve("sdk/src/main/java/dev/turboism/sdk");
        Files.createDirectories(sdkJava);
        writeLines(sdkJava.resolve("TightenableSdk.java"), 1433);

        List<String> moduleViolations = SourceRatchetEvaluator.evaluateModuleLineRatchet(
                ":sdk",
                tempDir,
                tempDir.resolve("sdk/src/main/java"),
                1000,
                new SourceRatchetEvaluator.LineRatchet(null, Map.of("dev/turboism/sdk/TightenableSdk.java", 1439)),
                true);
        assertEquals(
                List.of("Module :sdk line-count allowlist entry can be tightened: "
                        + "sdk/src/main/java/dev/turboism/sdk/TightenableSdk.java now has 1433 lines (< legacy limit 1439); "
                        + "tighten legacyFileLimits in gradle/boundaries/ratchets.json to 1433"),
                moduleViolations);
    }

    @Test
    void evaluatesDirectoryRatchetWithCustomFileExtensions(@TempDir Path tempDir) throws IOException {
        Path gradleDir = tempDir.resolve("gradle");
        Files.createDirectories(gradleDir.resolve("verification"));
        writeLines(gradleDir.resolve("module-boundaries.gradle.kts"), 1200);
        writeLines(gradleDir.resolve("verification/extra.gradle.kts"), 1050);
        writeLines(gradleDir.resolve("ignored.java"), 5000);

        SourceRatchetEvaluator.DirectoryRatchet spec = new SourceRatchetEvaluator.DirectoryRatchet(
                "gradleScripts",
                "Gradle build script",
                "gradle",
                SourceRatchetEvaluator.Scope.RECURSIVE,
                null,
                1000,
                "",
                "extract reusable logic to buildSrc",
                Map.of("module-boundaries.gradle.kts", 1200),
                Set.of(),
                Set.of(),
                Set.of(),
                Set.of(".gradle.kts"));

        List<String> violations = SourceRatchetEvaluator.evaluateDirectoryRatchet(tempDir, spec, true);
        assertEquals(
                List.of("Gradle build script line-count ratchet exceeded: "
                        + "gradle/verification/extra.gradle.kts has 1050 lines (limit: 1000); "
                        + "extract reusable logic to buildSrc"),
                violations);
    }

    @Test
    void rejectsUnmanagedHighDensityCoreDirectoriesAtOrAboveThreshold(@TempDir Path tempDir) throws IOException {
        Path managedDir = tempDir.resolve("runtime/src/main/java/dev/turboism/adapter/managed");
        Path unmanagedDir = tempDir.resolve("runtime/src/main/java/dev/turboism/adapter/unmanaged");
        Path belowThresholdDir = tempDir.resolve("sdk/src/main/java/dev/turboism/sdk/small");
        Files.createDirectories(managedDir);
        Files.createDirectories(unmanagedDir);
        Files.createDirectories(belowThresholdDir);
        for (int i = 0; i < 20; i++) {
            writeLines(managedDir.resolve("Managed" + i + ".java"), 5);
            writeLines(unmanagedDir.resolve("Unmanaged" + i + ".java"), 5);
        }
        for (int i = 0; i < 19; i++) {
            writeLines(belowThresholdDir.resolve("Small" + i + ".java"), 5);
        }

        SourceRatchetEvaluator.DirectoryRatchet managedSpec = new SourceRatchetEvaluator.DirectoryRatchet(
                "managed",
                "Managed high-density package",
                "runtime/src/main/java/dev/turboism/adapter/managed",
                SourceRatchetEvaluator.Scope.DIRECT_ONLY,
                20,
                null,
                "introduce a child sub-package",
                "");
        SourceRatchetEvaluator.DirectoryRatchet recursiveSpec = new SourceRatchetEvaluator.DirectoryRatchet(
                "recursiveNotCoveringDirectMaxFiles",
                "Recursive line-only ratchet",
                "runtime/src/main/java/dev/turboism/adapter/unmanaged",
                SourceRatchetEvaluator.Scope.RECURSIVE,
                null,
                1000,
                "",
                "decompose monoliths");

        List<String> violations = SourceRatchetEvaluator.evaluateUnmanagedHighDensityCoreDirectories(
                tempDir,
                Map.of(
                        ":runtime", tempDir.resolve("runtime/src/main/java"),
                        ":sdk", tempDir.resolve("sdk/src/main/java")),
                List.of(managedSpec, recursiveSpec),
                SourceRatchetEvaluator.UNMANAGED_CORE_DIRECTORY_FILE_THRESHOLD);
        assertEquals(
                List.of("Unmanaged high-density core directory in :runtime: "
                        + "runtime/src/main/java/dev/turboism/adapter/unmanaged contains 20 direct .java files "
                        + "(>= threshold 20); register a directOnly directoryRatchet with maxFiles in "
                        + "gradle/boundaries/ratchets.json"),
                violations);
    }

    private static void writeLines(Path file, int count) throws IOException {
        StringBuilder builder = new StringBuilder();
        for (int i = 0; i < count; i++) {
            builder.append("// line ").append(i + 1).append('\n');
        }
        Files.writeString(file, builder.toString(), StandardCharsets.UTF_8);
    }
}
