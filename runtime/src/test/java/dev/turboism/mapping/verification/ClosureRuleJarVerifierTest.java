package dev.turboism.mapping.verification;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.mapping.verification.contract.ReviewedHostArtifacts;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;

/** Offline synthetic-bytecode unit tests for {@link ClosureRuleJarVerifier}. */
final class ClosureRuleJarVerifierTest {

    private static final String FUNCTION_0 = "kotlin/jvm/functions/Function0";
    private static final String FUNCTION_1 = "kotlin/jvm/functions/Function1";
    private static final String MODEL_IMAGE_DESC = "Lcom/live2d/cubism/doc/model/texture/modelImage/CModelImage;";
    private static final String TEXTURE_ATLAS_DESC = "Lcom/live2d/cubism/doc/model/texture/textureAtlas/CTextureAtlas;";

    @TempDir
    Path tempDir;

    @Test
    void passesForValidLocalSimpleAndLambdaClosuresCaptureDescriptorsAndExcludedVersions() throws Exception {
        final Map<String, HostTableJarVerifier.JarInventory> jars = new LinkedHashMap<>();
        jars.put(
                "5.0.00",
                inventoryOf(Map.of(
                        "com/example/LocalClosureA",
                        generateClosureBytes(
                                "com/example/LocalClosureA", new String[] {FUNCTION_0}, Map.of("a", MODEL_IMAGE_DESC)),
                        "com/example/LocalClosureB",
                        generateClosureBytes(
                                "com/example/LocalClosureB",
                                new String[] {FUNCTION_0},
                                Map.of("a", MODEL_IMAGE_DESC)))));
        jars.put(
                "5.3.05",
                inventoryOf(Map.of(
                        "com/example/LocalClosureC",
                        generateClosureBytes(
                                "com/example/LocalClosureC", new String[] {FUNCTION_0}, Map.of("a", MODEL_IMAGE_DESC)),
                        "com/example/LambdaClosureA",
                        generateClosureBytes("com/example/LambdaClosureA", new String[] {FUNCTION_1}, Map.of()))));

        assertEquals(Set.of(FUNCTION_0), jars.get("5.0.00").readInterfaces("com/example/LocalClosureA"));
        assertNull(jars.get("5.0.00").readInterfaces("com/example/MissingClass"));

        final Path rulesFile = writeFile("valid-rules.json", """
                {
                  "format": "turboism.editor-history-closure-rules/v1",
                  "schemaVersion": 1,
                  "rules": [
                    {
                      "id": "local-simple.sample",
                      "entryKind": "LOCAL_SIMPLE_UNDO",
                      "targetType": "MODEL_IMAGE",
                      "fallbackId": "model-image",
                      "property": "textureImage",
                      "operation": "UPDATE_MODEL_TEXTURES",
                      "captureField": "a",
                      "captureFieldDescriptor": "Lcom/live2d/cubism/doc/model/texture/modelImage/CModelImage;",
                      "variants": [
                        {
                          "versions": "5.0.00-5.0.00",
                          "closureClasses": [ "com.example.LocalClosureA", "com.example.LocalClosureB" ]
                        },
                        {
                          "versions": "5.3.05-5.3.05",
                          "closureClasses": [ "com.example.LocalClosureC" ]
                        }
                      ]
                    },
                    {
                      "id": "lambda.sample",
                      "entryKind": "LAMBDA_UNDO",
                      "targetType": "AUTO_YURE",
                      "fallbackId": "auto-yure",
                      "property": "config",
                      "operation": "UPDATE_AUTO_YURE_BINDING",
                      "excludedVersions": [ "5.0.00" ],
                      "variants": [
                        {
                          "versions": "5.3.05-5.3.05",
                          "closureClasses": [ "com.example.LambdaClosureA" ]
                        }
                      ]
                    }
                  ]
                }
                """);

        final var result = ClosureRuleJarVerifier.verifyInventories(jars, rulesFile);
        assertTrue(result.isSuccess(), result.formatFailureSummary());
        assertEquals(2, result.versionsChecked());
        assertEquals(2, result.rulesChecked());
        assertEquals(4, result.classMappingsChecked());
        assertEquals(1, result.captureFieldRulesChecked());
        assertEquals(3, result.captureFieldChecksPerformed());
        assertEquals(1, result.excludedVersionHits());
    }

