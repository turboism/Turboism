package dev.turboism.mapping.verification;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.turboism.mapping.verification.contract.BytecodeContractTable;
import dev.turboism.mapping.verification.contract.ReviewedResourceTable;
import java.io.IOException;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.FieldVisitor;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/**
 * Offline static coverage ratchet using ASM9 bytecode inspection of compiled {@code runtime}
 * classes under {@code dev/turboism/adapter/cubism} to verify that every named or anonymous
 * {@code ClassVisitor}, {@code MethodVisitor}, {@code AdviceAdapter}, or {@code GeneratorAdapter}
 * subclass is either directly bound to a verified bytecode contract (via a real bytecode call to
 * {@link BytecodeContractTable#load(String)} referencing an existing contract JSON resource, or a
 * real bytecode call to {@code ReviewedMethodShape}) or explicitly tracked in the transition
 * baseline.
 */
final class AsmVisitorContractCoverageTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final Path BASELINE_PATH =
            Paths.get("../scripts/verification-sources/bytecode-contract-coverage-baseline.json");
    private static final Path CONTRACTS_DIR = Paths.get("src/main/resources/dev/turboism/mapping/bytecode-contracts");
    private static final Path SHAPES_DIR =
            Paths.get("src/test/resources/dev/turboism/mapping/bytecode-contract-shapes");
    private static final Path RUNTIME_MAIN_JAVA_DIR = Paths.get("src/main/java");
    private static final long MAX_RUNTIME_CONTRACTS_TOTAL_BYTES = 1_572_864L;

    private static final Set<String> ASM_VISITOR_BASE_CLASSES = Set.of(
            "org/objectweb/asm/ClassVisitor",
            "org/objectweb/asm/MethodVisitor",
            "org/objectweb/asm/commons/AdviceAdapter",
            "org/objectweb/asm/commons/GeneratorAdapter",
            "org/objectweb/asm/commons/LocalVariablesSorter");

    private static final String CONTRACT_TABLE_OWNER =
            "dev/turboism/mapping/verification/contract/BytecodeContractTable";
    private static final String CONTRACT_LOAD_METHOD = "load";
    private static final String CONTRACT_LOAD_DESC =
            "(Ljava/lang/String;)Ldev/turboism/mapping/verification/contract/BytecodeContractTable$BytecodeContract;";

    private static final String REVIEWED_SHAPE_OWNER = "dev/turboism/adapter/cubism/weaving/ReviewedMethodShape";
    private static final Set<String> REVIEWED_SHAPE_METHODS =
            Set.of("resolveExpected", "readObserved", "matches", "methodShapeSpecs");

    /** Contract-infrastructure helpers that scan or weave bytecode on behalf of contract-bound callers. */
    private static final Set<String> CONTRACT_INFRASTRUCTURE_UNITS = Set.of(
            "optimization/BufferedRandomAccessPatchScaffold.java",
            "optimization/DynamicLocalAllocator.java",
            "optimization/InstructionReplayBuffer.java");

    /**
     * Test-side contract bindings for companion {@code ClassWriter} bridges and static emitter
     * helpers so contract binding stays offline without adding {@code static {}} contract loading to
     * production class initialization.
     */
    private static final Map<String, Set<String>> COMPANION_EMITTER_UNIT_CONTRACTS = Map.ofEntries(
            Map.entry("bytecode/ui/ObjectContextMenuTransformerSupport.java", Set.of("object-context-menu")),
            Map.entry(
                    "customtree/CustomTreeBytecodeWeaver.java",
                    Set.of("deformer-tree-custom-object", "parts-tree-custom-object")),
            Map.entry(
                    "editor/history/UndoTransformerBytecodeSupport.java", Set.of("native-undo-manager", "swing-undo")),
            Map.entry("optimization/animation/AnimationGraphCurveDrawEmitters.java", Set.of("animation-acceleration")),
            Map.entry("optimization/camera/CameraMatrixCacheBridge.java", Set.of("camera-matrix-cache")),
            Map.entry(
                    "optimization/export/ExportPatchSupport.java", Set.of("edge-and-downscale", "export-clone-bypass")),
            Map.entry("optimization/geometry/MatrixScratchAccessorEmitter.java", Set.of("matrix-scratch")),
            Map.entry("optimization/geometry/MatrixScratchBridge.java", Set.of("matrix-scratch")),
            Map.entry("optimization/physics/PhysicsMethodEmitters.java", Set.of("physics-acceleration")),
            Map.entry("optimization/physics/PhysicsMethodEmitterSupport.java", Set.of("physics-acceleration")),
            Map.entry("optimization/physicsviewer/PhysicsViewerEmitters.java", Set.of("physics-viewer")),
            Map.entry("optimization/psd/PsdAsmPatchSupport.java", Set.of("psd-optimization")),
            Map.entry("optimization/renderpass/RenderPassImplInspector.java", Set.of("render-pass-traversal")),
            Map.entry(
                    "optimization/renderpass/RenderPassRecursiveTraverseRewriter.java",
                    Set.of("render-pass-traversal")),
            Map.entry(
                    "optimization/renderpass/RenderPassSceneInvalidationMethodVisitor.java",
                    Set.of("render-pass-traversal")),
            Map.entry("optimization/renderpass/RenderPassTraversalBridge.java", Set.of("render-pass-traversal")),
            Map.entry("optimization/scenehandler/SceneHandlerCacheBridge.java", Set.of("scene-handler-cache")),
            Map.entry(
                    "optimization/warpdeform/hostops/EditSubtreeHostOpsEmitter.java",
                    Set.of("warp-deform-edit-acceleration")),
            Map.entry(
                    "optimization/warpdeform/hostops/EditSubtreeOverlayAndKeyformEmitter.java",
                    Set.of("warp-deform-edit-acceleration")),
            Map.entry(
                    "optimization/warpdeform/weave/EditSubtreeEpochAndKeyformWeavers.java",
                    Set.of("warp-deform-edit-acceleration")),
            Map.entry(
                    "optimization/warpdeform/weave/EditSubtreeSelectionWeavers.java",
                    Set.of("warp-deform-edit-acceleration")));

    @TempDir
    Path tempDir;

    @Test
    void everyAsmVisitorUnderAdapterCubismMatchesContractCoverageBaseline() throws Exception {
        final Path classesRoot = resolveCompiledAdapterCubismRoot();
        assertTrue(Files.isDirectory(classesRoot), "Missing compiled adapter classes root: " + classesRoot);
        assertTrue(Files.isRegularFile(BASELINE_PATH), "Missing coverage baseline file: " + BASELINE_PATH);
        assertTrue(Files.isDirectory(CONTRACTS_DIR), "Missing bytecode contracts dir: " + CONTRACTS_DIR);

        final Map<String, BytecodeContractTable.BytecodeContract> contracts =
                AsmEmissionContractScanner.loadContracts(CONTRACTS_DIR);
        assertFalse(contracts.isEmpty(), "Expected bytecode contract JSON files under " + CONTRACTS_DIR);

        final Map<String, AsmEmissionContractScanner.ContractMemberDeclarations> declarations =
                AsmEmissionContractScanner.resolveContractDeclarations(
                        contracts, BytecodeContractTable.DEFAULT_RESOLVER);
        final AsmEmissionContractScanner.ScanReport report = AsmEmissionContractScanner.scan(
                classesRoot,
                CONTRACT_INFRASTRUCTURE_UNITS,
                COMPANION_EMITTER_UNIT_CONTRACTS,
                contracts.keySet(),
                declarations,
                BytecodeContractTable.DEFAULT_RESOLVER);
        assertTrue(report.totalEmitterUnits() > 0, "Expected ASM emitter units under " + classesRoot);
        assertTrue(
                report.unitContracts().keySet().containsAll(COMPANION_EMITTER_UNIT_CONTRACTS.keySet()),
                "Stale COMPANION_EMITTER_UNIT_CONTRACTS entry not matched by any scanned emitter unit: "
                        + COMPANION_EMITTER_UNIT_CONTRACTS.keySet());
        assertTrue(
                report.invalidContractReferences().isEmpty(),
                "ASM emitters referenced non-existent bytecode contract JSON resource(s): "
                        + report.invalidContractReferences());

        final BaselineData baseline = readBaselineData(BASELINE_PATH);
        assertTrue(
                baseline.uncoveredAsmVisitors().isEmpty(),
                "Expected zero uncoveredAsmVisitors baseline exemptions: " + baseline.uncoveredAsmVisitors());
        assertTrue(
                baseline.undeclaredEmittedCallees().isEmpty(),
                "Expected zero undeclaredEmittedCallees baseline exemptions: " + baseline.undeclaredEmittedCallees());
        assertTrue(
                baseline.undeclaredEmittedFields().isEmpty(),
                "Expected zero undeclaredEmittedFields baseline exemptions: " + baseline.undeclaredEmittedFields());
        assertTrue(
                baseline.unresolvableEmittedMembers().isEmpty(),
                "Expected zero unresolvableEmittedMembers baseline exemptions: "
                        + baseline.unresolvableEmittedMembers());
        assertTrue(
                report.unresolvableEmittedMembers().isEmpty(),
                "Expected zero unresolvable emitted host members: " + report.unresolvableEmittedMembers());
        final RatchetResult visitorRatchet = evaluateRatchet(report.uncoveredUnits(), baseline.uncoveredAsmVisitors());
        final ScanResult compatScan = new ScanResult(
                report.totalEmitterUnits(),
                report.directlyCoveredUnits(),
                report.uncoveredUnits(),
                report.invalidContractReferences());
        assertTrue(visitorRatchet.isSuccess(), visitorRatchet.formatFailureSummary(compatScan));

        final EmissionRatchetResult emissionRatchet = evaluateEmissionRatchet(report, baseline);
        assertTrue(emissionRatchet.isSuccess(), emissionRatchet.formatFailureSummary(report));
    }

    @Test
    void everyBundledBytecodeContractIsReferencedByRuntimeProductionCode() throws Exception {
        assertTrue(Files.isDirectory(CONTRACTS_DIR), "Missing bytecode contracts dir: " + CONTRACTS_DIR);
        assertTrue(Files.isDirectory(RUNTIME_MAIN_JAVA_DIR), "Missing runtime main java dir: " + RUNTIME_MAIN_JAVA_DIR);

        final Set<String> unreferenced = findUnreferencedContractIds(CONTRACTS_DIR, RUNTIME_MAIN_JAVA_DIR);
        assertTrue(
                unreferenced.isEmpty(),
                "Found orphan runtime bytecode contract JSON(s) not referenced in runtime/src/main/java: "
                        + unreferenced);
    }

    @Test
    void rejectsUnreferencedOrphanBytecodeContractInSyntheticWorkspace() throws Exception {
        final Path syntheticContracts = Files.createDirectories(tempDir.resolve("contracts"));
        final Path syntheticSources = Files.createDirectories(tempDir.resolve("src"));
        Files.writeString(syntheticContracts.resolve("used-contract.json"), "{}", StandardCharsets.UTF_8);
        Files.writeString(syntheticContracts.resolve("orphan-contract.json"), "{}", StandardCharsets.UTF_8);
        Files.writeString(
                syntheticSources.resolve("SampleVisitor.java"),
                "class SampleVisitor { static final String ID = \"used-contract\"; }",
                StandardCharsets.UTF_8);

        final Set<String> unreferenced = findUnreferencedContractIds(syntheticContracts, syntheticSources);
        assertEquals(Set.of("orphan-contract"), unreferenced);
    }

    @Test
    void bundledRuntimeContractsUseDigestsOnlyStayUnderSizeBudgetAndMatchTestShapeFixtures() throws Exception {
        assertTrue(Files.isDirectory(CONTRACTS_DIR), "Missing bytecode contracts dir: " + CONTRACTS_DIR);
        assertTrue(Files.isDirectory(SHAPES_DIR), "Missing bytecode contract shapes dir: " + SHAPES_DIR);

        final List<Path> contractFiles;
        try (Stream<Path> stream = Files.list(CONTRACTS_DIR)) {
            contractFiles = stream.filter(Files::isRegularFile)
                    .filter(p -> p.getFileName().toString().endsWith(".json"))
                    .sorted()
                    .toList();
        }
        assertFalse(contractFiles.isEmpty(), "Expected bundled runtime bytecode contracts under " + CONTRACTS_DIR);

        long totalRuntimeBytes = 0L;
        final List<String> rawShapeViolations = new ArrayList<>();
        final List<String> fixtureParityViolations = new ArrayList<>();
        final Set<String> runtimeContractIds = new TreeSet<>();
        final List<String> reviewedVersions = ReviewedResourceTable.reviewedVersions();

        for (final Path contractFile : contractFiles) {
            totalRuntimeBytes += Files.size(contractFile);
            final String fileName = contractFile.getFileName().toString();
            final String contractId = fileName.substring(0, fileName.length() - ".json".length());
            runtimeContractIds.add(contractId);

            final JsonNode root = MAPPER.readTree(contractFile.toFile());
            if (containsJsonField(root, "expectedShape")) {
                rawShapeViolations.add(fileName);
            }

            final BytecodeContractTable.BytecodeContract contract = BytecodeContractTable.load(contractId);
            final Path fixtureFile = SHAPES_DIR.resolve(fileName);
            boolean requiresFixture = false;
            for (final BytecodeContractTable.MethodContract method :
                    contract.methods().values()) {
                if (method.hasExpectedShape()) {
                    requiresFixture = true;
                    break;
                }
            }
            if (!requiresFixture) {
                continue;
            }
            if (!Files.isRegularFile(fixtureFile)) {
                fixtureParityViolations.add("Missing shape fixture for " + contractId + ": " + fixtureFile);
                continue;
            }
            final BytecodeContractShapeFixtures.ContractShapeFixture fixture =
                    BytecodeContractShapeFixtures.load(fixtureFile);
            for (final Map.Entry<String, BytecodeContractTable.MethodContract> entry :
                    contract.methods().entrySet()) {
                final String methodKey = entry.getKey();
                final BytecodeContractTable.MethodContract base = entry.getValue();
                for (final String version : reviewedVersions) {
                    if (!contract.supportsVersion(version) || !base.supportsVersion(version)) {
                        continue;
                    }
                    final BytecodeContractTable.MethodContract resolved = base.forVersion(version);
                    final String expectedDigest = resolved.effectiveExpectedShapeSha256();
                    if (expectedDigest == null) {
                        continue;
                    }
                    final List<String> fixtureTokens = fixture.resolveExpectedShape(methodKey, version);
                    if (fixtureTokens == null || fixtureTokens.isEmpty()) {
                        fixtureParityViolations.add(
                                contractId + "#" + methodKey + " @ " + version + ": missing fixture shape");
                        continue;
                    }
                    final String actualDigest = BytecodeContractTable.digestShape(fixtureTokens);
                    if (!expectedDigest.equals(actualDigest)) {
                        fixtureParityViolations.add(contractId + "#" + methodKey + " @ " + version + ": runtime digest "
                                + expectedDigest + " != fixture digest " + actualDigest);
                    }
                }
            }
        }

        final Set<String> orphanFixtures = new TreeSet<>();
        try (Stream<Path> stream = Files.list(SHAPES_DIR)) {
            stream.filter(Files::isRegularFile)
                    .map(p -> p.getFileName().toString())
                    .filter(name -> name.endsWith(".json"))
                    .map(name -> name.substring(0, name.length() - ".json".length()))
                    .filter(id -> !runtimeContractIds.contains(id))
                    .forEach(orphanFixtures::add);
        }

        assertTrue(
                rawShapeViolations.isEmpty(),
                "Runtime bytecode contract JSON(s) must not contain raw expectedShape arrays: " + rawShapeViolations);
        assertTrue(
                totalRuntimeBytes <= MAX_RUNTIME_CONTRACTS_TOTAL_BYTES,
                "Runtime bytecode contracts total size " + totalRuntimeBytes + " bytes exceeds 1.5 MiB budget ("
                        + MAX_RUNTIME_CONTRACTS_TOTAL_BYTES + " bytes)");
        assertTrue(
                fixtureParityViolations.isEmpty(),
                "Runtime digest vs test shape fixture parity violations: " + fixtureParityViolations);
        assertTrue(
                orphanFixtures.isEmpty(),
                "Found orphan test shape fixture(s) with no matching runtime contract: " + orphanFixtures);
    }

    private static Set<String> findUnreferencedContractIds(final Path contractsDir, final Path javaSourcesDir)
            throws IOException {
        final Set<String> contractIds = readAvailableContractIds(contractsDir);
        final Set<String> remaining = new TreeSet<>(contractIds);
        try (Stream<Path> walk = Files.walk(javaSourcesDir)) {
            final List<Path> javaFiles = walk.filter(Files::isRegularFile)
                    .filter(p -> p.getFileName().toString().endsWith(".java"))
                    .toList();
            for (final Path javaFile : javaFiles) {
                if (remaining.isEmpty()) {
                    break;
                }
                final String content = Files.readString(javaFile, StandardCharsets.UTF_8);
                remaining.removeIf(id -> content.contains("\"" + id + "\""));
            }
        }
        return Collections.unmodifiableSet(remaining);
    }

    private static boolean containsJsonField(final JsonNode node, final String fieldName) {
        if (node == null) {
            return false;
        }
        if (node.isObject()) {
            if (node.has(fieldName)) {
                return true;
            }
            for (final JsonNode child : node) {
                if (containsJsonField(child, fieldName)) {
                    return true;
                }
            }
        } else if (node.isArray()) {
            for (final JsonNode child : node) {
                if (containsJsonField(child, fieldName)) {
                    return true;
                }
            }
        }
        return false;
    }

    @Test
    void rejectsCommentOrStringOnlyMentionOfContractIdAndBytecodeContractTable() throws Exception {
        final Path pkg = Files.createDirectories(tempDir.resolve("sample"));
        // Generate a ClassVisitor subclass that ONLY holds string constants mentioning CONTRACT_ID
        // and BytecodeContractTable without ever calling BytecodeContractTable.load(...).
        final ClassWriter cw = new ClassWriter(0);
        cw.visit(
                Opcodes.V17,
                Opcodes.ACC_FINAL,
                "dev/turboism/adapter/cubism/sample/FakeContractVisitor",
                null,
                "org/objectweb/asm/ClassVisitor",
                null);
        cw.visitSource("FakeContractVisitor.java", null);
        cw.visitField(
                        Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC | Opcodes.ACC_FINAL,
                        "CONTRACT_ID",
                        "Ljava/lang/String;",
                        null,
                        "existing-contract")
                .visitEnd();
        cw.visitField(
                        Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC | Opcodes.ACC_FINAL,
                        "COMMENT_LIKE_LITERAL",
                        "Ljava/lang/String;",
                        null,
                        "BytecodeContractTable.load(\"existing-contract\")")
                .visitEnd();
        final MethodVisitor init = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
        init.visitCode();
        init.visitVarInsn(Opcodes.ALOAD, 0);
        init.visitLdcInsn(Opcodes.ASM9);
        init.visitMethodInsn(Opcodes.INVOKESPECIAL, "org/objectweb/asm/ClassVisitor", "<init>", "(I)V", false);
        init.visitLdcInsn("BytecodeContractTable");
        init.visitInsn(Opcodes.POP);
        init.visitInsn(Opcodes.RETURN);
        init.visitMaxs(2, 1);
        init.visitEnd();
        cw.visitEnd();
        Files.write(pkg.resolve("FakeContractVisitor.class"), cw.toByteArray());

        final ScanResult scan = scanCompiledAsmVisitors(tempDir, Set.of("existing-contract"));
        assertEquals(1, scan.totalAsmVisitors());
        assertEquals(0, scan.directlyCovered());
        assertEquals(Set.of("sample/FakeContractVisitor.java"), scan.uncoveredVisitors());
        assertTrue(scan.invalidContractReferences().isEmpty());

        final RatchetResult ratchet = evaluateRatchet(scan.uncoveredVisitors(), Set.of());
        assertFalse(ratchet.isSuccess());
        assertEquals(List.of("sample/FakeContractVisitor.java"), ratchet.newUncovered());
    }

    @Test
    void failsWhenVisitorLoadsNonExistentContractIdAndPassesWhenBindingValidContract() throws Exception {
        final Path validPkg = Files.createDirectories(tempDir.resolve("valid"));
        writeVisitorCallingContractLoad(
                validPkg.resolve("ValidContractVisitor.class"),
                "dev/turboism/adapter/cubism/valid/ValidContractVisitor",
                "ValidContractVisitor.java",
                "org/objectweb/asm/MethodVisitor",
                "valid-contract");

        final Path missingPkg = Files.createDirectories(tempDir.resolve("missing"));
        writeVisitorCallingContractLoad(
                missingPkg.resolve("MissingContractVisitor.class"),
                "dev/turboism/adapter/cubism/missing/MissingContractVisitor",
                "MissingContractVisitor.java",
                "org/objectweb/asm/commons/AdviceAdapter",
                "does-not-exist");

        final Path shapePkg = Files.createDirectories(tempDir.resolve("shape"));
        // Sibling helper calling ReviewedMethodShape must NOT cover a separate file's ASM visitor.
        writeReviewedShapeCaller(
                shapePkg.resolve("ShapeHelper.class"),
                "dev/turboism/adapter/cubism/shape/ShapeHelper",
                "ShapeHelper.java");
        writePlainVisitor(
                shapePkg.resolve("SiblingAsmTransformer.class"),
                "dev/turboism/adapter/cubism/shape/SiblingAsmTransformer",
                "SiblingAsmTransformer.java",
                "org/objectweb/asm/ClassVisitor");

        final ScanResult scan = scanCompiledAsmVisitors(tempDir, Set.of("valid-contract"));
        assertEquals(3, scan.totalAsmVisitors());
        assertEquals(1, scan.directlyCovered());
        assertEquals(
                Map.of("missing/MissingContractVisitor.java", Set.of("does-not-exist")),
                scan.invalidContractReferences());
        assertEquals(
                Set.of("missing/MissingContractVisitor.java", "shape/SiblingAsmTransformer.java"),
                scan.uncoveredVisitors());

        final RatchetResult ratchet =
                evaluateRatchet(Set.of("shape/SiblingAsmTransformer.java"), Set.of("valid/ValidContractVisitor.java"));
        assertFalse(ratchet.isSuccess());
        assertEquals(List.of("shape/SiblingAsmTransformer.java"), ratchet.newUncovered());
        assertEquals(List.of("valid/ValidContractVisitor.java"), ratchet.staleBaseline());
    }

    @Test
    void detectsClassWriterBridgeAndStaticEmitterHelperAndEnforcesEmissionRatchet() throws Exception {
        final Path bridgePkg = Files.createDirectories(tempDir.resolve("bridge"));
        // A ClassWriter-based bridge (superclass java/lang/Object, NOT an ASM visitor subclass,
        // and NO production static { BytecodeContractTable.load(...); } block) bound via test-side
        // companionUnitContracts, emitting one host method call + one host field access.
        writeClassWriterEmitter(
                bridgePkg.resolve("SampleBridge.class"),
                "dev/turboism/adapter/cubism/bridge/SampleBridge",
                "SampleBridge.java",
                null,
                "com/live2d/graphics3d/entity/GEntity",
                "getTransform",
                "()Lcom/live2d/graphics3d/component/GTransform;",
                "com/live2d/graphics3d/material/GMaterial",
                "uniformMap",
                "Ljava/util/HashMap;");

        // A static emitter helper taking MethodVisitor as parameter that emits TWO identical
        // dynamic/unresolvable callees in the same method plus a resolved jp/noids callee.
        writeStaticHelperEmitter(
                bridgePkg.resolve("SampleStaticHelper.class"),
                "dev/turboism/adapter/cubism/bridge/SampleStaticHelper",
                "SampleStaticHelper.java",
                "sample-contract",
                "jp/noids/graphics/UtImage",
                "createSameTypeImage",
                "(Ljava/awt/image/BufferedImage;I)Ljava/awt/image/BufferedImage;");

        // A non-host-only helper (like SlotBridgeEmitter) that only emits java/lang/System calls
        // must not require a contract binding or wholesale unit exclusion.
        writeClassWriterEmitter(
                bridgePkg.resolve("JdkOnlyHelper.class"),
                "dev/turboism/adapter/cubism/bridge/JdkOnlyHelper",
                "JdkOnlyHelper.java",
                null,
                "java/lang/System",
                "getProperties",
                "()Ljava/util/Properties;",
                "java/lang/System",
                "out",
                "Ljava/io/PrintStream;");

        final Map<String, Set<String>> companionBindings =
                Map.of("bridge/SampleBridge.java", Set.of("sample-contract"));

        // 1. Contract with NO referencedCallees / referencedFields -> both resolved emissions fail ratchet,
        // and duplicate dynamic sites within emitDynamic are counted (x2) rather than collapsed.
        final var emptyDecls = Map.of("sample-contract", AsmEmissionContractScanner.ContractMemberDeclarations.EMPTY);
        final var scanUndeclared = AsmEmissionContractScanner.scan(
                tempDir,
                Set.of(),
                companionBindings,
                Set.of("sample-contract"),
                emptyDecls,
                BytecodeContractTable.DEFAULT_RESOLVER);
        assertEquals(2, scanUndeclared.totalEmitterUnits());
        assertEquals(2, scanUndeclared.directlyCoveredUnits());
        assertTrue(scanUndeclared.uncoveredUnits().isEmpty());
        assertFalse(scanUndeclared.unitContracts().containsKey("bridge/JdkOnlyHelper.java"));
        assertEquals(
                Set.of(
                        "bridge/SampleBridge.java -> com/live2d/graphics3d/entity/GEntity.getTransform()Lcom/live2d/graphics3d/component/GTransform;",
                        "bridge/SampleStaticHelper.java -> jp/noids/graphics/UtImage.createSameTypeImage(Ljava/awt/image/BufferedImage;I)Ljava/awt/image/BufferedImage;"),
                scanUndeclared.undeclaredEmittedCallees());
        assertEquals(
                Set.of(
                        "bridge/SampleBridge.java -> com/live2d/graphics3d/material/GMaterial.uniformMap:Ljava/util/HashMap;"),
                scanUndeclared.undeclaredEmittedFields());
        assertEquals(
                Set.of(
                        "bridge/SampleStaticHelper.java#SampleStaticHelper.emitDynamic [METHOD owner=? name=run desc=()V] x2"),
                scanUndeclared.unresolvableEmittedMembers());

        final EmissionRatchetResult failRatchet = evaluateEmissionRatchet(
                scanUndeclared,
                new BaselineData(
                        Set.of(),
                        Set.of(),
                        Set.of(),
                        Set.of(
                                "bridge/SampleStaticHelper.java#SampleStaticHelper.emitDynamic [METHOD owner=? name=run desc=()V] x1")));
        assertFalse(failRatchet.isSuccess());
        assertEquals(2, failRatchet.callees().newUncovered().size());
        assertEquals(1, failRatchet.fields().newUncovered().size());
        assertEquals(1, failRatchet.unresolvable().newUncovered().size());
        assertEquals(1, failRatchet.unresolvable().staleBaseline().size());

        // 2. Contract WITH declared referencedCallees & referencedFields -> resolved emissions pass,
        // and stale baseline entries are rejected.
        final var fullDecls = Map.of(
                "sample-contract",
                new AsmEmissionContractScanner.ContractMemberDeclarations(
                        Set.of(
                                "com/live2d/graphics3d/entity/GEntity.getTransform()Lcom/live2d/graphics3d/component/GTransform;",
                                "jp/noids/graphics/UtImage.createSameTypeImage(Ljava/awt/image/BufferedImage;I)Ljava/awt/image/BufferedImage;"),
                        Set.of("com/live2d/graphics3d/material/GMaterial.uniformMap:Ljava/util/HashMap;")));
        final var scanDeclared = AsmEmissionContractScanner.scan(
                tempDir,
                Set.of(),
                companionBindings,
                Set.of("sample-contract"),
                fullDecls,
                BytecodeContractTable.DEFAULT_RESOLVER);
        assertTrue(scanDeclared.undeclaredEmittedCallees().isEmpty());
        assertTrue(scanDeclared.undeclaredEmittedFields().isEmpty());

        final EmissionRatchetResult passRatchet = evaluateEmissionRatchet(
                scanDeclared,
                new BaselineData(
                        Set.of(),
                        Set.of(),
                        Set.of(),
                        Set.of(
                                "bridge/SampleStaticHelper.java#SampleStaticHelper.emitDynamic [METHOD owner=? name=run desc=()V] x2")));
        assertTrue(passRatchet.isSuccess(), passRatchet.formatFailureSummary(scanDeclared));

        final EmissionRatchetResult staleRatchet = evaluateEmissionRatchet(
                scanDeclared,
                new BaselineData(
                        Set.of(),
                        Set.of(
                                "bridge/SampleBridge.java -> com/live2d/graphics3d/entity/GEntity.getTransform()Lcom/live2d/graphics3d/component/GTransform;"),
                        Set.of(),
                        Set.of(
                                "bridge/SampleStaticHelper.java#SampleStaticHelper.emitDynamic [METHOD owner=? name=run desc=()V] x2")));
        assertFalse(staleRatchet.isSuccess());
        assertEquals(1, staleRatchet.callees().staleBaseline().size());
    }

    @Test
    void scannerResolvesHiddenClassNonHostPrefixStringFoldingAndPrivateHelperParams() throws Exception {
        final Path pkg = Files.createDirectories(tempDir.resolve("fold"));
        final String className = "dev/turboism/adapter/cubism/fold/FoldEmitter";
        final ClassWriter cw = new ClassWriter(0);
        cw.visit(Opcodes.V17, Opcodes.ACC_FINAL, className, null, "java/lang/Object", null);
        cw.visitSource("FoldEmitter.java", null);

        // Emit a hidden-class self-call via HostAccessorFactory.hiddenClassName(...) -> must be non-host.
        final MethodVisitor emitHidden = cw.visitMethod(
                Opcodes.ACC_STATIC, "emitHidden", "(Lorg/objectweb/asm/MethodVisitor;Ljava/lang/Class;)V", null, null);
        emitHidden.visitCode();
        emitHidden.visitVarInsn(Opcodes.ALOAD, 1);
        emitHidden.visitLdcInsn("HiddenBridge");
        emitHidden.visitMethodInsn(
                Opcodes.INVOKESTATIC,
                "dev/turboism/core/reflect/HostAccessorFactory",
                "hiddenClassName",
                "(Ljava/lang/Class;Ljava/lang/String;)Ljava/lang/String;",
                false);
        emitHidden.visitVarInsn(Opcodes.ASTORE, 2);
        emitHidden.visitVarInsn(Opcodes.ALOAD, 0);
        emitHidden.visitIntInsn(Opcodes.SIPUSH, Opcodes.INVOKESPECIAL);
        emitHidden.visitVarInsn(Opcodes.ALOAD, 2);
        emitHidden.visitLdcInsn("<init>");
        emitHidden.visitLdcInsn("()V");
        emitHidden.visitInsn(Opcodes.ICONST_0);
        emitHidden.visitMethodInsn(
                Opcodes.INVOKEVIRTUAL,
                "org/objectweb/asm/MethodVisitor",
                "visitMethodInsn",
                "(ILjava/lang/String;Ljava/lang/String;Ljava/lang/String;Z)V",
                false);
        emitHidden.visitInsn(Opcodes.RETURN);
        emitHidden.visitMaxs(6, 3);
        emitHidden.visitEnd();

        // Caller passes constant owner/name/desc derived via String.replace to private helper.
        final MethodVisitor caller = cw.visitMethod(
                Opcodes.ACC_STATIC, "emitHostViaHelper", "(Lorg/objectweb/asm/MethodVisitor;)V", null, null);
        caller.visitCode();
        caller.visitVarInsn(Opcodes.ALOAD, 0);
        caller.visitLdcInsn("com.live2d.cubism.FoldHost");
        caller.visitIntInsn(Opcodes.BIPUSH, '.');
        caller.visitIntInsn(Opcodes.BIPUSH, '/');
        caller.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "java/lang/String", "replace", "(CC)Ljava/lang/String;", false);
        caller.visitLdcInsn("tick");
        caller.visitLdcInsn("()V");
        caller.visitMethodInsn(
                Opcodes.INVOKESTATIC,
                className,
                "emitInvoke",
                "(Lorg/objectweb/asm/MethodVisitor;Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;)V",
                false);
        caller.visitInsn(Opcodes.RETURN);
        caller.visitMaxs(5, 1);
        caller.visitEnd();

        final MethodVisitor helper = cw.visitMethod(
                Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC,
                "emitInvoke",
                "(Lorg/objectweb/asm/MethodVisitor;Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;)V",
                null,
                null);
        helper.visitCode();
        helper.visitVarInsn(Opcodes.ALOAD, 0);
        helper.visitIntInsn(Opcodes.SIPUSH, Opcodes.INVOKEVIRTUAL);
        helper.visitVarInsn(Opcodes.ALOAD, 1);
        helper.visitVarInsn(Opcodes.ALOAD, 2);
        helper.visitVarInsn(Opcodes.ALOAD, 3);
        helper.visitInsn(Opcodes.ICONST_0);
        helper.visitMethodInsn(
                Opcodes.INVOKEVIRTUAL,
                "org/objectweb/asm/MethodVisitor",
                "visitMethodInsn",
                "(ILjava/lang/String;Ljava/lang/String;Ljava/lang/String;Z)V",
                false);
        helper.visitInsn(Opcodes.RETURN);
        helper.visitMaxs(6, 4);
        helper.visitEnd();

        cw.visitEnd();
        Files.write(pkg.resolve("FoldEmitter.class"), cw.toByteArray());

        final var decls = Map.of(
                "fold-contract",
                new AsmEmissionContractScanner.ContractMemberDeclarations(
                        Set.of("com/live2d/cubism/FoldHost.tick()V"), Set.of()));
        final var scan = AsmEmissionContractScanner.scan(
                tempDir,
                Set.of(),
                Map.of("fold/FoldEmitter.java", Set.of("fold-contract")),
                Set.of("fold-contract"),
                decls,
                BytecodeContractTable.DEFAULT_RESOLVER);
        assertTrue(
                scan.unresolvableEmittedMembers().isEmpty(),
                "Unexpected unresolvable: " + scan.unresolvableEmittedMembers());
        assertTrue(
                scan.undeclaredEmittedCallees().isEmpty(), "Unexpected undeclared: " + scan.undeclaredEmittedCallees());
    }

    static Path resolveCompiledAdapterCubismRoot() throws URISyntaxException {
        final Path codeSource = Paths.get(BytecodeContractTable.class
                .getProtectionDomain()
                .getCodeSource()
                .getLocation()
                .toURI());
        if (Files.isDirectory(codeSource)) {
            final Path candidate = codeSource.resolve("dev/turboism/adapter/cubism");
            if (Files.isDirectory(candidate)) {
                return candidate;
            }
        }
        final Path fallback = Paths.get("build/classes/java/main/dev/turboism/adapter/cubism");
        if (Files.isDirectory(fallback)) {
            return fallback;
        }
        throw new IllegalStateException(
                "Could not locate compiled dev/turboism/adapter/cubism classes from " + codeSource);
    }

    static Set<String> readAvailableContractIds(final Path contractsDir) throws IOException {
        final Set<String> ids = new TreeSet<>();
        try (Stream<Path> stream = Files.list(contractsDir)) {
            stream.filter(Files::isRegularFile)
                    .map(p -> p.getFileName().toString())
                    .filter(name -> name.endsWith(".json"))
                    .forEach(name -> ids.add(name.substring(0, name.length() - ".json".length())));
        }
        return Collections.unmodifiableSet(ids);
    }

    static ScanResult scanCompiledAsmVisitors(final Path classesRoot, final Set<String> validContractIds)
            throws IOException {
        final List<Path> classFiles;
        try (Stream<Path> walk = Files.walk(classesRoot)) {
            classFiles = walk.filter(Files::isRegularFile)
                    .filter(p -> p.getFileName().toString().endsWith(".class"))
                    .sorted()
                    .toList();
        }

        final Map<String, ClassInfo> classesByInternalName = new LinkedHashMap<>();
        final Map<String, String> allConstantStrings = new HashMap<>();

        for (final Path classFile : classFiles) {
            final byte[] bytes = Files.readAllBytes(classFile);
            final ClassInfo info = inspectClassBytecode(classesRoot, classFile, bytes);
            classesByInternalName.put(info.internalName(), info);
            for (final Map.Entry<String, String> fieldEntry :
                    info.constantStringFields().entrySet()) {
                allConstantStrings.put(info.internalName() + "#" + fieldEntry.getKey(), fieldEntry.getValue());
            }
        }

        // Group classes by source unit (relative .java path) and detect ASM visitor hierarchy.
        final Map<String, List<ClassInfo>> unitsBySourcePath = new TreeMap<>();
        for (final ClassInfo info : classesByInternalName.values()) {
            unitsBySourcePath
                    .computeIfAbsent(info.sourceUnitPath(), ignored -> new ArrayList<>())
                    .add(info);
        }

        int totalAsmVisitorUnits = 0;
        int directlyCovered = 0;
        final Set<String> uncovered = new TreeSet<>();
        final Map<String, Set<String>> invalidContractRefs = new TreeMap<>();

        for (final Map.Entry<String, List<ClassInfo>> unitEntry : unitsBySourcePath.entrySet()) {
            final String sourceUnitPath = unitEntry.getKey();
            final List<ClassInfo> unitClasses = unitEntry.getValue();

            boolean hasAsmVisitor = false;
            boolean callsContractLoad = false;
            boolean callsReviewedShape = false;
            final Set<String> resolvedContractIds = new TreeSet<>();

            for (final ClassInfo cls : unitClasses) {
                if (isAsmVisitorSubclass(cls.internalName(), classesByInternalName)) {
                    hasAsmVisitor = true;
                }
                if (cls.callsBytecodeContractLoad()) {
                    callsContractLoad = true;
                }
                if (cls.callsReviewedMethodShape()) {
                    callsReviewedShape = true;
                }
                resolvedContractIds.addAll(cls.directContractIds());
                for (final String fieldRef : cls.fieldRefContractIds()) {
                    final String constant = allConstantStrings.get(fieldRef);
                    if (constant != null) {
                        resolvedContractIds.add(constant);
                    }
                }
            }

            if (!hasAsmVisitor || CONTRACT_INFRASTRUCTURE_UNITS.contains(sourceUnitPath)) {
                continue;
            }
            totalAsmVisitorUnits++;

            final Set<String> missingIds = new TreeSet<>();
            for (final String contractId : resolvedContractIds) {
                if (!validContractIds.contains(contractId)) {
                    missingIds.add(contractId);
                }
            }
            if (!missingIds.isEmpty()) {
                invalidContractRefs.put(sourceUnitPath, Collections.unmodifiableSet(missingIds));
                uncovered.add(sourceUnitPath);
                continue;
            }

            if (callsContractLoad || callsReviewedShape) {
                directlyCovered++;
            } else {
                uncovered.add(sourceUnitPath);
            }
        }

        return new ScanResult(
                totalAsmVisitorUnits,
                directlyCovered,
                Collections.unmodifiableSet(uncovered),
                Collections.unmodifiableMap(invalidContractRefs));
    }

    private static boolean isAsmVisitorSubclass(
            final String internalName, final Map<String, ClassInfo> classesByInternalName) {
        String current = internalName;
        final Set<String> visited = new LinkedHashSet<>();
        while (current != null && visited.add(current)) {
            final ClassInfo info = classesByInternalName.get(current);
            if (info == null) {
                return false;
            }
            final String superName = info.superName();
            if (superName == null) {
                return false;
            }
            if (ASM_VISITOR_BASE_CLASSES.contains(superName)) {
                return true;
            }
            current = superName;
        }
        return false;
    }

    private static ClassInfo inspectClassBytecode(final Path classesRoot, final Path classFile, final byte[] bytes) {
        final ClassReader reader = new ClassReader(bytes);
        final String[] internalNameHolder = new String[1];
        final String[] superNameHolder = new String[1];
        final String[] sourceFileHolder = new String[1];
        final Map<String, String> constantStringFields = new LinkedHashMap<>();
        final boolean[] callsContractLoad = new boolean[1];
        final boolean[] callsReviewedShape = new boolean[1];
        final Set<String> directContractIds = new LinkedHashSet<>();
        final Set<String> fieldRefContractIds = new LinkedHashSet<>();

        reader.accept(
                new ClassVisitor(Opcodes.ASM9) {
                    @Override
                    public void visit(
                            final int version,
                            final int access,
                            final String name,
                            final String signature,
                            final String superName,
                            final String[] interfaces) {
                        internalNameHolder[0] = name;
                        superNameHolder[0] = superName;
                    }

                    @Override
                    public void visitSource(final String source, final String debug) {
                        sourceFileHolder[0] = source;
                    }

                    @Override
                    public FieldVisitor visitField(
                            final int access,
                            final String name,
                            final String descriptor,
                            final String signature,
                            final Object value) {
                        if ("Ljava/lang/String;".equals(descriptor) && value instanceof String str) {
                            constantStringFields.put(name, str);
                        }
                        return null;
                    }

                    @Override
                    public MethodVisitor visitMethod(
                            final int access,
                            final String methodName,
                            final String descriptor,
                            final String signature,
                            final String[] exceptions) {
                        return new MethodVisitor(Opcodes.ASM9) {
                            private String lastLdcString;
                            private String lastStaticStringFieldRef;

                            @Override
                            public void visitLdcInsn(final Object value) {
                                if (value instanceof String str) {
                                    lastLdcString = str;
                                    lastStaticStringFieldRef = null;
                                } else {
                                    lastLdcString = null;
                                    lastStaticStringFieldRef = null;
                                }
                            }

                            @Override
                            public void visitFieldInsn(
                                    final int opcode, final String owner, final String name, final String desc) {
                                if (opcode == Opcodes.PUTSTATIC
                                        && "<clinit>".equals(methodName)
                                        && "Ljava/lang/String;".equals(desc)
                                        && owner.equals(internalNameHolder[0])
                                        && lastLdcString != null) {
                                    constantStringFields.putIfAbsent(name, lastLdcString);
                                }
                                if (opcode == Opcodes.GETSTATIC && "Ljava/lang/String;".equals(desc)) {
                                    lastStaticStringFieldRef = owner + "#" + name;
                                    lastLdcString = null;
                                } else {
                                    lastLdcString = null;
                                    lastStaticStringFieldRef = null;
                                }
                            }

                            @Override
                            public void visitMethodInsn(
                                    final int opcode,
                                    final String owner,
                                    final String name,
                                    final String desc,
                                    final boolean isInterface) {
                                if (opcode == Opcodes.INVOKESTATIC
                                        && CONTRACT_TABLE_OWNER.equals(owner)
                                        && CONTRACT_LOAD_METHOD.equals(name)
                                        && CONTRACT_LOAD_DESC.equals(desc)) {
                                    callsContractLoad[0] = true;
                                    if (lastLdcString != null) {
                                        directContractIds.add(lastLdcString);
                                    } else if (lastStaticStringFieldRef != null) {
                                        fieldRefContractIds.add(lastStaticStringFieldRef);
                                    }
                                } else if (opcode == Opcodes.INVOKESTATIC
                                        && REVIEWED_SHAPE_OWNER.equals(owner)
                                        && REVIEWED_SHAPE_METHODS.contains(name)) {
                                    callsReviewedShape[0] = true;
                                }
                                lastLdcString = null;
                                lastStaticStringFieldRef = null;
                            }

                            @Override
                            public void visitInsn(final int opcode) {
                                lastLdcString = null;
                                lastStaticStringFieldRef = null;
                            }

                            @Override
                            public void visitVarInsn(final int opcode, final int varIndex) {
                                lastLdcString = null;
                                lastStaticStringFieldRef = null;
                            }
                        };
                    }
                },
                ClassReader.SKIP_FRAMES);

        final Path relativeClassPath = classesRoot.relativize(classFile);
        final Path parentDir = relativeClassPath.getParent();
        final String sourceFileName;
        if (sourceFileHolder[0] != null && !sourceFileHolder[0].isBlank()) {
            sourceFileName = sourceFileHolder[0];
        } else {
            final String fileName = relativeClassPath.getFileName().toString();
            final String base = fileName.substring(0, fileName.length() - ".class".length());
            final int dollar = base.indexOf('$');
            sourceFileName = (dollar >= 0 ? base.substring(0, dollar) : base) + ".java";
        }
        final String sourceUnitPath = parentDir == null
                ? sourceFileName
                : parentDir.resolve(sourceFileName).toString().replace('\\', '/');

        return new ClassInfo(
                internalNameHolder[0],
                superNameHolder[0],
                sourceUnitPath,
                Collections.unmodifiableMap(constantStringFields),
                callsContractLoad[0],
                callsReviewedShape[0],
                Collections.unmodifiableSet(directContractIds),
                Collections.unmodifiableSet(fieldRefContractIds));
    }

    private static void writeVisitorCallingContractLoad(
            final Path targetFile,
            final String internalName,
            final String sourceFile,
            final String superName,
            final String contractId)
            throws IOException {
        final ClassWriter cw = new ClassWriter(0);
        cw.visit(Opcodes.V17, Opcodes.ACC_FINAL, internalName, null, superName, null);
        cw.visitSource(sourceFile, null);
        final MethodVisitor clinit = cw.visitMethod(Opcodes.ACC_STATIC, "<clinit>", "()V", null, null);
        clinit.visitCode();
        clinit.visitLdcInsn(contractId);
        clinit.visitMethodInsn(
                Opcodes.INVOKESTATIC, CONTRACT_TABLE_OWNER, CONTRACT_LOAD_METHOD, CONTRACT_LOAD_DESC, false);
        clinit.visitInsn(Opcodes.POP);
        clinit.visitInsn(Opcodes.RETURN);
        clinit.visitMaxs(1, 0);
        clinit.visitEnd();
        cw.visitEnd();
        Files.write(targetFile, cw.toByteArray());
    }

    private static void writeReviewedShapeCaller(
            final Path targetFile, final String internalName, final String sourceFile) throws IOException {
        final ClassWriter cw = new ClassWriter(0);
        cw.visit(Opcodes.V17, Opcodes.ACC_FINAL, internalName, null, "java/lang/Object", null);
        cw.visitSource(sourceFile, null);
        final MethodVisitor mv = cw.visitMethod(Opcodes.ACC_STATIC, "check", "()V", null, null);
        mv.visitCode();
        mv.visitLdcInsn("x");
        mv.visitLdcInsn("5.3.00");
        mv.visitMethodInsn(
                Opcodes.INVOKESTATIC,
                REVIEWED_SHAPE_OWNER,
                "resolveExpected",
                "(Ljava/lang/String;Ljava/lang/String;)Ljava/util/List;",
                false);
        mv.visitInsn(Opcodes.POP);
        mv.visitInsn(Opcodes.RETURN);
        mv.visitMaxs(2, 0);
        mv.visitEnd();
        cw.visitEnd();
        Files.write(targetFile, cw.toByteArray());
    }

    private static void writePlainVisitor(
            final Path targetFile, final String internalName, final String sourceFile, final String superName)
            throws IOException {
        final ClassWriter cw = new ClassWriter(0);
        cw.visit(Opcodes.V17, Opcodes.ACC_FINAL, internalName, null, superName, null);
        cw.visitSource(sourceFile, null);
        cw.visitEnd();
        Files.write(targetFile, cw.toByteArray());
    }

    private static void writeClassWriterEmitter(
            final Path targetFile,
            final String internalName,
            final String sourceFile,
            final String contractId,
            final String calleeOwner,
            final String calleeName,
            final String calleeDesc,
            final String fieldOwner,
            final String fieldName,
            final String fieldDesc)
            throws IOException {
        final ClassWriter cw = new ClassWriter(0);
        cw.visit(Opcodes.V17, Opcodes.ACC_FINAL, internalName, null, "java/lang/Object", null);
        cw.visitSource(sourceFile, null);
        if (contractId != null) {
            final MethodVisitor clinit = cw.visitMethod(Opcodes.ACC_STATIC, "<clinit>", "()V", null, null);
            clinit.visitCode();
            clinit.visitLdcInsn(contractId);
            clinit.visitMethodInsn(
                    Opcodes.INVOKESTATIC, CONTRACT_TABLE_OWNER, CONTRACT_LOAD_METHOD, CONTRACT_LOAD_DESC, false);
            clinit.visitInsn(Opcodes.POP);
            clinit.visitInsn(Opcodes.RETURN);
            clinit.visitMaxs(1, 0);
            clinit.visitEnd();
        }

        final MethodVisitor emit =
                cw.visitMethod(Opcodes.ACC_STATIC, "emitBridge", "(Lorg/objectweb/asm/MethodVisitor;)V", null, null);
        emit.visitCode();
        emit.visitVarInsn(Opcodes.ALOAD, 0);
        emit.visitIntInsn(Opcodes.SIPUSH, Opcodes.INVOKEVIRTUAL);
        emit.visitLdcInsn(calleeOwner);
        emit.visitLdcInsn(calleeName);
        emit.visitLdcInsn(calleeDesc);
        emit.visitInsn(Opcodes.ICONST_0);
        emit.visitMethodInsn(
                Opcodes.INVOKEVIRTUAL,
                "org/objectweb/asm/MethodVisitor",
                "visitMethodInsn",
                "(ILjava/lang/String;Ljava/lang/String;Ljava/lang/String;Z)V",
                false);
        emit.visitVarInsn(Opcodes.ALOAD, 0);
        emit.visitIntInsn(Opcodes.SIPUSH, Opcodes.GETFIELD);
        emit.visitLdcInsn(fieldOwner);
        emit.visitLdcInsn(fieldName);
        emit.visitLdcInsn(fieldDesc);
        emit.visitMethodInsn(
                Opcodes.INVOKEVIRTUAL,
                "org/objectweb/asm/MethodVisitor",
                "visitFieldInsn",
                "(ILjava/lang/String;Ljava/lang/String;Ljava/lang/String;)V",
                false);
        emit.visitInsn(Opcodes.RETURN);
        emit.visitMaxs(6, 1);
        emit.visitEnd();
        cw.visitEnd();
        Files.write(targetFile, cw.toByteArray());
    }

    private static void writeStaticHelperEmitter(
            final Path targetFile,
            final String internalName,
            final String sourceFile,
            final String contractId,
            final String calleeOwner,
            final String calleeName,
            final String calleeDesc)
            throws IOException {
        final ClassWriter cw = new ClassWriter(0);
        cw.visit(Opcodes.V17, Opcodes.ACC_FINAL, internalName, null, "java/lang/Object", null);
        cw.visitSource(sourceFile, null);
        final MethodVisitor clinit = cw.visitMethod(Opcodes.ACC_STATIC, "<clinit>", "()V", null, null);
        clinit.visitCode();
        clinit.visitLdcInsn(contractId);
        clinit.visitMethodInsn(
                Opcodes.INVOKESTATIC, CONTRACT_TABLE_OWNER, CONTRACT_LOAD_METHOD, CONTRACT_LOAD_DESC, false);
        clinit.visitInsn(Opcodes.POP);
        clinit.visitInsn(Opcodes.RETURN);
        clinit.visitMaxs(1, 0);
        clinit.visitEnd();

        final MethodVisitor emitStatic =
                cw.visitMethod(Opcodes.ACC_STATIC, "emitStatic", "(Lorg/objectweb/asm/MethodVisitor;)V", null, null);
        emitStatic.visitCode();
        emitStatic.visitVarInsn(Opcodes.ALOAD, 0);
        emitStatic.visitIntInsn(Opcodes.SIPUSH, Opcodes.INVOKESTATIC);
        emitStatic.visitLdcInsn(calleeOwner);
        emitStatic.visitLdcInsn(calleeName);
        emitStatic.visitLdcInsn(calleeDesc);
        emitStatic.visitInsn(Opcodes.ICONST_0);
        emitStatic.visitMethodInsn(
                Opcodes.INVOKEVIRTUAL,
                "org/objectweb/asm/MethodVisitor",
                "visitMethodInsn",
                "(ILjava/lang/String;Ljava/lang/String;Ljava/lang/String;Z)V",
                false);
        emitStatic.visitInsn(Opcodes.RETURN);
        emitStatic.visitMaxs(6, 1);
        emitStatic.visitEnd();

        final MethodVisitor emitDynamic = cw.visitMethod(
                Opcodes.ACC_STATIC,
                "emitDynamic",
                "(Lorg/objectweb/asm/MethodVisitor;Ljava/lang/String;)V",
                null,
                null);
        emitDynamic.visitCode();
        for (int i = 0; i < 2; i++) {
            emitDynamic.visitVarInsn(Opcodes.ALOAD, 0);
            emitDynamic.visitIntInsn(Opcodes.SIPUSH, Opcodes.INVOKEVIRTUAL);
            emitDynamic.visitVarInsn(Opcodes.ALOAD, 1);
            emitDynamic.visitLdcInsn("run");
            emitDynamic.visitLdcInsn("()V");
            emitDynamic.visitInsn(Opcodes.ICONST_0);
            emitDynamic.visitMethodInsn(
                    Opcodes.INVOKEVIRTUAL,
                    "org/objectweb/asm/MethodVisitor",
                    "visitMethodInsn",
                    "(ILjava/lang/String;Ljava/lang/String;Ljava/lang/String;Z)V",
                    false);
        }
        emitDynamic.visitInsn(Opcodes.RETURN);
        emitDynamic.visitMaxs(6, 2);
        emitDynamic.visitEnd();
        cw.visitEnd();
        Files.write(targetFile, cw.toByteArray());
    }

    private static BaselineData readBaselineData(final Path baselinePath) throws IOException {
        final JsonNode root = MAPPER.readTree(Files.readString(baselinePath, StandardCharsets.UTF_8));
        return new BaselineData(
                readRequiredStringSet(root, "uncoveredAsmVisitors", baselinePath),
                readRequiredStringSet(root, "undeclaredEmittedCallees", baselinePath),
                readRequiredStringSet(root, "undeclaredEmittedFields", baselinePath),
                readRequiredStringSet(root, "unresolvableEmittedMembers", baselinePath));
    }

    private static Set<String> readRequiredStringSet(final JsonNode root, final String field, final Path baselinePath) {
        final JsonNode array = root.get(field);
        if (array == null || !array.isArray()) {
            throw new IllegalStateException("Missing " + field + " array in " + baselinePath);
        }
        final Set<String> out = new TreeSet<>();
        for (final JsonNode item : array) {
            out.add(item.asText());
        }
        return Collections.unmodifiableSet(out);
    }

    static EmissionRatchetResult evaluateEmissionRatchet(
            final AsmEmissionContractScanner.ScanReport report, final BaselineData baseline) {
        return new EmissionRatchetResult(
                evaluateRatchet(report.undeclaredEmittedCallees(), baseline.undeclaredEmittedCallees()),
                evaluateRatchet(report.undeclaredEmittedFields(), baseline.undeclaredEmittedFields()),
                evaluateRatchet(report.unresolvableEmittedMembers(), baseline.unresolvableEmittedMembers()));
    }

    static RatchetResult evaluateRatchet(final Set<String> observedUncovered, final Set<String> baselineUncovered) {
        final List<String> newUncovered = new ArrayList<>();
        for (final String path : observedUncovered) {
            if (!baselineUncovered.contains(path)) {
                newUncovered.add(path);
            }
        }
        final List<String> staleBaseline = new ArrayList<>();
        for (final String path : baselineUncovered) {
            if (!observedUncovered.contains(path)) {
                staleBaseline.add(path);
            }
        }
        Collections.sort(newUncovered);
        Collections.sort(staleBaseline);
        return new RatchetResult(List.copyOf(newUncovered), List.copyOf(staleBaseline));
    }

    private record ClassInfo(
            String internalName,
            String superName,
            String sourceUnitPath,
            Map<String, String> constantStringFields,
            boolean callsBytecodeContractLoad,
            boolean callsReviewedMethodShape,
            Set<String> directContractIds,
            Set<String> fieldRefContractIds) {}

    record ScanResult(
            int totalAsmVisitors,
            int directlyCovered,
            Set<String> uncoveredVisitors,
            Map<String, Set<String>> invalidContractReferences) {}

    record RatchetResult(List<String> newUncovered, List<String> staleBaseline) {

        boolean isSuccess() {
            return newUncovered.isEmpty() && staleBaseline.isEmpty();
        }

        String formatFailureSummary(final ScanResult scan) {
            final StringBuilder sb = new StringBuilder();
            sb.append("ASM visitor contract coverage ratchet failed (total=")
                    .append(scan.totalAsmVisitors())
                    .append(", direct=")
                    .append(scan.directlyCovered())
                    .append(", uncovered=")
                    .append(scan.uncoveredVisitors().size())
                    .append("):\n");
            if (!newUncovered.isEmpty()) {
                sb.append("  New uncovered ASM visitors (bind to a verified BytecodeContract or ReviewedMethodShape) (")
                        .append(newUncovered.size())
                        .append("):\n");
                for (final String entry : newUncovered) {
                    sb.append("    - ").append(entry).append('\n');
                }
            }
            if (!staleBaseline.isEmpty()) {
                sb.append("  Stale uncoveredAsmVisitors baseline entries (remove now-covered entries from baseline) (")
                        .append(staleBaseline.size())
                        .append("):\n");
                for (final String entry : staleBaseline) {
                    sb.append("    - ").append(entry).append('\n');
                }
            }
            return sb.toString().trim();
        }
    }

    record BaselineData(
            Set<String> uncoveredAsmVisitors,
            Set<String> undeclaredEmittedCallees,
            Set<String> undeclaredEmittedFields,
            Set<String> unresolvableEmittedMembers) {}

    record EmissionRatchetResult(RatchetResult callees, RatchetResult fields, RatchetResult unresolvable) {

        boolean isSuccess() {
            return callees.isSuccess() && fields.isSuccess() && unresolvable.isSuccess();
        }

        String formatFailureSummary(final AsmEmissionContractScanner.ScanReport report) {
            final StringBuilder sb = new StringBuilder();
            sb.append("ASM emitted host member contract ratchet failed (resolvedCallees=")
                    .append(report.resolvedHostCallees())
                    .append(", resolvedFields=")
                    .append(report.resolvedHostFields())
                    .append(", undeclaredCallees=")
                    .append(report.undeclaredEmittedCallees().size())
                    .append(", undeclaredFields=")
                    .append(report.undeclaredEmittedFields().size())
                    .append(", unresolvable=")
                    .append(report.unresolvableEmittedMembers().size())
                    .append("):\n");
            appendSection(
                    sb,
                    "New undeclaredEmittedCallees (add to bound contract referencedCallees)",
                    callees.newUncovered(),
                    report.unitContracts());
            appendSection(
                    sb,
                    "Stale undeclaredEmittedCallees baseline entries (remove now-declared entries)",
                    callees.staleBaseline(),
                    Map.of());
            appendSection(
                    sb,
                    "New undeclaredEmittedFields (add to bound contract referencedFields)",
                    fields.newUncovered(),
                    report.unitContracts());
            appendSection(
                    sb,
                    "Stale undeclaredEmittedFields baseline entries (remove now-declared entries)",
                    fields.staleBaseline(),
                    Map.of());
            appendSection(
                    sb,
                    "New unresolvableEmittedMembers (externalize constants or audit dynamic emission)",
                    unresolvable.newUncovered(),
                    Map.of());
            appendSection(
                    sb,
                    "Stale unresolvableEmittedMembers baseline entries (remove now-resolved entries)",
                    unresolvable.staleBaseline(),
                    Map.of());
            return sb.toString().trim();
        }

        private static void appendSection(
                final StringBuilder sb,
                final String label,
                final List<String> entries,
                final Map<String, Set<String>> unitContracts) {
            if (entries.isEmpty()) {
                return;
            }
            sb.append("  ").append(label).append(" (").append(entries.size()).append("):\n");
            for (final String entry : entries) {
                sb.append("    - ").append(entry);
                final int arrow = entry.indexOf(" -> ");
                if (arrow > 0 && !unitContracts.isEmpty()) {
                    final Set<String> contracts = unitContracts.get(entry.substring(0, arrow));
                    if (contracts != null && !contracts.isEmpty()) {
                        sb.append(" [contracts=").append(contracts).append(']');
                    }
                }
                sb.append('\n');
            }
        }
    }
}
