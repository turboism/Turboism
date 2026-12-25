package dev.turboism.mapping.verification;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * Verifies every resolved class entry in {@code host-class-catalog.json}, {@code host-symbols.json},
 * all {@code target-classes/*.json} tables, and all {@code bytecode-contracts/*.json} contracts
 * against every reviewed {@code Live2D_Cubism.jar}.
 */
final class HostTableReviewedArtifactsTest {

    @Test
    void everyResolvedHostTableClassExistsInEveryReviewedCubismJar() throws Exception {
        final String root = System.getProperty("turboism.cubismRefRoot", "");
        assumeTrue(!root.isBlank(), "Run :runtime:hostTableArtifactTest with TURBOISM_CUBISM_REF_ROOT set");

        final Path refRoot = Path.of(root);
        final Map<String, HostTableJarVerifier.JarInventory> inventoriesByVersion = new LinkedHashMap<>();
        try {
            for (var artifact : ReviewedHostArtifacts.all()) {
                final String version =
                        ReviewedHostArtifacts.cubismVersionOf(artifact).orElseThrow();
                final Path jarPath = refRoot.resolve(version).resolve("Live2D_Cubism.jar");
                assertTrue(Files.isRegularFile(jarPath), "Missing reviewed Cubism JAR: " + jarPath);
                inventoriesByVersion.put(version, HostTableJarVerifier.JarInventory.fromJar(jarPath));
            }
            assertEquals(ReviewedHostArtifacts.all().size(), inventoriesByVersion.size());

            final Path projectRoot = EditorSelectorContractTestPaths.projectRoot();
            final Path resourcesRoot = projectRoot.resolve("runtime/src/main/resources/dev/turboism");
            final Path catalogPath = resourcesRoot.resolve("mapping/host-class-catalog.json");
            final Path hostSymbolsPath = resourcesRoot.resolve("mapping/host-symbols.json");
            final Path targetClassesDir = resourcesRoot.resolve("adapter/cubism/target-classes");
            final Path memberBindingsPath =
                    projectRoot.resolve("scripts/verification-sources/host-table-member-bindings.json");
            assertTrue(
                    Files.isRegularFile(memberBindingsPath), "Missing member bindings sidecar: " + memberBindingsPath);
            final Path bytecodeContractsDir = resourcesRoot.resolve("mapping/bytecode-contracts");
            final Path coverageBaselinePath =
                    projectRoot.resolve("scripts/verification-sources/bytecode-contract-coverage-baseline.json");
            assertTrue(
                    Files.isRegularFile(coverageBaselinePath),
                    "Missing bytecode contract coverage baseline: " + coverageBaselinePath);

            final List<Path> targetClassTables;
            try (Stream<Path> stream = Files.list(targetClassesDir)) {
                targetClassTables = stream.filter(
                                p -> p.getFileName().toString().endsWith(".json"))
                        .sorted()
                        .toList();
            }
            assertTrue(!targetClassTables.isEmpty(), "Expected target-classes JSON tables under " + targetClassesDir);

            final List<Path> bytecodeContracts;
            try (Stream<Path> stream = Files.list(bytecodeContractsDir)) {
                bytecodeContracts = stream.filter(
                                p -> p.getFileName().toString().endsWith(".json"))
                        .sorted()
                        .toList();
            }
            assertTrue(
                    !bytecodeContracts.isEmpty(),
                    "Expected bytecode-contracts JSON files under " + bytecodeContractsDir);

            final HostTableJarVerifier.VerificationResult result = HostTableJarVerifier.verifyInventories(
                    inventoriesByVersion, catalogPath, hostSymbolsPath, targetClassTables, memberBindingsPath);
            assertTrue(result.isSuccess(), result.formatFailureSummary());

            verifyBytecodeContractsAndBaseline(inventoriesByVersion, bytecodeContracts, coverageBaselinePath);
        } finally {
            for (HostTableJarVerifier.JarInventory inventory : inventoriesByVersion.values()) {
                inventory.close();
            }
        }
    }

    @Test
    void everyBytecodeContractVerifiesAgainstReviewedJarsAndMatchesCoverageBaseline() throws Exception {
        final String root = System.getProperty("turboism.cubismRefRoot", "");
        assumeTrue(!root.isBlank(), "Run :runtime:hostTableArtifactTest with TURBOISM_CUBISM_REF_ROOT set");

        final Path refRoot = Path.of(root);
        final Map<String, HostTableJarVerifier.JarInventory> inventoriesByVersion = new LinkedHashMap<>();
        try {
            for (var artifact : ReviewedHostArtifacts.all()) {
                final String version =
                        ReviewedHostArtifacts.cubismVersionOf(artifact).orElseThrow();
                final Path jarPath = refRoot.resolve(version).resolve("Live2D_Cubism.jar");
                assertTrue(Files.isRegularFile(jarPath), "Missing reviewed Cubism JAR: " + jarPath);
                inventoriesByVersion.put(version, HostTableJarVerifier.JarInventory.fromJar(jarPath));
            }
            assertEquals(ReviewedHostArtifacts.all().size(), inventoriesByVersion.size());

            final Path projectRoot = EditorSelectorContractTestPaths.projectRoot();
            final Path bytecodeContractsDir =
                    projectRoot.resolve("runtime/src/main/resources/dev/turboism/mapping/bytecode-contracts");
            final Path coverageBaselinePath =
                    projectRoot.resolve("scripts/verification-sources/bytecode-contract-coverage-baseline.json");
            assertTrue(
                    Files.isRegularFile(coverageBaselinePath),
                    "Missing bytecode contract coverage baseline: " + coverageBaselinePath);

            final List<Path> bytecodeContracts;
            try (Stream<Path> stream = Files.list(bytecodeContractsDir)) {
                bytecodeContracts = stream.filter(
                                p -> p.getFileName().toString().endsWith(".json"))
                        .sorted()
                        .toList();
            }
            assertTrue(
                    !bytecodeContracts.isEmpty(),
                    "Expected bytecode-contracts JSON files under " + bytecodeContractsDir);

            verifyBytecodeContractsAndBaseline(inventoriesByVersion, bytecodeContracts, coverageBaselinePath);
        } finally {
            for (HostTableJarVerifier.JarInventory inventory : inventoriesByVersion.values()) {
                inventory.close();
            }
        }
    }

    private static void verifyBytecodeContractsAndBaseline(
            final Map<String, HostTableJarVerifier.JarInventory> inventoriesByVersion,
            final List<Path> bytecodeContracts,
            final Path coverageBaselinePath)
            throws Exception {
        final BytecodeContractJarVerifier.VerificationResult contractResult =
                BytecodeContractJarVerifier.verifyInventories(inventoriesByVersion, bytecodeContracts);
        assertTrue(contractResult.isSuccess(), contractResult.formatFailureSummary());
        assertEquals(bytecodeContracts.size(), contractResult.contractsChecked());
        assertTrue(
                contractResult.concreteChecksPerformed() > 0,
                "Expected concrete 21-JAR ASM checks across verified bytecode contracts");

        final BytecodeContractJarVerifier.CoverageBaseline baseline =
                BytecodeContractJarVerifier.CoverageBaseline.load(coverageBaselinePath);
        final BytecodeContractJarVerifier.BaselineVerificationResult baselineResult =
                BytecodeContractJarVerifier.verifyAgainstBaseline(contractResult, baseline);
        assertTrue(baselineResult.isSuccess(), baselineResult.formatFailureSummary());
    }
}
