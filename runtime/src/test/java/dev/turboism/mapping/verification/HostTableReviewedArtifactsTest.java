package dev.turboism.mapping.verification;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.turboism.mapping.verification.contract.ReviewedHostArtifacts;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.FieldVisitor;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/**
 * Verifies every resolved class entry in {@code host-class-catalog.json}, {@code host-symbols.json},
 * all {@code target-classes/*.json} tables, all {@code host-bindings/*.json} tables, all
 * {@code bytecode-contracts/*.json} contracts, {@code editor-history-domains.json},
 * {@code editor-history-closure-rules.json}, and {@code editor-history-enums.json} against every
 * reviewed {@code Live2D_Cubism.jar}.
 */
@ReviewedCubismArtifactTest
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
            final Path descriptorBaselinePath =
                    projectRoot.resolve("scripts/verification-sources/host-table-descriptor-coverage-baseline.json");
            assertTrue(
                    Files.isRegularFile(memberBindingsPath), "Missing member bindings sidecar: " + memberBindingsPath);
            assertTrue(
                    Files.isRegularFile(descriptorBaselinePath),
                    "Missing descriptor coverage baseline: " + descriptorBaselinePath);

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

            final HostTableJarVerifier.DescriptorBaselineCheckResult baselineResult =
                    HostTableJarVerifier.verifyDescriptorBaseline(result, descriptorBaselinePath);
            assertTrue(baselineResult.isSuccess(), baselineResult.formatFailureSummary());
        } finally {
            closeAll(inventoriesByVersion);
        }
    }

    @Test
    void everyDeclarativeHostBindingTableMatchesEveryReviewedCubismJar() throws Exception {
        final Map<String, HostTableJarVerifier.JarInventory> inventoriesByVersion = loadReviewedInventories();
        try {
            final Path projectRoot = EditorSelectorContractTestPaths.projectRoot();
            final Path resourcesRoot = projectRoot.resolve("runtime/src/main/resources/dev/turboism");
            final Path hostBindingsDir = resourcesRoot.resolve("mapping/host-bindings");
            final Path catalogPath = resourcesRoot.resolve("mapping/host-class-catalog.json");
            final Path hostSymbolsPath = resourcesRoot.resolve("mapping/host-symbols.json");
            final Path targetClassesDir = resourcesRoot.resolve("adapter/cubism/target-classes");
            final Path memberBindingsPath =
                    projectRoot.resolve("scripts/verification-sources/host-table-member-bindings.json");
            assertTrue(Files.isDirectory(hostBindingsDir), "Missing host-bindings directory: " + hostBindingsDir);

            final List<Path> bindingTables;
            try (Stream<Path> stream = Files.list(hostBindingsDir)) {
                bindingTables = stream.filter(p -> p.getFileName().toString().endsWith(".json"))
                        .sorted()
                        .toList();
            }
            assertTrue(!bindingTables.isEmpty(), "Expected host-bindings JSON tables under " + hostBindingsDir);

            final List<Path> targetClassTables;
            try (Stream<Path> stream = Files.list(targetClassesDir)) {
                targetClassTables = stream.filter(
                                p -> p.getFileName().toString().endsWith(".json"))
                        .sorted()
                        .toList();
            }

            final HostTableJarVerifier.VerificationResult result = HostTableJarVerifier.verifyHostBindingTables(
                    inventoriesByVersion,
                    bindingTables,
                    catalogPath,
                    hostSymbolsPath,
                    targetClassTables,
                    memberBindingsPath);
            assertTrue(result.isSuccess(), result.formatFailureSummary());
            assertEquals(ReviewedHostArtifacts.all().size(), result.versionsChecked());
            assertEquals(bindingTables.size(), result.tablesChecked());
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
            final Path bytecodeContractShapesDir =
                    projectRoot.resolve("runtime/src/test/resources/dev/turboism/mapping/bytecode-contract-shapes");
            final Path baselinePath =
                    projectRoot.resolve("scripts/verification-sources/bytecode-contract-coverage-baseline.json");
            final Path expectedShapeBaselinePath =
                    projectRoot.resolve("scripts/verification-sources/bytecode-contract-expected-shape-baseline.json");
            assertTrue(Files.isRegularFile(baselinePath), "Missing coverage baseline manifest: " + baselinePath);
            assertTrue(
                    Files.isRegularFile(expectedShapeBaselinePath),
                    "Missing expectedShape coverage baseline manifest: " + expectedShapeBaselinePath);
            assertTrue(
                    Files.isDirectory(bytecodeContractShapesDir),
                    "Missing bytecode-contract-shapes test fixtures dir: " + bytecodeContractShapesDir);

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
                    BytecodeContractJarVerifier.verifyInventories(
                            inventoriesByVersion, bytecodeContracts, bytecodeContractShapesDir);
            assertTrue(contractResult.isSuccess(), contractResult.formatFailureSummary());
            assertEquals(bytecodeContracts.size(), contractResult.contractsChecked());
            assertTrue(
                    contractResult.concreteChecksPerformed() > 0,
                    "Expected positive concrete ASM checks across reviewed Cubism JARs");

            final BytecodeContractJarVerifier.BaselineCheckResult baselineResult =
                    BytecodeContractJarVerifier.verifyBaseline(contractResult, baselinePath);
            assertTrue(baselineResult.isSuccess(), baselineResult.formatFailureSummary());

            final BytecodeContractJarVerifier.ExpectedShapeBaselineCheckResult expectedShapeBaselineResult =
                    BytecodeContractJarVerifier.verifyExpectedShapeBaseline(contractResult, expectedShapeBaselinePath);
            assertTrue(expectedShapeBaselineResult.isSuccess(), expectedShapeBaselineResult.formatFailureSummary());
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

    @Test
    void everyEditorHistoryEnumConstantMatchesReviewedCubismJars() throws Exception {
        final Map<String, HostTableJarVerifier.JarInventory> inventoriesByVersion = loadReviewedInventories();
        try {
            final ObjectMapper mapper = new ObjectMapper();
            final Path projectRoot = EditorSelectorContractTestPaths.projectRoot();
            final Path enumsPath = projectRoot.resolve(
                    "runtime/src/main/resources/dev/turboism/adapter/cubism/editor-history-enums.json");
            assertTrue(Files.isRegularFile(enumsPath), "Missing editor-history-enums.json: " + enumsPath);

            final JsonNode root = mapper.readTree(Files.readString(enumsPath));
            final JsonNode enumsNode = root.path("enums");
            assertTrue(enumsNode.isArray() && !enumsNode.isEmpty(), "Expected non-empty 'enums' array");

            for (final JsonNode enumSpec : enumsNode) {
                final String domain = enumSpec.path("domain").asText("");
                final String hostClass = enumSpec.path("hostClass").asText("");
                final String minVersion = enumSpec.path("minCubismVersion").asText("");
                final String internalName = hostClass.replace('.', '/');
                final Set<String> declaredConstants = new LinkedHashSet<>();
                enumSpec.path("values").fieldNames().forEachRemaining(declaredConstants::add);
                assertTrue(!declaredConstants.isEmpty(), "Expected declared constants for " + domain);

                final Set<String> observedConstants = new LinkedHashSet<>();
                for (final Map.Entry<String, HostTableJarVerifier.JarInventory> entry :
                        inventoriesByVersion.entrySet()) {
                    final String version = entry.getKey();
                    final byte[] bytes = entry.getValue().readClassBytes(internalName);
                    if (HostTableJarVerifier.compareVersions(version, minVersion) < 0) {
                        if (bytes == null) {
                            continue;
                        }
                    } else {
                        assertTrue(
                                bytes != null,
                                "Enum class "
                                        + hostClass
                                        + " ("
                                        + domain
                                        + ") missing from Cubism "
                                        + version
                                        + " JAR (minCubismVersion="
                                        + minVersion
                                        + ")");
                    }
                    final Set<String> jarConstants = new LinkedHashSet<>();
                    final boolean[] isEnumClass = {false};
                    new ClassReader(bytes)
                            .accept(
                                    new ClassVisitor(Opcodes.ASM9) {
                                        @Override
                                        public void visit(
                                                final int v,
                                                final int access,
                                                final String name,
                                                final String signature,
                                                final String superName,
                                                final String[] interfaces) {
                                            isEnumClass[0] = (access & Opcodes.ACC_ENUM) != 0;
                                        }

                                        @Override
                                        public FieldVisitor visitField(
                                                final int access,
                                                final String name,
                                                final String descriptor,
                                                final String signature,
                                                final Object value) {
                                            if ((access & Opcodes.ACC_ENUM) != 0) {
                                                jarConstants.add(name);
                                            }
                                            return null;
                                        }
                                    },
                                    ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
                    assertTrue(isEnumClass[0], "Expected ACC_ENUM on " + hostClass + " in Cubism " + version);
                    for (final String jarConstant : jarConstants) {
                        assertTrue(
                                declaredConstants.contains(jarConstant),
                                "Unmapped enum constant "
                                        + hostClass
                                        + "."
                                        + jarConstant
                                        + " in Cubism "
                                        + version
                                        + " (domain="
                                        + domain
                                        + ")");
                        observedConstants.add(jarConstant);
                    }
                }
                assertEquals(
                        observedConstants,
                        declaredConstants,
                        "Declared constants for "
                                + domain
                                + " ("
                                + hostClass
                                + ") must match union of constants observed across all reviewed Cubism JARs");
            }
        } finally {
            closeAll(inventoriesByVersion);
        }
    }

    @Test
    void serializeReadXmlHasConsistentSignatureAndNoEdtDependenciesAcrossAllReviewedCubismJars() throws Exception {
        final Map<String, HostTableJarVerifier.JarInventory> inventoriesByVersion = loadReviewedInventories();
        try {
            final Path verificationSrc = EditorSelectorContractTestPaths.projectRoot()
                    .resolve("compatibility/cubism/verification-src/editor-file-commands.json");
            final JsonNode root = new ObjectMapper().readTree(verificationSrc.toFile());
            String ownerInternalName = null;
            String memberName = null;
            String descriptor = null;
            for (JsonNode entry : root.path("selectors")) {
                final JsonNode base = entry.path("base");
                if ("cubism.editor-command.file.serialize.read-xml"
                        .equals(base.path("alias").asText(""))) {
                    ownerInternalName = base.path("ownerInternalName").asText("");
                    memberName = base.path("memberName").asText("");
                    descriptor = base.path("descriptor").asText("");
                    break;
                }
            }
            assertTrue(
                    ownerInternalName != null && !ownerInternalName.isBlank(),
                    "Missing cubism.editor-command.file.serialize.read-xml entry in " + verificationSrc);
            final String expectedOwner = ownerInternalName;
            final String expectedMember = memberName;
            final String expectedDescriptor = descriptor;

            int versionsVerified = 0;
            for (final Map.Entry<String, HostTableJarVerifier.JarInventory> entry : inventoriesByVersion.entrySet()) {
                final String version = entry.getKey();
                final HostTableJarVerifier.JarInventory inventory = entry.getValue();
                final byte[] serializerBytes = inventory.readClassBytes(expectedOwner);
                assertTrue(
                        serializerBytes != null && serializerBytes.length > 0,
                        "Missing " + expectedOwner + " in Cubism " + version);

                final boolean[] foundReadXml = {false};
                final boolean[] foundDeserializeDoc = {false};
                final List<String> uiDependencies = new ArrayList<>();
                new ClassReader(serializerBytes)
                        .accept(
                                new ClassVisitor(Opcodes.ASM9) {
                                    @Override
                                    public MethodVisitor visitMethod(
                                            final int access,
                                            final String name,
                                            final String desc,
                                            final String signature,
                                            final String[] exceptions) {
                                        final boolean isReadXml =
                                                expectedMember.equals(name) && expectedDescriptor.equals(desc);
                                        final boolean isDeserializeDoc = "deserializeDoc_exe".equals(name);
                                        if (isReadXml) {
                                            assertTrue(
                                                    (access & Opcodes.ACC_PUBLIC) != 0
                                                            && (access & Opcodes.ACC_FINAL) != 0
                                                            && (access & Opcodes.ACC_STATIC) == 0,
                                                    "Unexpected access flags on " + expectedOwner + "#" + name + desc
                                                            + " in Cubism " + version);
                                            foundReadXml[0] = true;
                                        }
                                        if (isDeserializeDoc) {
                                            foundDeserializeDoc[0] = true;
                                        }
                                        if (!isReadXml && !isDeserializeDoc) {
                                            return null;
                                        }
                                        return new UiDependencyScanner(
                                                version, expectedOwner + "#" + name + desc, uiDependencies);
                                    }
                                },
                                ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);

                assertTrue(
                        foundReadXml[0],
                        "Missing " + expectedOwner + "#" + expectedMember + expectedDescriptor + " in Cubism "
                                + version);
                assertTrue(
                        foundDeserializeDoc[0],
                        "Missing " + expectedOwner + "#deserializeDoc_exe in Cubism " + version);

                final String xmlReaderClass = "com/live2d/serialize/XmlReader";
                final byte[] xmlReaderBytes = inventory.readClassBytes(xmlReaderClass);
                assertTrue(
                        xmlReaderBytes != null && xmlReaderBytes.length > 0,
                        "Missing " + xmlReaderClass + " in Cubism " + version);
                new ClassReader(xmlReaderBytes)
                        .accept(
                                new ClassVisitor(Opcodes.ASM9) {
                                    @Override
                                    public MethodVisitor visitMethod(
                                            final int access,
                                            final String name,
                                            final String desc,
                                            final String signature,
                                            final String[] exceptions) {
                                        return new UiDependencyScanner(
                                                version, xmlReaderClass + "#" + name + desc, uiDependencies);
                                    }
                                },
                                ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);

                assertTrue(
                        uiDependencies.isEmpty(),
                        "SERIALIZE_READ_XML call graph must not reference Swing/AWT/EDT in Cubism "
                                + version
                                + ": "
                                + uiDependencies);
                versionsVerified++;
            }
            assertEquals(ReviewedHostArtifacts.all().size(), versionsVerified);
        } finally {
            closeAll(inventoriesByVersion);
        }
    }

    @Test
    void serializeGetXmlFromFileHasConsistentSignatureAndNoEdtDependenciesAcrossAllReviewedCubismJars()
            throws Exception {
        final Map<String, HostTableJarVerifier.JarInventory> inventoriesByVersion = loadReviewedInventories();
        try {
            final Path verificationSrc = EditorSelectorContractTestPaths.projectRoot()
                    .resolve("compatibility/cubism/verification-src/editor-file-commands.json");
            final JsonNode root = new ObjectMapper().readTree(verificationSrc.toFile());
            String ownerInternalName = null;
            String memberName = null;
            String descriptor = null;
            for (JsonNode entry : root.path("selectors")) {
                final JsonNode base = entry.path("base");
                if ("cubism.editor-command.file.serialize.get-xml-from-file"
                        .equals(base.path("alias").asText(""))) {
                    ownerInternalName = base.path("ownerInternalName").asText("");
                    memberName = base.path("memberName").asText("");
                    descriptor = base.path("descriptor").asText("");
                    break;
                }
            }
            assertTrue(
                    ownerInternalName != null && !ownerInternalName.isBlank(),
                    "Missing cubism.editor-command.file.serialize.get-xml-from-file entry in " + verificationSrc);
            final String expectedOwner = ownerInternalName;
            final String expectedMember = memberName;
            final String expectedDescriptor = descriptor;

            int versionsVerified = 0;
            for (final Map.Entry<String, HostTableJarVerifier.JarInventory> entry : inventoriesByVersion.entrySet()) {
                final String version = entry.getKey();
                final HostTableJarVerifier.JarInventory inventory = entry.getValue();
                final byte[] serializerBytes = inventory.readClassBytes(expectedOwner);
                assertTrue(
                        serializerBytes != null && serializerBytes.length > 0,
                        "Missing " + expectedOwner + " in Cubism " + version);

                final boolean[] foundGetXmlFromFile = {false};
                final List<String> uiDependencies = new ArrayList<>();
                new ClassReader(serializerBytes)
                        .accept(
                                new ClassVisitor(Opcodes.ASM9) {
                                    @Override
                                    public MethodVisitor visitMethod(
                                            final int access,
                                            final String name,
                                            final String desc,
                                            final String signature,
                                            final String[] exceptions) {
                                        if (!expectedMember.equals(name) || !expectedDescriptor.equals(desc)) {
                                            return null;
                                        }
                                        assertTrue(
                                                (access & Opcodes.ACC_PUBLIC) != 0
                                                        && (access & Opcodes.ACC_FINAL) != 0
                                                        && (access & Opcodes.ACC_STATIC) == 0,
                                                "Unexpected access flags on " + expectedOwner + "#" + name + desc
                                                        + " in Cubism " + version);
                                        foundGetXmlFromFile[0] = true;
                                        return new UiDependencyScanner(
                                                version, expectedOwner + "#" + name + desc, uiDependencies);
                                    }
                                },
                                ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);

                assertTrue(
                        foundGetXmlFromFile[0],
                        "Missing " + expectedOwner + "#" + expectedMember + expectedDescriptor + " in Cubism "
                                + version);

                final String archiveReaderClass = "com/live2d/serialize/archiver/ArchiveReader";
                final byte[] archiveReaderBytes = inventory.readClassBytes(archiveReaderClass);
                assertTrue(
                        archiveReaderBytes != null && archiveReaderBytes.length > 0,
                        "Missing " + archiveReaderClass + " in Cubism " + version);
                new ClassReader(archiveReaderBytes)
                        .accept(
                                new ClassVisitor(Opcodes.ASM9) {
                                    @Override
                                    public MethodVisitor visitMethod(
                                            final int access,
                                            final String name,
                                            final String desc,
                                            final String signature,
                                            final String[] exceptions) {
                                        return new UiDependencyScanner(
                                                version, archiveReaderClass + "#" + name + desc, uiDependencies);
                                    }
                                },
                                ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);

                assertTrue(
                        uiDependencies.isEmpty(),
                        "SERIALIZE_GET_XML_FROM_FILE call graph must not reference Swing/AWT/EDT in Cubism "
                                + version
                                + ": "
                                + uiDependencies);
                versionsVerified++;
            }
            assertEquals(ReviewedHostArtifacts.all().size(), versionsVerified);
        } finally {
            closeAll(inventoriesByVersion);
        }
    }

    @Test
    void animationDeserializationAndResourceRebindContractsMatchAllReviewedCubismJars() throws Exception {
        final Map<String, HostTableJarVerifier.JarInventory> inventoriesByVersion = loadReviewedInventories();
        try {
            final ObjectMapper mapper = new ObjectMapper();
            final Path projectRoot = EditorSelectorContractTestPaths.projectRoot();

            int versionsVerified = 0;
            int rebindVersions = 0;
            int verifyDefaultVersions = 0;
            int mainFrameCtrlVersions = 0;

            for (final Map.Entry<String, HostTableJarVerifier.JarInventory> entry : inventoriesByVersion.entrySet()) {
                final String version = entry.getKey();
                final HostTableJarVerifier.JarInventory inventory = entry.getValue();

                final Path recordPath = projectRoot.resolve(
                        "build/generated/verification/cubism-" + version + "-editor-file-commands.json");
                assertTrue(Files.isRegularFile(recordPath), "Missing verification record: " + recordPath);
                final JsonNode recordRoot = mapper.readTree(Files.readString(recordPath));
                final Map<String, JsonNode> selectorsByAlias = new LinkedHashMap<>();
                for (final JsonNode selector : recordRoot.path("selectors")) {
                    final String alias = selector.path("alias").asText("");
                    if (!alias.isEmpty()) {
                        selectorsByAlias.put(alias, selector);
                    }
                }

                // 1. Verify required 5.0.00+ selectors exist in record and JAR with exact signatures.
                final List<String> requiredAllVersionAliases = List.of(
                        "cubism.editor-command.file.animation.file-resolver.create",
                        "cubism.editor-command.file.animation.file-resolver.companion",
                        "cubism.editor-command.file.animation.file-resolver.key",
                        "cubism.editor-command.file.animation.file-resolver.set-saved-file",
                        "cubism.editor-command.file.animation.file-resolver.set-current-file",
                        "cubism.editor-command.file.animation.file-resolver.set-skip-all",
                        "cubism.editor-command.file.animation.file-resolver.set-interactive",
                        "cubism.editor-command.file.animation.setup",
                        "cubism.editor-command.file.resource-group.children",
                        "cubism.editor-command.file.resource-group.add-entry",
                        "cubism.editor-command.file.resource-group.remove",
                        "cubism.editor-command.file.resource.file-base");
                for (final String alias : requiredAllVersionAliases) {
                    final JsonNode sel = selectorsByAlias.get(alias);
                    assertTrue(sel != null, "Missing selector " + alias + " in Cubism " + version);
                    assertSelectorPresentInJar(inventory, version, sel);
                }

                final JsonNode resolverCreate =
                        selectorsByAlias.get("cubism.editor-command.file.animation.file-resolver.create");
                final JsonNode resolverCompanion =
                        selectorsByAlias.get("cubism.editor-command.file.animation.file-resolver.companion");
                final JsonNode resolverKey =
                        selectorsByAlias.get("cubism.editor-command.file.animation.file-resolver.key");
                final JsonNode resolverSetSkipAll =
                        selectorsByAlias.get("cubism.editor-command.file.animation.file-resolver.set-skip-all");
                final JsonNode resolverSetInteractive =
                        selectorsByAlias.get("cubism.editor-command.file.animation.file-resolver.set-interactive");
                final JsonNode resourceFileBase = selectorsByAlias.get("cubism.editor-command.file.resource.file-base");

                final String resolverOwner =
                        resolverCreate.path("ownerInternalName").asText("");
                final String companionFieldName =
                        resolverCompanion.path("memberName").asText("");
                final String companionFieldDesc =
                        resolverCompanion.path("descriptor").asText("");
                final String keyOwner = resolverKey.path("ownerInternalName").asText("");
                final String keyMethodName = resolverKey.path("memberName").asText("");
                final String keyMethodDesc = resolverKey.path("descriptor").asText("");
                final String resourceBaseOwner =
                        resourceFileBase.path("ownerInternalName").asText("");

                // 2. Verify ACResource_File.deserialize reads XmlReader.getClientProperty, resolves key via
                //    companion.key(), checks instanceof resolverOwner, and throws RuntimeException("Illegal state :_")
                //    if absent.
                final byte[] resourceBaseBytes = inventory.readClassBytes(resourceBaseOwner);
                assertTrue(
                        resourceBaseBytes != null && resourceBaseBytes.length > 0,
                        "Missing " + resourceBaseOwner + " in Cubism " + version);
                final boolean[] sawGetClientProperty = {false};
                final boolean[] sawCompanionRead = {false};
                final boolean[] sawKeyCall = {false};
                final boolean[] sawResolverInstanceOf = {false};
                final boolean[] sawIllegalStateLiteral = {false};
                final boolean[] sawRuntimeExceptionInit = {false};
                new ClassReader(resourceBaseBytes)
                        .accept(
                                new ClassVisitor(Opcodes.ASM9) {
                                    @Override
                                    public MethodVisitor visitMethod(
                                            final int access,
                                            final String name,
                                            final String desc,
                                            final String signature,
                                            final String[] exceptions) {
                                        if (!"deserialize".equals(name)
                                                || !"(Lorg/jdom/Element;Lcom/live2d/serialize/XmlReader;)V"
                                                        .equals(desc)) {
                                            return null;
                                        }
                                        return new MethodVisitor(Opcodes.ASM9) {
                                            @Override
                                            public void visitMethodInsn(
                                                    final int opcode,
                                                    final String owner,
                                                    final String mName,
                                                    final String mDesc,
                                                    final boolean isInterface) {
                                                if ("com/live2d/serialize/XmlReader".equals(owner)
                                                        && "getClientProperty".equals(mName)
                                                        && "()Ljava/util/HashMap;".equals(mDesc)) {
                                                    sawGetClientProperty[0] = true;
                                                }
                                                if (keyOwner.equals(owner)
                                                        && keyMethodName.equals(mName)
                                                        && keyMethodDesc.equals(mDesc)) {
                                                    sawKeyCall[0] = true;
                                                }
                                                if ("java/lang/RuntimeException".equals(owner)
                                                        && "<init>".equals(mName)
                                                        && "(Ljava/lang/String;)V".equals(mDesc)) {
                                                    sawRuntimeExceptionInit[0] = true;
                                                }
                                            }

                                            @Override
                                            public void visitFieldInsn(
                                                    final int opcode,
                                                    final String owner,
                                                    final String fName,
                                                    final String fDesc) {
                                                if (opcode == Opcodes.GETSTATIC
                                                        && resolverOwner.equals(owner)
                                                        && companionFieldName.equals(fName)
                                                        && companionFieldDesc.equals(fDesc)) {
                                                    sawCompanionRead[0] = true;
                                                }
                                            }

                                            @Override
                                            public void visitTypeInsn(final int opcode, final String type) {
                                                if (opcode == Opcodes.INSTANCEOF && resolverOwner.equals(type)) {
                                                    sawResolverInstanceOf[0] = true;
                                                }
                                            }

                                            @Override
                                            public void visitLdcInsn(final Object value) {
                                                if ("Illegal state :_".equals(value)) {
                                                    sawIllegalStateLiteral[0] = true;
                                                }
                                            }
                                        };
                                    }
                                },
                                ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
                assertTrue(
                        sawGetClientProperty[0],
                        resourceBaseOwner + "#deserialize must call XmlReader#getClientProperty in " + version);
                assertTrue(
                        sawCompanionRead[0] && sawKeyCall[0],
                        resourceBaseOwner + "#deserialize must resolve file-resolver key via companion in " + version);
                assertTrue(
                        sawResolverInstanceOf[0],
                        resourceBaseOwner + "#deserialize must check instanceof " + resolverOwner + " in " + version);
                assertTrue(
                        sawIllegalStateLiteral[0] && sawRuntimeExceptionInit[0],
                        resourceBaseOwner + "#deserialize must throw RuntimeException(\"Illegal state :_\") in "
                                + version);

                // 3. Verify file-resolver non-interactive skip-all short-circuit and main-frame lookup version split.
                final byte[] resolverBytes = inventory.readClassBytes(resolverOwner);
                assertTrue(
                        resolverBytes != null && resolverBytes.length > 0,
                        "Missing " + resolverOwner + " in Cubism " + version);
                final String skipAllMethodName =
                        resolverSetSkipAll.path("memberName").asText("");
                final String interactiveMethodName =
                        resolverSetInteractive.path("memberName").asText("");
                final String[] skipAllField = {null};
                final String[] interactiveField = {null};
                final boolean[] sawMainFrameCtrlInResolver = {false};
                final List<String> resolveMethodsChecked = new ArrayList<>();
                new ClassReader(resolverBytes)
                        .accept(
                                new ClassVisitor(Opcodes.ASM9) {
                                    @Override
                                    public MethodVisitor visitMethod(
                                            final int access,
                                            final String name,
                                            final String desc,
                                            final String signature,
                                            final String[] exceptions) {
                                        if (skipAllMethodName.equals(name) && "(Z)V".equals(desc)) {
                                            return new MethodVisitor(Opcodes.ASM9) {
                                                @Override
                                                public void visitFieldInsn(
                                                        final int opcode,
                                                        final String owner,
                                                        final String fName,
                                                        final String fDesc) {
                                                    if (opcode == Opcodes.PUTFIELD
                                                            && resolverOwner.equals(owner)
                                                            && "Z".equals(fDesc)) {
                                                        skipAllField[0] = fName;
                                                    }
                                                }
                                            };
                                        }
                                        if (interactiveMethodName.equals(name) && "(Z)V".equals(desc)) {
                                            return new MethodVisitor(Opcodes.ASM9) {
                                                @Override
                                                public void visitFieldInsn(
                                                        final int opcode,
                                                        final String owner,
                                                        final String fName,
                                                        final String fDesc) {
                                                    if (opcode == Opcodes.PUTFIELD
                                                            && resolverOwner.equals(owner)
                                                            && "Z".equals(fDesc)) {
                                                        interactiveField[0] = fName;
                                                    }
                                                }
                                            };
                                        }
                                        return null;
                                    }
                                },
                                ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
                assertTrue(
                        skipAllField[0] != null && interactiveField[0] != null,
                        "Expected boolean fields written by set-skip-all and set-interactive in " + version);
                assertTrue(
                        !skipAllField[0].equals(interactiveField[0]),
                        "set-skip-all and set-interactive must write distinct boolean fields in " + version);

                new ClassReader(resolverBytes)
                        .accept(
                                new ClassVisitor(Opcodes.ASM9) {
                                    @Override
                                    public MethodVisitor visitMethod(
                                            final int access,
                                            final String name,
                                            final String desc,
                                            final String signature,
                                            final String[] exceptions) {
                                        if (!"(Ljava/io/File;)Ljava/io/File;".equals(desc)) {
                                            return null;
                                        }
                                        return new MethodVisitor(Opcodes.ASM9) {
                                            private boolean sawSkipAllRead;
                                            private boolean sawSkipAllLiteral;

                                            @Override
                                            public void visitFieldInsn(
                                                    final int opcode,
                                                    final String owner,
                                                    final String fName,
                                                    final String fDesc) {
                                                if (opcode == Opcodes.GETFIELD
                                                        && resolverOwner.equals(owner)
                                                        && skipAllField[0].equals(fName)
                                                        && "Z".equals(fDesc)) {
                                                    sawSkipAllRead = true;
                                                }
                                            }

                                            @Override
                                            public void visitLdcInsn(final Object value) {
                                                if (value instanceof String s && s.contains("skip all recovered")) {
                                                    sawSkipAllLiteral = true;
                                                }
                                            }

                                            @Override
                                            public void visitMethodInsn(
                                                    final int opcode,
                                                    final String owner,
                                                    final String mName,
                                                    final String mDesc,
                                                    final boolean isInterface) {
                                                if ("getMainFrameCtrl".equals(mName)) {
                                                    sawMainFrameCtrlInResolver[0] = true;
                                                }
                                            }

                                            @Override
                                            public void visitEnd() {
                                                if (sawSkipAllRead && sawSkipAllLiteral) {
                                                    resolveMethodsChecked.add(name);
                                                }
                                            }
                                        };
                                    }
                                },
                                ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
                assertTrue(
                        !resolveMethodsChecked.isEmpty(),
                        "Expected file-resolver resolve method to check skip-all short-circuit in " + version);
                if (sawMainFrameCtrlInResolver[0]) {
                    mainFrameCtrlVersions++;
                }

                // 4. Verify importSceneRebindResources presence (5.0.03-5.3.05 = 18/21).
                final JsonNode rebindSel =
                        selectorsByAlias.get("cubism.editor-command.file.import-scene.rebind-resources");
                final boolean expectRebind = version.compareTo("5.0.03") >= 0;
                assertEquals(
                        expectRebind,
                        rebindSel != null,
                        "import-scene.rebind-resources presence mismatch in Cubism " + version);
                if (rebindSel != null) {
                    assertSelectorPresentInJar(inventory, version, rebindSel);
                    rebindVersions++;
                }

                // 5. Verify CAnimation.verify$default presence and native call site (5.3.00-5.3.05 = 6/6).
                final JsonNode verifyDefaultSel =
                        selectorsByAlias.get("cubism.editor-command.file.animation.verify-default");
                final boolean expectVerifyDefault = version.compareTo("5.3.00") >= 0;
                assertEquals(
                        expectVerifyDefault,
                        verifyDefaultSel != null,
                        "animation.verify-default presence mismatch in Cubism " + version);
                if (verifyDefaultSel != null) {
                    assertSelectorPresentInJar(inventory, version, verifyDefaultSel);
                    final JsonNode importInstanceSel =
                            selectorsByAlias.get("cubism.editor-command.file.import-scene.instance");
                    assertTrue(importInstanceSel != null, "Missing import-scene.instance in " + version);
                    final String importOwner =
                            importInstanceSel.path("ownerInternalName").asText("");
                    final String verifyOwner =
                            verifyDefaultSel.path("ownerInternalName").asText("");
                    final String verifyName =
                            verifyDefaultSel.path("memberName").asText("");
                    final String verifyDesc =
                            verifyDefaultSel.path("descriptor").asText("");
                    final byte[] importBytes = inventory.readClassBytes(importOwner);
                    assertTrue(importBytes != null && importBytes.length > 0, "Missing " + importOwner);
                    final boolean[] nativeCallsVerifyDefault = {false};
                    new ClassReader(importBytes)
                            .accept(
                                    new ClassVisitor(Opcodes.ASM9) {
                                        @Override
                                        public MethodVisitor visitMethod(
                                                final int access,
                                                final String name,
                                                final String desc,
                                                final String signature,
                                                final String[] exceptions) {
                                            return new MethodVisitor(Opcodes.ASM9) {
                                                @Override
                                                public void visitMethodInsn(
                                                        final int opcode,
                                                        final String owner,
                                                        final String mName,
                                                        final String mDesc,
                                                        final boolean isInterface) {
                                                    if (opcode == Opcodes.INVOKESTATIC
                                                            && verifyOwner.equals(owner)
                                                            && verifyName.equals(mName)
                                                            && verifyDesc.equals(mDesc)) {
                                                        nativeCallsVerifyDefault[0] = true;
                                                    }
                                                }
                                            };
                                        }
                                    },
                                    ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
                    assertTrue(
                            nativeCallsVerifyDefault[0],
                            "Expected native " + importOwner + " to call " + verifyOwner + "#" + verifyName
                                    + " in Cubism " + version);
                    verifyDefaultVersions++;
                }

                versionsVerified++;
            }

            assertEquals(ReviewedHostArtifacts.all().size(), versionsVerified);
            assertEquals(18, rebindVersions, "Expected importSceneRebindResources in 18 versions (5.0.03-5.3.05)");
            assertEquals(6, verifyDefaultVersions, "Expected CAnimation.verify$default in 6 versions (5.3.00-5.3.05)");
            assertEquals(
                    12,
                    mainFrameCtrlVersions,
                    "Expected getMainFrameCtrl reference in file-resolver across 5.1.02-5.3.05 (12 versions)");
        } finally {
            closeAll(inventoriesByVersion);
        }
    }

    private static void assertSelectorPresentInJar(
            final HostTableJarVerifier.JarInventory inventory, final String version, final JsonNode selector)
            throws IOException {
        final String alias = selector.path("alias").asText("");
        final String kind = selector.path("kind").asText("");
        final String owner = selector.path("ownerInternalName").asText("");
        final String member = selector.path("memberName").asText("");
        final String descriptor = selector.path("descriptor").asText("");
        final int requiredFlags = selector.path("requiredAccessFlags").asInt(0);
        final byte[] classBytes = inventory.readClassBytes(owner);
        assertTrue(
                classBytes != null && classBytes.length > 0,
                "Missing owner " + owner + " for " + alias + " in Cubism " + version);
        if ("class".equals(kind)) {
            return;
        }
        final boolean[] found = {false};
        new ClassReader(classBytes)
                .accept(
                        new ClassVisitor(Opcodes.ASM9) {
                            @Override
                            public FieldVisitor visitField(
                                    final int access,
                                    final String name,
                                    final String desc,
                                    final String signature,
                                    final Object value) {
                                if ("field".equals(kind)
                                        && member.equals(name)
                                        && descriptor.equals(desc)
                                        && (access & requiredFlags) == requiredFlags) {
                                    found[0] = true;
                                }
                                return null;
                            }

                            @Override
                            public MethodVisitor visitMethod(
                                    final int access,
                                    final String name,
                                    final String desc,
                                    final String signature,
                                    final String[] exceptions) {
                                if (("method".equals(kind)
                                                || "static_method".equals(kind)
                                                || "constructor".equals(kind))
                                        && member.equals(name)
                                        && descriptor.equals(desc)
                                        && (access & requiredFlags) == requiredFlags) {
                                    found[0] = true;
                                }
                                return null;
                            }
                        },
                        ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        assertTrue(
                found[0],
                "Missing " + kind + " " + owner + "#" + member + descriptor + " (flags=" + requiredFlags + ") for "
                        + alias + " in Cubism " + version);
    }

    private static final class UiDependencyScanner extends MethodVisitor {
        private final String version;
        private final String methodLabel;
        private final List<String> findings;

        UiDependencyScanner(final String version, final String methodLabel, final List<String> findings) {
            super(Opcodes.ASM9);
            this.version = version;
            this.methodLabel = methodLabel;
            this.findings = findings;
        }

        @Override
        public void visitMethodInsn(
                final int opcode,
                final String owner,
                final String name,
                final String descriptor,
                final boolean isInterface) {
            if (isUiOwner(owner)) {
                findings.add(version + ":" + methodLabel + " -> " + owner + "#" + name + descriptor);
            }
        }

        @Override
        public void visitFieldInsn(final int opcode, final String owner, final String name, final String descriptor) {
            if (isUiOwner(owner)) {
                findings.add(version + ":" + methodLabel + " -> field " + owner + "#" + name);
            }
        }

        @Override
        public void visitTypeInsn(final int opcode, final String type) {
            if (isUiOwner(type)) {
                findings.add(version + ":" + methodLabel + " -> type " + type);
            }
        }

        private static boolean isUiOwner(final String owner) {
            return owner != null
                    && (owner.startsWith("javax/swing/")
                            || owner.startsWith("java/awt/")
                            || owner.contains("SwingUtilities")
                            || owner.contains("EventQueue"));
        }
    }

    private static Map<String, HostTableJarVerifier.JarInventory> loadReviewedInventories() throws IOException {
        final String root = System.getProperty("turboism.cubismRefRoot", "");
        assumeTrue(!root.isBlank(), "Run :runtime:hostTableArtifactTest with TURBOISM_CUBISM_REF_ROOT set");

        final Path refRoot = Path.of(root);
        final Path reviewedReleasesPath =
                EditorSelectorContractTestPaths.projectRoot().resolve("compatibility/cubism/reviewed-releases.json");
        assertTrue(Files.isRegularFile(reviewedReleasesPath), "Missing reviewed releases: " + reviewedReleasesPath);

        final JsonNode releasesNode =
                new ObjectMapper().readTree(reviewedReleasesPath.toFile()).path("releases");
        assertTrue(releasesNode.isArray() && !releasesNode.isEmpty(), "Expected non-empty 'releases' array");

        final Map<String, HostTableJarVerifier.JarInventory> inventoriesByVersion = new LinkedHashMap<>();
        try {
            for (final JsonNode release : releasesNode) {
                final String version = release.path("version").asText("");
                assertTrue(!version.isBlank(), "Expected non-blank release version in " + reviewedReleasesPath);

                final List<JsonNode> artifactSpecs = new ArrayList<>();
                final JsonNode primaryArtifact = release.path("artifact");
                assertTrue(primaryArtifact.isObject(), "Missing primary 'artifact' for " + version);
                artifactSpecs.add(primaryArtifact);

                final JsonNode companions = release.path("companionArtifacts");
                assertTrue(
                        companions.isArray() && !companions.isEmpty(),
                        "Expected non-empty 'companionArtifacts' for " + version + " in " + reviewedReleasesPath);
                for (final JsonNode companion : companions) {
                    assertTrue(companion.isObject(), "Expected object entry in 'companionArtifacts' for " + version);
                    artifactSpecs.add(companion);
                }

                final List<Path> jarPaths = new ArrayList<>(artifactSpecs.size());
                for (final JsonNode spec : artifactSpecs) {
                    final String jarName = spec.path("name").asText("");
                    final long expectedSize = spec.path("size").asLong(-1L);
                    final String expectedSha256 = spec.path("sha256").asText("");
                    assertTrue(!jarName.isBlank(), "Expected non-blank JAR name for " + version);
                    assertTrue(expectedSize > 0L, "Expected positive JAR size for " + version + "/" + jarName);
                    assertTrue(!expectedSha256.isBlank(), "Expected non-blank sha256 for " + version + "/" + jarName);

                    final Path jarPath = refRoot.resolve(version).resolve(jarName);
                    assertTrue(Files.isRegularFile(jarPath), "Missing reviewed Cubism JAR: " + jarPath);
                    assertEquals(
                            expectedSize,
                            Files.size(jarPath),
                            "Size mismatch for reviewed Cubism JAR " + version + "/" + jarName);
                    assertEquals(
                            expectedSha256,
                            sha256Hex(jarPath),
                            "SHA-256 mismatch for reviewed Cubism JAR " + version + "/" + jarName);
                    jarPaths.add(jarPath);
                }

                inventoriesByVersion.put(version, HostTableJarVerifier.JarInventory.fromJars(jarPaths));
            }
            final List<String> trustRootVersions = ReviewedHostArtifacts.all().stream()
                    .map(artifact ->
                            ReviewedHostArtifacts.cubismVersionOf(artifact).orElseThrow())
                    .toList();
            assertEquals(trustRootVersions, List.copyOf(inventoriesByVersion.keySet()));
            return inventoriesByVersion;
        } catch (IOException | RuntimeException | Error failure) {
            closeAll(inventoriesByVersion);
            throw failure;
        }
    }

    private static String sha256Hex(final Path path) throws IOException {
        final MessageDigest digest;
        try {
            digest = MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException failure) {
            throw new IllegalStateException("SHA-256 digest unavailable", failure);
        }
        final byte[] buffer = new byte[65536];
        try (InputStream input = Files.newInputStream(path)) {
            int read;
            while ((read = input.read(buffer)) != -1) {
                digest.update(buffer, 0, read);
            }
        }
        return HexFormat.of().formatHex(digest.digest());
    }

    private static void closeAll(final Map<String, HostTableJarVerifier.JarInventory> inventoriesByVersion)
            throws IOException {
        for (HostTableJarVerifier.JarInventory inventory : inventoriesByVersion.values()) {
            inventory.close();
        }
    }
}
