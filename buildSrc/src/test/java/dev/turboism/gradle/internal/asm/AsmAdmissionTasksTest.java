package dev.turboism.gradle.internal.asm;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import org.gradle.api.GradleException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Unit tests for the typed ASM supply-chain admission tasks and fail-closed coverage checks.
 */
class AsmAdmissionTasksTest {

    @TempDir
    Path tempDir;

    @Test
    void dependencyModelAcceptsSingleAdmittedRuntimeAsmAndMavenCentral() {
        List<AsmAdmissionSnapshots.DeclaredDependencySnapshot> declared = List.of(
                new AsmAdmissionSnapshots.DeclaredDependencySnapshot(
                        ":runtime",
                        "implementation",
                        AsmAdmissionSnapshots.ADMITTED_ASM_GROUP,
                        AsmAdmissionSnapshots.ADMITTED_ASM_MODULE,
                        AsmAdmissionSnapshots.ADMITTED_ASM_VERSION),
                new AsmAdmissionSnapshots.DeclaredDependencySnapshot(
                        ":sdk", "api", "org.jetbrains", "annotations", "24.1.0"));
        List<AsmAdmissionSnapshots.RepositorySnapshot> repos = List.of(new AsmAdmissionSnapshots.RepositorySnapshot(
                ":runtime", "MavenRepo", true, "https://repo.maven.apache.org/maven2"));

        assertDoesNotThrow(() -> CheckAsmDependencyModelTask.evaluate(declared, repos));
    }

    @Test
    void dependencyModelRejectsForbiddenAgentAndUnadmittedAsmAndNonCentralRepo() {
        List<AsmAdmissionSnapshots.RepositorySnapshot> centralRepo =
                List.of(new AsmAdmissionSnapshots.RepositorySnapshot(
                        ":runtime", "MavenRepo", true, "https://repo.maven.apache.org/maven2"));

        GradleException forbidden = assertThrows(
                GradleException.class,
                () -> CheckAsmDependencyModelTask.evaluate(
                        List.of(new AsmAdmissionSnapshots.DeclaredDependencySnapshot(
                                ":runtime",
                                "implementation",
                                AsmAdmissionSnapshots.FORBIDDEN_AGENT_GROUP,
                                "byte-buddy",
                                "1.14.0")),
                        centralRepo));
        assertTrue(forbidden.getMessage().contains(AsmAdmissionSnapshots.FORBIDDEN_AGENT_NAME));

        GradleException wrongAsm = assertThrows(
                GradleException.class,
                () -> CheckAsmDependencyModelTask.evaluate(
                        List.of(new AsmAdmissionSnapshots.DeclaredDependencySnapshot(
                                ":bootstrap",
                                "implementation",
                                AsmAdmissionSnapshots.ADMITTED_ASM_GROUP,
                                AsmAdmissionSnapshots.ADMITTED_ASM_MODULE,
                                AsmAdmissionSnapshots.ADMITTED_ASM_VERSION)),
                        centralRepo));
        assertTrue(wrongAsm.getMessage().contains("Only :runtime implementation("));

        GradleException missingAsm =
                assertThrows(GradleException.class, () -> CheckAsmDependencyModelTask.evaluate(List.of(), centralRepo));
        assertTrue(missingAsm.getMessage().contains("Expected exactly one admitted ASM dependency"));

        List<AsmAdmissionSnapshots.DeclaredDependencySnapshot> validDeclared =
                List.of(new AsmAdmissionSnapshots.DeclaredDependencySnapshot(
                        ":runtime",
                        "implementation",
                        AsmAdmissionSnapshots.ADMITTED_ASM_GROUP,
                        AsmAdmissionSnapshots.ADMITTED_ASM_MODULE,
                        AsmAdmissionSnapshots.ADMITTED_ASM_VERSION));
        GradleException badRepo = assertThrows(
                GradleException.class,
                () -> CheckAsmDependencyModelTask.evaluate(
                        validDeclared,
                        List.of(new AsmAdmissionSnapshots.RepositorySnapshot(
                                ":runtime", "Mirror", true, "https://example.invalid/maven2"))));
        assertTrue(badRepo.getMessage().contains("Only Maven Central is admitted"));
    }

