package dev.turboism.mapping.verification;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.fasterxml.jackson.databind.JsonNode;
import dev.turboism.runtime.json.RuntimeJson;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.Opcodes;

/**
 * Verifies every resolved class entry in {@code host-class-catalog.json}, {@code host-symbols.json},
 * all {@code target-classes/*.json} tables, and all {@code bytecode-contracts/*.json} contracts
 * against every reviewed {@code Live2D_Cubism.jar}.
 */
final class HostTableReviewedArtifactsTest {

    @Test
    void everyResolvedHostTableClassExistsInEveryReviewedCubismJar() throws Exception {
        final Map<String, HostTableJarVerifier.JarInventory> inventoriesByVersion = loadReviewedInventories();
        try {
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
            closeAll(inventoriesByVersion);
        }
    }

    @Test
    void everyBytecodeContractMatchesReviewedCubismJarsAndCoverageBaseline() throws Exception {
        final Map<String, HostTableJarVerifier.JarInventory> inventoriesByVersion = loadReviewedInventories();
        try {
            final Path projectRoot = EditorSelectorContractTestPaths.projectRoot();
            final Path resourcesRoot = projectRoot.resolve("runtime/src/main/resources/dev/turboism");
            final Path bytecodeContractsDir = resourcesRoot.resolve("mapping/bytecode-contracts");
            final Path baselinePath =
                    projectRoot.resolve("scripts/verification-sources/bytecode-contract-coverage-baseline.json");
            assertTrue(Files.isRegularFile(baselinePath), "Missing coverage baseline manifest: " + baselinePath);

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

            final BytecodeContractJarVerifier.VerificationResult contractResult =
                    BytecodeContractJarVerifier.verifyInventories(inventoriesByVersion, bytecodeContracts);
            assertTrue(contractResult.isSuccess(), contractResult.formatFailureSummary());
            assertEquals(bytecodeContracts.size(), contractResult.contractsChecked());
            assertTrue(
                    contractResult.concreteChecksPerformed() > 0,
                    "Expected positive concrete ASM checks across reviewed Cubism JARs");

            final BytecodeContractJarVerifier.BaselineCheckResult baselineResult =
                    BytecodeContractJarVerifier.verifyBaseline(contractResult, baselinePath);
            assertTrue(baselineResult.isSuccess(), baselineResult.formatFailureSummary());
        } finally {
            closeAll(inventoriesByVersion);
        }
    }

    @Test
    void everyDomainUndoTargetClassMatchSubtypesMatchesJarAbstractModifierAcrossAllReviewedJars() throws Exception {
        final Map<String, HostTableJarVerifier.JarInventory> inventoriesByVersion = loadReviewedInventories();
        try {
            final Path projectRoot = EditorSelectorContractTestPaths.projectRoot();
            final Path domainsPath = projectRoot.resolve(
                    "runtime/src/main/resources/dev/turboism/adapter/cubism/editor-history-domains.json");
            assertTrue(Files.isRegularFile(domainsPath), "Missing editor-history-domains.json: " + domainsPath);

            final JsonNode root = RuntimeJson.strict().readTree(domainsPath.toFile());
            final JsonNode targetsNode = root.path("targets");
            assertTrue(targetsNode.isArray() && !targetsNode.isEmpty(), "Expected non-empty targets array");

            record TargetRuleSpec(String targetType, String classAlias, boolean matchSubtypes) {}
            final List<TargetRuleSpec> rules = new ArrayList<>();
            for (final JsonNode target : targetsNode) {
                rules.add(new TargetRuleSpec(
                        target.path("targetType").asText(),
                        target.path("classAlias").asText(),
                        target.path("matchSubtypes").asBoolean(false)));
            }

            final Map<String, Integer> checkedVersionsByTarget = new LinkedHashMap<>();
            final Map<String, List<String>> abstractVersionsByTarget = new LinkedHashMap<>();
            for (final TargetRuleSpec rule : rules) {
                checkedVersionsByTarget.put(rule.targetType(), 0);
                abstractVersionsByTarget.put(rule.targetType(), new ArrayList<>());
            }

            final StaticVerificationRecordLoader recordLoader = new StaticVerificationRecordLoader();
            for (final Map.Entry<String, HostTableJarVerifier.JarInventory> entry : inventoriesByVersion.entrySet()) {
                final String version = entry.getKey();
                final HostTableJarVerifier.JarInventory inventory = entry.getValue();
                final Path recordPath =
                        projectRoot.resolve("build/generated/verification/cubism-" + version + "-editor-model.json");
                assertTrue(Files.isRegularFile(recordPath), "Missing verification record: " + recordPath);
                final StaticVerificationRecord record =
                        recordLoader.load(recordPath).record();
                final Map<String, String> ownerByAlias = new LinkedHashMap<>();
                for (final StaticSelector selector : record.selectors()) {
                    ownerByAlias.put(selector.alias(), selector.ownerInternalName());
                }

                for (final TargetRuleSpec rule : rules) {
                    final String owner = ownerByAlias.get(rule.classAlias());
                    if (owner == null) {
                        continue;
                    }
                    final int access = inventory.readClassAccess(owner);
                    assertTrue(
                            access != -1,
                            "Class " + owner + " for " + rule.targetType() + " (" + rule.classAlias()
                                    + ") not found in Cubism " + version);
                    checkedVersionsByTarget.merge(rule.targetType(), 1, Integer::sum);
                    if ((access & Opcodes.ACC_ABSTRACT) != 0) {
                        abstractVersionsByTarget.get(rule.targetType()).add(version);
                    }
                }
            }

            for (final TargetRuleSpec rule : rules) {
                final int checkedVersions = checkedVersionsByTarget.get(rule.targetType());
                assertTrue(
                        checkedVersions > 0,
                        "Expected " + rule.targetType() + " (" + rule.classAlias()
                                + ") to resolve in at least one reviewed Cubism JAR");
                final List<String> abstractVersions = abstractVersionsByTarget.get(rule.targetType());
                final boolean observedAbstract = !abstractVersions.isEmpty();
                assertEquals(
                        observedAbstract,
                        rule.matchSubtypes(),
                        () -> "Domain target " + rule.targetType() + " (" + rule.classAlias()
                                + ") has matchSubtypes=" + rule.matchSubtypes() + " but observed ACC_ABSTRACT="
                                + observedAbstract + " (abstract in " + abstractVersions + ")");
            }
        } finally {
            closeAll(inventoriesByVersion);
        }
    }

    private static Map<String, HostTableJarVerifier.JarInventory> loadReviewedInventories() throws IOException {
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
            return inventoriesByVersion;
        } catch (IOException | RuntimeException | Error failure) {
            closeAll(inventoriesByVersion);
            throw failure;
        }
    }

    private static void closeAll(final Map<String, HostTableJarVerifier.JarInventory> inventoriesByVersion)
            throws IOException {
        for (HostTableJarVerifier.JarInventory inventory : inventoriesByVersion.values()) {
            inventory.close();
        }
    }
}