    @Test
    void failsWhenClosureClassIsMissingFromJar() throws Exception {
        final Map<String, HostTableJarVerifier.JarInventory> jars = Map.of(
                "5.3.05",
                inventoryOf(Map.of(
                        "com/example/PresentClosure",
                        generateClosureBytes("com/example/PresentClosure", new String[] {FUNCTION_0}, Map.of()))));

        final Path rulesFile = writeFile("missing-class.json", """
                {
                  "rules": [
                    {
                      "id": "local-simple.missing-class",
                      "entryKind": "LOCAL_SIMPLE_UNDO",
                      "variants": [
                        {
                          "versions": "5.3.05",
                          "closureClasses": [ "com.example.PresentClosure", "com.example.AbsentClosure" ]
                        }
                      ]
                    }
                  ]
                }
                """);

        final var result = ClosureRuleJarVerifier.verifyInventories(jars, rulesFile);
        assertFalse(result.isSuccess());
        final String summary = result.formatFailureSummary();
        assertTrue(summary.contains("local-simple.missing-class"), summary);
        assertTrue(summary.contains("5.3.05"), summary);
        assertTrue(summary.contains("com.example.AbsentClosure"), summary);
    }

    @Test
    void failsWhenClosureInterfaceDoesNotMatchEntryKind() throws Exception {
        final Map<String, HostTableJarVerifier.JarInventory> jars = Map.of(
                "5.3.05",
                inventoryOf(Map.of(
                        "com/example/WrongLocal",
                        generateClosureBytes("com/example/WrongLocal", new String[] {FUNCTION_1}, Map.of()),
                        "com/example/WrongLambda",
                        generateClosureBytes("com/example/WrongLambda", new String[] {FUNCTION_0}, Map.of()))));

        final Path rulesFile = writeFile("wrong-interface.json", """
                {
                  "rules": [
                    {
                      "id": "local-simple.wrong-iface",
                      "entryKind": "LOCAL_SIMPLE_UNDO",
                      "variants": [
                        {
                          "versions": "5.3.05",
                          "closureClasses": [ "com.example.WrongLocal" ]
                        }
                      ]
                    },
                    {
                      "id": "lambda.wrong-iface",
                      "entryKind": "LAMBDA_UNDO",
                      "variants": [
                        {
                          "versions": "5.3.05",
                          "closureClasses": [ "com.example.WrongLambda" ]
                        }
                      ]
                    }
                  ]
                }
                """);

        final var result = ClosureRuleJarVerifier.verifyInventories(jars, rulesFile);
        assertFalse(result.isSuccess());
        assertEquals(2, result.failures().size());
        final String summary = result.formatFailureSummary();
        assertTrue(summary.contains(FUNCTION_0), summary);
        assertTrue(summary.contains(FUNCTION_1), summary);
        assertTrue(summary.contains("local-simple.wrong-iface"), summary);
        assertTrue(summary.contains("lambda.wrong-iface"), summary);
    }

    @Test
    void failsWhenCaptureFieldIsMissingOrDescriptorDrifts() throws Exception {
        final Map<String, HostTableJarVerifier.JarInventory> jars = Map.of(
                "5.3.05",
                inventoryOf(Map.of(
                        "com/example/MissingField",
                        generateClosureBytes("com/example/MissingField", new String[] {FUNCTION_0}, Map.of()),
                        "com/example/DriftedDescriptor",
                        generateClosureBytes(
                                "com/example/DriftedDescriptor",
                                new String[] {FUNCTION_0},
                                Map.of("a", TEXTURE_ATLAS_DESC)))));

        final Path rulesFile = writeFile("capture-field-drift.json", """
                {
                  "rules": [
                    {
                      "id": "local-simple.missing-field",
                      "entryKind": "LOCAL_SIMPLE_UNDO",
                      "captureField": "a",
                      "captureFieldDescriptor": "Lcom/live2d/cubism/doc/model/texture/modelImage/CModelImage;",
                      "variants": [
                        {
                          "versions": "5.3.05",
                          "closureClasses": [ "com.example.MissingField" ]
                        }
                      ]
                    },
                    {
                      "id": "local-simple.drifted-descriptor",
                      "entryKind": "LOCAL_SIMPLE_UNDO",
                      "captureField": "a",
                      "captureFieldDescriptor": "Lcom/live2d/cubism/doc/model/texture/modelImage/CModelImage;",
                      "variants": [
                        {
                          "versions": "5.3.05",
                          "closureClasses": [ "com.example.DriftedDescriptor" ]
                        }
                      ]
                    }
                  ]
                }
                """);

        final var result = ClosureRuleJarVerifier.verifyInventories(jars, rulesFile);
        assertFalse(result.isSuccess());
        assertEquals(2, result.failures().size());
        final String summary = result.formatFailureSummary();
        assertTrue(summary.contains("missing declared captureField 'a'"), summary);
        assertTrue(summary.contains(MODEL_IMAGE_DESC), summary);
        assertTrue(summary.contains(TEXTURE_ATLAS_DESC), summary);
    }

