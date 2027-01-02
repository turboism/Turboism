package dev.turboism.gradle.internal.boundary;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Unit tests for declarative {@code :bootstrap} boundary scanning in {@link RuntimeBoundaryScanner}. */
class RuntimeBoundaryScannerBootstrapTest {

    private static final Set<String> CLASSIFIED = Set.of(
            "carrier",
            "startup",
            "weave",
            "policy",
            "pipeline",
            "installer",
            "installer/render",
            "contributor",
            "contributor/render",
            "wiring");

    private static final List<BoundaryConfigLoader.SubPackageRule> RULES = List.of(
            new BoundaryConfigLoader.SubPackageRule(
                    "carrier/",
                    Set.of("*"),
                    ":bootstrap carrier sub-package is a pure leaf and must not reference",
                    Set.of(),
                    Set.of("carrier/")),
            new BoundaryConfigLoader.SubPackageRule(
                    "weave/",
                    Set.of("*"),
                    ":bootstrap weave sub-package is a foundational layer and must not reference",
                    Set.of(),
                    Set.of("weave/")),
            new BoundaryConfigLoader.SubPackageRule(
                    "policy/",
                    Set.of("*"),
                    ":bootstrap policy sub-package may only depend on weave and must not reference",
                    Set.of(),
                    Set.of("weave/", "policy/")),
            new BoundaryConfigLoader.SubPackageRule(
                    "installer/",
                    Set.of("*"),
                    ":bootstrap installer sub-package must not reference",
                    Set.of(),
                    Set.of("weave/", "policy/", "carrier/", "installer/")),
            new BoundaryConfigLoader.SubPackageRule(
                    "",
                    Set.of("contributor/"),
                    ":bootstrap root must discover contributors via META-INF/turboism/hooks and must not reference",
                    Set.of(
                            "carrier/",
                            "startup/",
                            "weave/",
                            "policy/",
                            "pipeline/",
                            "installer/",
                            "contributor/",
                            "wiring/"),
                    Set.of()));

    @Test
    void rejectsUnclassifiedNestedDomainSubPackage(@TempDir Path tempDir) throws IOException {
        writeBootstrapSource(
                tempDir,
                "installer/unknown/BadInstaller.java",
                "package dev.turboism.bootstrap.installer.unknown;\n\nfinal class BadInstaller {}\n");

        List<String> violations = RuntimeBoundaryScanner.checkBootstrapSubPackageBoundaries(tempDir, CLASSIFIED, RULES);
        assertEquals(1, violations.size());
        assertTrue(violations
                .get(0)
                .contains("Unclassified :bootstrap sub-package dev.turboism.bootstrap.installer.unknown"));
    }

    @Test
    void allowsValidDownwardLayeredReferences(@TempDir Path tempDir) throws IOException {
        writeBootstrapSource(
                tempDir,
                "policy/SamplePolicy.java",
                "package dev.turboism.bootstrap.policy;\n\n"
                        + "import dev.turboism.bootstrap.weave.VerifiedInstall;\n\n"
                        + "final class SamplePolicy {}\n");
        writeBootstrapSource(
                tempDir,
                "installer/render/SampleRenderInstaller.java",
                "package dev.turboism.bootstrap.installer.render;\n\n"
                        + "import dev.turboism.bootstrap.weave.VerifiedInstall;\n"
                        + "import dev.turboism.bootstrap.policy.HookEnvironment;\n"
                        + "import dev.turboism.bootstrap.carrier.PerformanceProbeCarrier;\n\n"
                        + "final class SampleRenderInstaller {}\n");

        List<String> violations = RuntimeBoundaryScanner.checkBootstrapSubPackageBoundaries(tempDir, CLASSIFIED, RULES);
        assertTrue(violations.isEmpty(), () -> "Expected no violations, got: " + violations);
    }

    @Test
    void rejectsReverseLayerAndRootBackflowReferences(@TempDir Path tempDir) throws IOException {
        writeBootstrapSource(
                tempDir,
                "weave/BadWeave.java",
                "package dev.turboism.bootstrap.weave;\n\n"
                        + "import dev.turboism.bootstrap.policy.HookEnvironment;\n"
                        + "import dev.turboism.bootstrap.TurboismAgent;\n\n"
                        + "final class BadWeave {}\n");
        writeBootstrapSource(
                tempDir,
                "installer/render/BadInstaller.java",
                "package dev.turboism.bootstrap.installer.render;\n\n"
                        + "import dev.turboism.bootstrap.contributor.render.ShaderUniformHookContributor;\n"
                        + "import dev.turboism.bootstrap.TurboismAgent;\n\n"
                        + "final class BadInstaller {}\n");
        writeBootstrapSource(
                tempDir,
                "RootBad.java",
                "package dev.turboism.bootstrap;\n\n"
                        + "import dev.turboism.bootstrap.contributor.render.ShaderUniformHookContributor;\n\n"
                        + "final class RootBad {}\n");

        List<String> violations = RuntimeBoundaryScanner.checkBootstrapSubPackageBoundaries(tempDir, CLASSIFIED, RULES);
        assertEquals(5, violations.size(), () -> "Unexpected violations: " + violations);
        assertTrue(violations.stream()
                .anyMatch(v -> v.contains("BadWeave.java:3:") && v.contains("policy.HookEnvironment")));
        assertTrue(violations.stream().anyMatch(v -> v.contains("BadWeave.java:4:") && v.contains("TurboismAgent")));
        assertTrue(violations.stream()
                .anyMatch(v -> v.contains("BadInstaller.java:3:")
                        && v.contains("contributor.render.ShaderUniformHookContributor")));
        assertTrue(
                violations.stream().anyMatch(v -> v.contains("BadInstaller.java:4:") && v.contains("TurboismAgent")));
        assertTrue(violations.stream()
                .anyMatch(v -> v.contains("RootBad.java:3:") && v.contains("META-INF/turboism/hooks")));
    }

    private static void writeBootstrapSource(Path rootDir, String relative, String content) throws IOException {
        Path file = rootDir.resolve("bootstrap/src/main/java/dev/turboism/bootstrap")
                .resolve(relative);
        Files.createDirectories(file.getParent());
        Files.writeString(file, content, StandardCharsets.UTF_8);
    }
}
