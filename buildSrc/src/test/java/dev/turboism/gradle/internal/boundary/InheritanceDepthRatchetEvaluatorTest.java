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
import java.util.Map;
import java.util.Set;
import org.gradle.api.GradleException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

final class InheritanceDepthRatchetEvaluatorTest {

    @Test
    void rejectsNewTwoLayerImplementationInheritanceChain(@TempDir final Path tempDir) throws IOException {
        writeJava(tempDir, "src/dev/example/BaseSupport.java", "package dev.example;\nabstract class BaseSupport {}\n");
        writeJava(
                tempDir,
                "src/dev/example/FeatureAccess.java",
                "package dev.example;\npublic final class FeatureAccess extends BaseSupport {}\n");

        final var spec = new InheritanceDepthRatchetEvaluator.InheritanceDepthRatchet(
                "exampleDepth", "Example inheritance depth", "src", 1, Set.of(), Map.of(), "prefer composition");

        final List<String> violations = InheritanceDepthRatchetEvaluator.evaluate(tempDir, spec, true);
        assertEquals(1, violations.size());
        assertTrue(violations.get(0).contains("dev.example.FeatureAccess"));
        assertTrue(violations.get(0).contains("depth 2"));
        assertTrue(violations.get(0).contains("prefer composition"));
    }

    @Test
    void allowsWhitelistedDomainPolymorphicHierarchy(@TempDir final Path tempDir) throws IOException {
        writeJava(
                tempDir,
                "src/dev/example/MorphState.java",
                "package dev.example;\npublic abstract class MorphState {}\n");
        writeJava(
                tempDir,
                "src/dev/example/RotationMorphState.java",
                "package dev.example;\npublic final class RotationMorphState extends MorphState {}\n");
        writeJava(
                tempDir,
                "src/dev/example/WarpMorphState.java",
                "package dev.example;\npublic final class WarpMorphState extends MorphState {}\n");

        final var spec = new InheritanceDepthRatchetEvaluator.InheritanceDepthRatchet(
                "exampleDepth",
                "Example inheritance depth",
                "src",
                1,
                Set.of("dev.example.MorphState"),
                Map.of(),
                "prefer composition");

        assertEquals(List.of(), InheritanceDepthRatchetEvaluator.evaluate(tempDir, spec, true));
    }

    @Test
    void enforcesLegacyAllowlistCompletenessAndTightening(@TempDir final Path tempDir) throws IOException {
        writeJava(tempDir, "src/dev/example/BaseSupport.java", "package dev.example;\nabstract class BaseSupport {}\n");
        writeJava(
                tempDir,
                "src/dev/example/MidSupport.java",
                "package dev.example;\nabstract class MidSupport extends BaseSupport {}\n");
        writeJava(
                tempDir,
                "src/dev/example/RefactoredFacade.java",
                "package dev.example;\npublic final class RefactoredFacade {}\n");
        writeJava(
                tempDir,
                "src/dev/example/ShrunkFacade.java",
                "package dev.example;\npublic final class ShrunkFacade extends BaseSupport {}\n");

        final var spec = new InheritanceDepthRatchetEvaluator.InheritanceDepthRatchet(
                "exampleDepth",
                "Example inheritance depth",
                "src",
                1,
                Set.of(),
                Map.of(
                        "dev.example.RefactoredFacade", 3,
                        "dev.example.ShrunkFacade", 3,
                        "dev.example.DeletedFacade", 2),
                "prefer composition");

        final List<String> strictViolations = InheritanceDepthRatchetEvaluator.evaluate(tempDir, spec, true);
        assertTrue(strictViolations.stream().anyMatch(v -> v.contains("RefactoredFacade") && v.contains("stale")));
        assertTrue(strictViolations.stream().anyMatch(v -> v.contains("ShrunkFacade") && v.contains("tighten")));
        assertTrue(
                strictViolations.stream().anyMatch(v -> v.contains("DeletedFacade") && v.contains("no longer exists")));
        assertTrue(strictViolations.stream().anyMatch(v -> v.contains("MidSupport") && v.contains("ratchet exceeded")));

        final List<String> nonStrictViolations = InheritanceDepthRatchetEvaluator.evaluate(tempDir, spec, false);
        assertFalse(nonStrictViolations.stream().anyMatch(v -> v.contains("RefactoredFacade")));
        assertFalse(nonStrictViolations.stream().anyMatch(v -> v.contains("ShrunkFacade")));
        assertFalse(nonStrictViolations.stream().anyMatch(v -> v.contains("DeletedFacade")));
    }

