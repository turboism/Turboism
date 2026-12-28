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
                Set.of(":plugins:a", ":plugins:b"), Map.of(":plugins:a", 1000, ":plugins:removed", 1000));
        assertEquals(
                List.of(
                        "Missing deployable plugin line-count ratchet for :plugins:b: register it in gradle/boundaries/ratchets.json",
                        "Stale deployable plugin ratchet in gradle/boundaries/ratchets.json: :plugins:removed is not a deployable plugin in settings.gradle.kts"),
                completenessViolations);

        Path pluginSrc = tempDir.resolve("plugins/a/src/main/java/dev/turboism/plugin/a");
        Files.createDirectories(pluginSrc);
        writeLines(pluginSrc.resolve("BigPlugin.java"), 1005);
        List<String> lineViolations = SourceRatchetEvaluator.evaluatePluginLineRatchet(
                ":plugins:a", tempDir, tempDir.resolve("plugins/a/src/main/java"), 1000);
        assertEquals(
                List.of("Plugin line-count ratchet exceeded in :plugins:a: "
                        + "plugins/a/src/main/java/dev/turboism/plugin/a/BigPlugin.java has 1005 lines (limit: 1000); "
                        + "decompose collaborators instead of exceeding the baseline ceiling"),
                lineViolations);
    }

    private static void writeLines(Path file, int count) throws IOException {
        StringBuilder builder = new StringBuilder();
        for (int i = 0; i < count; i++) {
            builder.append("// line ").append(i + 1).append('\n');
        }
        Files.writeString(file, builder.toString(), StandardCharsets.UTF_8);
    }
}
