package dev.turboism.mapping.verification;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.Opcodes;

/**
 * Verifies every resolved class entry in {@code host-class-catalog.json}, {@code host-symbols.json},
 * all {@code target-classes/*.json} tables, all {@code bytecode-contracts/*.json} contracts,
 * {@code editor-history-domains.json}, and {@code editor-history-closure-rules.json} against every
 * reviewed {@code Live2D_Cubism.jar}.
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
    void everyEditorHistoryDomainTargetMatchesAbstractnessAcrossAllReviewedCubismJars() throws Exception {
        final Map<String, HostTableJarVerifier.JarInventory> inventoriesByVersion = loadReviewedInventories();
        try {
            final ObjectMapper mapper = new ObjectMapper();
            final Path projectRoot = EditorSelectorContractTestPaths.projectRoot();
            final Path domainsPath = projectRoot.resolve(
                    "runtime/src/main/resources/dev/turboism/adapter/cubism/editor-history-domains.json");
            assertTrue(Files.isRegularFile(domainsPath), "Missing editor-history-domains.json: " + domainsPath);

            final Map<String, Map<String, String>> classOwnersByVersion = new LinkedHashMap<>();
            for (final String version : inventoriesByVersion.keySet()) {
                final Path recordPath =
                        projectRoot.resolve("build/generated/verification/cubism-" + version + "-editor-model.json");
                assertTrue(Files.isRegularFile(recordPath), "Missing verification record: " + recordPath);
                final JsonNode recordRoot = mapper.readTree(Files.readString(recordPath));
                final Map<String, String> owners = new LinkedHashMap<>();
                for (final JsonNode selector : recordRoot.path("selectors")) {
                    if ("class".equals(selector.path("kind").asText(""))) {
                        final String alias = selector.path("alias").asText("");
                        final String owner = selector.path("ownerInternalName").asText("");
                        if (!alias.isEmpty() && !owner.isEmpty()) {
                            owners.put(alias, owner);
                        }
                    }
                }
                classOwnersByVersion.put(version, owners);
            }

            final JsonNode domainsRoot = mapper.readTree(Files.readString(domainsPath));
            final JsonNode targets = domainsRoot.path("targets");
            assertTrue(
                    targets.isArray() && !targets.isEmpty(), "Expected targets array in editor-history-domains.json");

            for (final JsonNode target : targets) {
                final String targetType = target.path("targetType").asText();
                final String classAlias = target.path("classAlias").asText();
                final boolean declaredMatchSubtypes =
                        target.path("matchSubtypes").asBoolean(false);
                int versionsFound = 0;
                boolean abstractInAnyVersion = false;
                for (final Map.Entry<String, HostTableJarVerifier.JarInventory> entry :
                        inventoriesByVersion.entrySet()) {
                    final String version = entry.getKey();
                    final String owner = classOwnersByVersion.get(version).get(classAlias);
                    if (owner == null) {
                        continue;
                    }
                    versionsFound++;
                    final Integer access = entry.getValue().readClassAccess(owner);
                    assertTrue(
                            access != null,
                            "Class " + owner + " for alias " + classAlias + " missing from Cubism " + version + " JAR");
                    if ((access & Opcodes.ACC_ABSTRACT) != 0) {
                        abstractInAnyVersion = true;
                    }
                }
                assertTrue(
                        versionsFound > 0,
                        "Domain target " + targetType + " alias " + classAlias
                                + " not present in any reviewed version");
                assertEquals(
                        abstractInAnyVersion,
                        declaredMatchSubtypes,
                        "Domain target "
                                + targetType
                                + " ("
                                + classAlias
                                + ") matchSubtypes must equal ACC_ABSTRACT across reviewed Cubism JARs");
            }
        } finally {
            closeAll(inventoriesByVersion);
        }
    }

    @Test
    void everyEditorHistoryClosureRuleMatchesReviewedCubismJars() throws Exception {
        final Map<String, HostTableJarVerifier.JarInventory> inventoriesByVersion = loadReviewedInventories();
        try {
            final Path projectRoot = EditorSelectorContractTestPaths.projectRoot();
            final Path closureRulesPath = projectRoot.resolve(
                    "runtime/src/main/resources/dev/turboism/adapter/cubism/editor-history-closure-rules.json");
            assertTrue(
                    Files.isRegularFile(closureRulesPath),
                    "Missing editor-history-closure-rules.json: " + closureRulesPath);

            final ClosureRuleJarVerifier.VerificationResult result =
                    ClosureRuleJarVerifier.verifyInventories(inventoriesByVersion, closureRulesPath);
            assertTrue(result.isSuccess(), result.formatFailureSummary());
            assertEquals(ReviewedHostArtifacts.all().size(), result.versionsChecked());
            assertTrue(result.rulesChecked() > 0, "Expected at least one closure rule in catalog");
            assertTrue(
                    result.classMappingsChecked() > 0,
                    "Expected positive (version, closureClass) mappings across reviewed Cubism JARs");
            assertTrue(
                    result.captureFieldRulesChecked() > 0 && result.captureFieldChecksPerformed() > 0,
                    "Expected positive captureField checks across reviewed Cubism JARs");
            System.out.println(result.formatSuccessSummary());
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