    @Test
    void failsOnOverlappingVariantRangesUncoveredVersionsAndStaleOrConflictingExclusions() throws Exception {
        final Map<String, HostTableJarVerifier.JarInventory> jars = new LinkedHashMap<>();
        jars.put(
                "5.0.00",
                inventoryOf(Map.of(
                        "com/example/ClosureA",
                        generateClosureBytes("com/example/ClosureA", new String[] {FUNCTION_1}, Map.of()))));
        jars.put(
                "5.1.00",
                inventoryOf(Map.of(
                        "com/example/ClosureA",
                        generateClosureBytes("com/example/ClosureA", new String[] {FUNCTION_1}, Map.of()))));
        jars.put(
                "5.3.05",
                inventoryOf(Map.of(
                        "com/example/ClosureA",
                        generateClosureBytes("com/example/ClosureA", new String[] {FUNCTION_1}, Map.of()))));

        final Path rulesFile = writeFile("coverage-errors.json", """
                {
                  "rules": [
                    {
                      "id": "lambda.overlap",
                      "entryKind": "LAMBDA_UNDO",
                      "variants": [
                        {
                          "versions": "5.0.00-5.1.00",
                          "closureClasses": [ "com.example.ClosureA" ]
                        },
                        {
                          "versions": "5.1.00-5.3.05",
                          "closureClasses": [ "com.example.ClosureA" ]
                        }
                      ]
                    },
                    {
                      "id": "lambda.uncovered-hole",
                      "entryKind": "LAMBDA_UNDO",
                      "variants": [
                        {
                          "versions": "5.0.00-5.0.00",
                          "closureClasses": [ "com.example.ClosureA" ]
                        },
                        {
                          "versions": "5.3.05-5.3.05",
                          "closureClasses": [ "com.example.ClosureA" ]
                        }
                      ]
                    },
                    {
                      "id": "lambda.stale-and-conflicting-exclusion",
                      "entryKind": "LAMBDA_UNDO",
                      "excludedVersions": [ "5.0.00", "5.9.99" ],
                      "variants": [
                        {
                          "versions": "5.0.00-5.3.05",
                          "closureClasses": [ "com.example.ClosureA" ]
                        }
                      ]
                    }
                  ]
                }
                """);

        final var result = ClosureRuleJarVerifier.verifyInventories(jars, rulesFile);
        assertFalse(result.isSuccess());
        final String summary = result.formatFailureSummary();
        assertTrue(summary.contains("overlapping variant version ranges"), summary);
        assertTrue(summary.contains("lambda.uncovered-hole [5.1.00]"), summary);
        assertTrue(summary.contains("excludedVersions range 5.0.00 overlaps variant range"), summary);
        assertTrue(summary.contains("stale excludedVersions range matches no reviewed Cubism version"), summary);
    }

    @Test
    void bundledClosureRulesSchemaAndCoverageMatchAllReviewedHostArtifactsOffline() throws Exception {
        final Path projectRoot = EditorSelectorContractTestPaths.projectRoot();
        final Path closureRulesPath = projectRoot.resolve(
                "runtime/src/main/resources/dev/turboism/adapter/cubism/editor-history-closure-rules.json");
        final List<String> reviewedVersions = ReviewedHostArtifacts.all().stream()
                .map(artifact -> ReviewedHostArtifacts.cubismVersionOf(artifact).orElseThrow())
                .toList();

        final var result = ClosureRuleJarVerifier.verifySchemaAndCoverageOffline(reviewedVersions, closureRulesPath);
        assertTrue(result.isSuccess(), result.formatFailureSummary());
        assertEquals(reviewedVersions.size(), result.versionsChecked());
        assertEquals(9, result.rulesChecked());
        assertEquals(337, result.classMappingsChecked());
        assertEquals(4, result.captureFieldRulesChecked());
        assertEquals(10, result.excludedVersionHits());
    }