    @Test
    void resolvedGraphAcceptsValidSnapshotsAndFailsClosedOnMissingCoverageOrViolations() {
        AsmAdmissionSnapshots.Coordinate asm = new AsmAdmissionSnapshots.Coordinate(
                AsmAdmissionSnapshots.ADMITTED_ASM_GROUP,
                AsmAdmissionSnapshots.ADMITTED_ASM_MODULE,
                AsmAdmissionSnapshots.ADMITTED_ASM_VERSION);
        AsmAdmissionSnapshots.ResolvedConfigurationSnapshot runtimeSnapshot =
                new AsmAdmissionSnapshots.ResolvedConfigurationSnapshot(
                        ":runtime", "runtimeClasspath", List.of(asm), List.of(asm));
        AsmAdmissionSnapshots.ResolvedConfigurationSnapshot sdkSnapshot =
                new AsmAdmissionSnapshots.ResolvedConfigurationSnapshot(
                        ":sdk", "compileClasspath", List.of(), List.of());

        assertEquals(
                List.of(),
                CheckResolvedBytecodeDependencyGraphTask.evaluate(
                        List.of(runtimeSnapshot, sdkSnapshot), Set.of(":runtime", ":sdk")));

        List<String> missingProjectViolations =
                CheckResolvedBytecodeDependencyGraphTask.evaluate(List.of(runtimeSnapshot), Set.of(":runtime", ":sdk"));
        assertTrue(missingProjectViolations.stream().anyMatch(msg -> msg.contains("missed production projects")));

        AsmAdmissionSnapshots.Coordinate badAsm = new AsmAdmissionSnapshots.Coordinate(
                AsmAdmissionSnapshots.ADMITTED_ASM_GROUP, "asm-tree", AsmAdmissionSnapshots.ADMITTED_ASM_VERSION);
        AsmAdmissionSnapshots.ResolvedConfigurationSnapshot badRuntime =
                new AsmAdmissionSnapshots.ResolvedConfigurationSnapshot(
                        ":runtime", "runtimeClasspath", List.of(asm, badAsm), List.of(asm, badAsm));
        List<String> asmViolations =
                CheckResolvedBytecodeDependencyGraphTask.evaluate(List.of(badRuntime), Set.of(":runtime"));
        assertTrue(asmViolations.stream().anyMatch(msg -> msg.contains("unadmitted")));
    }

    @Test
    void productionClassesCoverageFailsClosedOnMissingOrEmptyDirectories() throws IOException {
        Path runtimeClasses = tempDir.resolve("runtime-classes");
        Path sdkClasses = tempDir.resolve("sdk-classes");
        Files.createDirectories(runtimeClasses);
        Files.createDirectories(sdkClasses);
        Files.write(runtimeClasses.resolve("Sample.class"), new byte[] {0x00});
        Files.write(sdkClasses.resolve("Sdk.class"), new byte[] {0x00});

        assertDoesNotThrow(() -> AsmAdmissionSnapshots.verifyProductionClassesCoverage(
                Set.of(":runtime", ":sdk"),
                Set.of(":runtime", ":sdk"),
                List.of(runtimeClasses.toFile(), sdkClasses.toFile())));

        GradleException shrunk = assertThrows(
                GradleException.class,
                () -> AsmAdmissionSnapshots.verifyProductionClassesCoverage(
                        Set.of(":runtime", ":sdk"), Set.of(":runtime"), List.of(runtimeClasses.toFile())));
        assertTrue(shrunk.getMessage().contains("coverage shrunk"));

        Path emptyClasses = tempDir.resolve("empty-classes");
        Files.createDirectories(emptyClasses);
        GradleException emptyDir = assertThrows(
                GradleException.class,
                () -> AsmAdmissionSnapshots.verifyProductionClassesCoverage(
                        Set.of(":runtime", ":sdk"),
                        Set.of(":runtime", ":sdk"),
                        List.of(runtimeClasses.toFile(), emptyClasses.toFile())));
        assertTrue(emptyDir.getMessage().contains("missing or empty"));

        GradleException zeroModules = assertThrows(
                GradleException.class,
                () -> AsmAdmissionSnapshots.verifyProductionClassesCoverage(Set.of(), Set.of(), List.<File>of()));
        assertTrue(zeroModules.getMessage().contains("zero production Java modules"));
    }
}
