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
 * and all 56 {@code target-classes/*.json} tables against every reviewed {@code Live2D_Cubism.jar}.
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

            final List<Path> targetClassTables;
            try (Stream<Path> stream = Files.list(targetClassesDir)) {
                targetClassTables = stream.filter(
                                p -> p.getFileName().toString().endsWith(".json"))
                        .sorted()
                        .toList();
            }
            assertTrue(!targetClassTables.isEmpty(), "Expected target-classes JSON tables under " + targetClassesDir);

            final HostTableJarVerifier.VerificationResult result = HostTableJarVerifier.verifyInventories(
                    inventoriesByVersion, catalogPath, hostSymbolsPath, targetClassTables, memberBindingsPath);
            assertTrue(result.isSuccess(), result.formatFailureSummary());
        } finally {
            for (HostTableJarVerifier.JarInventory inventory : inventoriesByVersion.values()) {
                inventory.close();
            }
        }
    }
}