    @Test
    void rejectsNewSubclassOfLegacyIntermediateSupport(@TempDir final Path tempDir) throws IOException {
        writeJava(tempDir, "src/dev/example/BaseSupport.java", "package dev.example;\nabstract class BaseSupport {}\n");
        writeJava(
                tempDir,
                "src/dev/example/MidSupport.java",
                "package dev.example;\nabstract class MidSupport extends BaseSupport {}\n");
        writeJava(
                tempDir,
                "src/dev/example/LegacyLeaf.java",
                "package dev.example;\npublic final class LegacyLeaf extends MidSupport {}\n");
        writeJava(
                tempDir,
                "src/dev/example/NewSneakyLeaf.java",
                "package dev.example;\npublic final class NewSneakyLeaf extends MidSupport {}\n");

        final var spec = new InheritanceDepthRatchetEvaluator.InheritanceDepthRatchet(
                "exampleDepth",
                "Example inheritance depth",
                "src",
                1,
                Set.of(),
                Map.of("dev.example.LegacyLeaf", 3),
                "prefer composition");

        final List<String> violations = InheritanceDepthRatchetEvaluator.evaluate(tempDir, spec, true);
        assertEquals(1, violations.size());
        assertTrue(violations.get(0).contains("NewSneakyLeaf"));
    }

    @Test
    void ignoresGenericBoundsAndCommentsWhenParsingExtends(@TempDir final Path tempDir) throws IOException {
        writeJava(tempDir, "src/dev/example/BaseSupport.java", "package dev.example;\nabstract class BaseSupport {}\n");
        writeJava(tempDir, "src/dev/example/GenericHolder.java", """
                package dev.example;
                // class GenericHolder extends BaseSupport
                public final class GenericHolder<T extends BaseSupport> {
                    private static class Inner extends BaseSupport {}
                }
                """);

        final var spec = new InheritanceDepthRatchetEvaluator.InheritanceDepthRatchet(
                "exampleDepth", "Example inheritance depth", "src", 1, Set.of(), Map.of(), "prefer composition");

        assertEquals(List.of(), InheritanceDepthRatchetEvaluator.evaluate(tempDir, spec, true));
    }

    @Test
    void boundaryConfigLoaderRejectsLegacyDepthAtOrBelowMaxDepth(@TempDir final Path tempDir) throws IOException {
        final Path ratchetsFile = tempDir.resolve("ratchets.json");
        Files.writeString(ratchetsFile, """
                {
                  "schemaVersion": 1,
                  "defaultMaxFileLines": 1000,
                  "directoryRatchets": [],
                  "runtimeTopPackages": { "adapter": {} },
                  "inheritanceDepthRatchets": [ {
                    "id": "bad",
                    "label": "Bad",
                    "directory": "src",
                    "maxDepth": 1,
                    "legacyMaxDepthByLeaf": { "dev.example.Leaf": 1 },
                    "guidance": "fix"
                  } ],
                  "deployablePlugins": { ":plugins:demo": 1000 },
                  "sharedPluginLibraries": { ":plugins:shared:psd": 1000 }
                }
                """, StandardCharsets.UTF_8);

        final GradleException failure =
                assertThrows(GradleException.class, () -> BoundaryConfigLoader.loadRatchets(ratchetsFile, Set.of()));
        assertTrue(failure.getMessage().contains("must exceed maxDepth"));
    }

    @Test
    void repositoryRatchetsJsonInheritanceDepthPasses() {
        final Path repoRoot = Path.of("").toAbsolutePath().getParent();
        final BoundaryConfigLoader.RatchetsConfig config =
                BoundaryConfigLoader.loadRatchets(repoRoot.resolve("gradle/boundaries/ratchets.json"), Set.of());
        assertFalse(config.inheritanceDepthRatchets().isEmpty());
        assertEquals(
                List.of(),
                InheritanceDepthRatchetEvaluator.evaluateAll(repoRoot, config.inheritanceDepthRatchets(), true));
    }

    private static void writeJava(final Path root, final String relativePath, final String content) throws IOException {
        final Path target = root.resolve(relativePath);
        Files.createDirectories(target.getParent());
        Files.writeString(target, content, StandardCharsets.UTF_8);
    }
}