    @Test
    void validatesAllowedTargetTypesSchemaAndRejectsEmptyOrInvalidEntries() throws Exception {
        final Map<String, HostTableJarVerifier.JarInventory> jars = Map.of(
                "5.3.05",
                inventoryOf(Map.of(
                        "com/example/LabelUndo",
                        generateClosureBytes(
                                "com/example/LabelUndo",
                                new String[] {FUNCTION_1},
                                Map.of("a", "Lcom/live2d/cubism/doc/model/ACParameterControllableHandler;")))));

        final Path validFile = writeFile("valid-allowlist.json", """
                {
                  "rules": [
                    {
                      "id": "lambda.valid-allowlist",
                      "entryKind": "LAMBDA_UNDO",
                      "captureField": "a",
                      "captureFieldDescriptor": "Lcom/live2d/cubism/doc/model/ACParameterControllableHandler;",
                      "allowedTargetTypes": [ "ART_MESH", "PART", "WARP_DEFORMER" ],
                      "variants": [
                        {
                          "versions": "5.3.05",
                          "closureClasses": [ "com.example.LabelUndo" ]
                        }
                      ]
                    }
                  ]
                }
                """);
        final var validResult = ClosureRuleJarVerifier.verifyInventories(jars, validFile);
        assertTrue(validResult.isSuccess(), validResult.formatFailureSummary());

        final Path invalidFile = writeFile("invalid-allowlist.json", """
                {
                  "rules": [
                    {
                      "id": "lambda.empty-allowlist",
                      "entryKind": "LAMBDA_UNDO",
                      "captureField": "a",
                      "allowedTargetTypes": [],
                      "variants": [
                        { "versions": "5.3.05", "closureClasses": [ "com.example.LabelUndo" ] }
                      ]
                    },
                    {
                      "id": "lambda.non-array-allowlist",
                      "entryKind": "LAMBDA_UNDO",
                      "captureField": "a",
                      "allowedTargetTypes": "ART_MESH",
                      "variants": [
                        { "versions": "5.3.05", "closureClasses": [ "com.example.LabelUndo" ] }
                      ]
                    },
                    {
                      "id": "lambda.blank-dup-unknown-allowlist",
                      "entryKind": "LAMBDA_UNDO",
                      "captureField": "a",
                      "allowedTargetTypes": [ "ART_MESH", "ART_MESH", "  ", 42, "UNKNOWN_TARGET_TYPE" ],
                      "variants": [
                        { "versions": "5.3.05", "closureClasses": [ "com.example.LabelUndo" ] }
                      ]
                    },
                    {
                      "id": "lambda.allowlist-without-capture-field",
                      "entryKind": "LAMBDA_UNDO",
                      "allowedTargetTypes": [ "ART_MESH" ],
                      "variants": [
                        { "versions": "5.3.05", "closureClasses": [ "com.example.LabelUndo" ] }
                      ]
                    }
                  ]
                }
                """);
        final var invalidResult = ClosureRuleJarVerifier.verifyInventories(jars, invalidFile);
        assertFalse(invalidResult.isSuccess());
        final String summary = invalidResult.formatFailureSummary();
        assertTrue(summary.contains("allowedTargetTypes must not be empty"), summary);
        assertTrue(summary.contains("allowedTargetTypes must be a JSON array"), summary);
        assertTrue(summary.contains("duplicate allowedTargetTypes entry 'ART_MESH'"), summary);
        assertTrue(summary.contains("allowedTargetTypes contains blank or non-text entry"), summary);
        assertTrue(
                summary.contains("unknown allowedTargetTypes entry 'UNKNOWN_TARGET_TYPE' not in HistoryVocabulary"),
                summary);
        assertTrue(summary.contains("allowedTargetTypes declared without captureField"), summary);
    }

    private static HostTableJarVerifier.JarInventory inventoryOf(final Map<String, byte[]> classBytes) {
        return HostTableJarVerifier.JarInventory.fromClassesAndBytecode(classBytes.keySet(), classBytes);
    }

    private static byte[] generateClosureBytes(
            final String internalName, final String[] interfaces, final Map<String, String> fields) {
        final ClassWriter writer = new ClassWriter(0);
        writer.visit(
                Opcodes.V17,
                Opcodes.ACC_PUBLIC | Opcodes.ACC_FINAL,
                internalName,
                null,
                "java/lang/Object",
                interfaces);
        for (final Map.Entry<String, String> field : fields.entrySet()) {
            writer.visitField(Opcodes.ACC_FINAL | Opcodes.ACC_SYNTHETIC, field.getKey(), field.getValue(), null, null)
                    .visitEnd();
        }
        writer.visitEnd();
        return writer.toByteArray();
    }

    private Path writeFile(final String name, final String content) throws IOException {
        final Path path = tempDir.resolve(name);
        Files.writeString(path, content, StandardCharsets.UTF_8);
        return path;
    }
}
